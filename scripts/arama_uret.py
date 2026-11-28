#!/usr/bin/env python3
"""Adres/yer arama veritabanı (arama.sqlite) üretir.

Kullanım: arama_uret.py GIRDI.pbf CIKTI.sqlite [RAPOR.md]

Girdi tüm Türkiye ya da bir kesit olabilir. Hız için önce osmium-tool ile süzülmüş
dosya verilmesi önerilir (bkz. veri-paket.yml).

Şema docs/ARAYUZ.md ile aynıdır. yer_fts dış içerikli (content='yer') bir FTS5 tablosudur;
dizine katlanmış metin yazılır (Türkçe küçük harf, sonra ı→i, ş→s, ç→c, ğ→g, ö→o, ü→u,
â/î/û→a/i/u), yer tablosunda ise görüntülenecek asıl yazım durur. Bu yüzden yer_fts üzerinde 'rebuild' ÇALIŞTIRILMAMALI.
Sorgu da aynı şekilde katlanıp MATCH ile aranır, sonuç yer tablosundan
okunur:  SELECT yer.* FROM yer_fts JOIN yer ON yer.id = yer_fts.rowid
         WHERE yer_fts MATCH '"kadikoy"*' ORDER BY yer.onem DESC
"""
import os
import sqlite3
import sys
import time

import numpy as np
import osmium
import shapely
from shapely import wkb as swkb

SEMA = """
CREATE TABLE yer(id INTEGER PRIMARY KEY, ad TEXT, tur TEXT, il TEXT, ilce TEXT, mahalle TEXT,
                 lat REAL, lon REAL, onem INTEGER);
CREATE VIRTUAL TABLE yer_fts USING fts5(ad, il, ilce, mahalle, content='yer', content_rowid='id',
                 tokenize="unicode61 remove_diacritics 2");
"""

SOKAK_ONEM = {
    "motorway": 55, "trunk": 55, "primary": 50, "secondary": 45, "tertiary": 40,
    "motorway_link": 20, "trunk_link": 20, "primary_link": 20, "secondary_link": 20,
    "tertiary_link": 20, "pedestrian": 38, "residential": 30, "unclassified": 30,
    "living_street": 30, "road": 25, "service": 15, "track": 15, "footway": 12,
    "path": 10, "cycleway": 10,
}
YER_YERLESIM = {"city": 95, "town": 75, "village": 50, "hamlet": 35,
                "isolated_dwelling": 20, "locality": 25, "island": 45, "islet": 25,
                "square": 45, "farm": 15, "plot": 10}
MAHALLE_YERLESIM = {"suburb": 62, "quarter": 58, "neighbourhood": 55, "borough": 65}
YER_ANAHTAR = ("amenity", "shop", "tourism", "leisure", "historic", "railway",
               "public_transport", "aeroway", "natural", "office", "craft", "healthcare",
               "building", "man_made", "sport", "club", "military", "emergency")
TAMIR_SHOP = {"motorcycle": 45, "motorcycle_repair": 45, "car_repair": 38, "tyres": 30}
ADMIN = {"4": "il", "6": "ilce", "8": "mahalle", "9": "mahalle", "10": "mahalle"}


def tr_kucuk(s):
    return (s or "").replace("İ", "i").replace("I", "ı").lower()


KATLAMA = str.maketrans({"ı": "i", "ş": "s", "ç": "c", "ğ": "g", "ö": "o", "ü": "u",
                         "â": "a", "î": "i", "û": "u"})


def katla(s):
    """FTS dizin metni (ARAYUZ.md): Türkçe küçük harf, sonra ı→i, ş→s, ç→c, ğ→g, ö→o, ü→u, â/î/û."""
    return tr_kucuk(s).translate(KATLAMA)


def kok_ad(s):
    """Karşılaştırma için: küçük harf, sondaki 'mahallesi/mah./köyü' atılmış."""
    a = tr_kucuk(s).strip()
    for ek in (" mahallesi", " mah.", " mh.", " köyü", " beldesi"):
        if a.endswith(ek):
            return a[: -len(ek)].strip()
    return a


def ad_al(t):
    return t.get("name:tr") or t.get("name")


def yer_onemi(t):
    o = 25
    if t.get("aeroway") == "aerodrome":
        o = 60
    elif t.get("railway") in ("station", "halt") or t.get("public_transport") == "station":
        o = 45
    elif t.get("tourism") in ("attraction", "museum") or "historic" in t:
        o = 40
    elif t.get("amenity") in ("hospital", "university"):
        o = 45
    elif t.get("leisure") in ("park", "stadium"):
        o = 35
    elif "building" in t and len(t) <= 3:
        o = 15
    if "wikidata" in t or "wikipedia" in t:
        o += 10
    return o


class Toplayici(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.kayit = []        # (ad, tur, lat, lon, onem, ek)  ek: dict (yedek il/ilce/mahalle, anahtar)
        self.idari = []        # (seviye, ad, geom)
        self.wkb = osmium.geom.WKBFactory()
        self.konumsuz_ornek = []
        self.sayac = {"nokta": 0, "yol": 0, "alan": 0, "konumsuz": 0, "bozuk_alan": 0}

    # --- ortak sınıflandırma ---
    def isle(self, t, lat, lon):
        ad = ad_al(t)
        yedek = {"il": t.get("addr:province") or t.get("addr:city"),
                 "ilce": t.get("addr:district") or t.get("addr:city"),
                 "mahalle": t.get("addr:suburb") or t.get("addr:neighbourhood")}
        hw = t.get("highway")
        sokak_sinif = hw in SOKAK_ONEM
        if t.get("amenity") == "fuel":
            ad2 = ad or t.get("brand") or t.get("operator") or "Benzinlik"
            o = 40 + (5 if t.get("brand") else 0)
            self.kayit.append((ad2, "benzinlik", lat, lon, o, yedek))
        elif t.get("shop") in TAMIR_SHOP or t.get("craft") == "motorcycle_repair":
            s = t.get("shop")
            varsayilan = "Motosiklet tamircisi" if s in ("motorcycle", "motorcycle_repair", None) \
                else ("Lastikçi" if s == "tyres" else "Oto tamircisi")
            self.kayit.append((ad or varsayilan, "tamirci", lat, lon, TAMIR_SHOP.get(s, 45), yedek))
        elif ad and sokak_sinif:
            o = SOKAK_ONEM[hw] + (25 if ("wikidata" in t or "wikipedia" in t) else 0)
            self.kayit.append((ad, "sokak", lat, lon, o, yedek))
        elif ad and t.get("place") in MAHALLE_YERLESIM:
            self.kayit.append((ad, "mahalle", lat, lon, MAHALLE_YERLESIM[t["place"]],
                               {**yedek, "yerlesim": True}))
        elif ad and t.get("place") in YER_YERLESIM:
            o = YER_YERLESIM[t["place"]] + (5 if "wikidata" in t else 0)
            self.kayit.append((ad, "yer", lat, lon, o, {**yedek, "yerlesim": True}))
        elif ad and not hw and t.get("boundary") is None and any(k in t for k in YER_ANAHTAR):
            self.kayit.append((ad, "yer", lat, lon, yer_onemi(t), yedek))

        hn = t.get("addr:housenumber")
        sk = t.get("addr:street") or t.get("addr:place")
        if hn and sk:
            self.kayit.append((f"{sk} No:{hn}", "adres", lat, lon, 20, yedek))

    @staticmethod
    def etiketler(o):
        return {t.k: t.v for t in o.tags}

    def node(self, n):
        if not n.tags:
            return
        self.sayac["nokta"] += 1
        self.isle(self.etiketler(n), n.location.lat, n.location.lon)

    def way(self, w):
        if not w.tags or "boundary" in w.tags and "highway" not in w.tags:
            return
        t = self.etiketler(w)
        try:
            nl = w.nodes
            n = len(nl)
            if n >= 3 and nl[0].ref == nl[n - 1].ref:
                ys = [nl[i].location.lat for i in range(n - 1)]
                xs = [nl[i].location.lon for i in range(n - 1)]
                lat, lon = sum(ys) / len(ys), sum(xs) / len(xs)
            else:
                m = nl[len(nl) // 2].location
                lat, lon = m.lat, m.lon
        except Exception:
            self.sayac["konumsuz"] += 1
            if "name" in t or "addr:housenumber" in t:
                self.sayac["konumsuz_adli"] = self.sayac.get("konumsuz_adli", 0) + 1
                if len(self.konumsuz_ornek) < 5:
                    self.konumsuz_ornek.append((w.id, dict(list(t.items())[:4])))
            return
        self.sayac["yol"] += 1
        self.isle(t, lat, lon)

    def area(self, a):
        t = a.tags
        if t.get("boundary") != "administrative":
            if a.from_way():
                return  # kapalı yollar way() ile işlendi
            if not (ad_al({x.k: x.v for x in t}) or t.get("amenity") == "fuel"):
                return
            try:
                g = swkb.loads(self.wkb.create_multipolygon(a), hex=True)
                p = g.representative_point()
            except Exception:
                self.sayac["bozuk_alan"] += 1
                return
            self.isle(self.etiketler(a), p.y, p.x)
            return
        seviye = ADMIN.get(t.get("admin_level", ""))
        ad = ad_al({x.k: x.v for x in t})
        if not seviye or not ad:
            return
        try:
            g = swkb.loads(self.wkb.create_multipolygon(a), hex=True)
            if not g.is_valid:
                g = shapely.make_valid(g)
        except Exception:
            self.sayac["bozuk_alan"] += 1
            return
        self.sayac["alan"] += 1
        self.idari.append((seviye, ad, g, int(t.get("admin_level"))))


def ata(noktalar, idari, seviye):
    """Her noktaya, içinde kaldığı (en derin) idari birimin adını verir."""
    sec = [(ad, g, lvl) for s, ad, g, lvl in idari if s == seviye]
    sonuc = [None] * len(noktalar)
    if not sec:
        return sonuc
    sec.sort(key=lambda x: x[2])  # sığdan derine; derin olan sonra yazar
    geoms = [g for _, g, _ in sec]
    agac = shapely.STRtree(geoms)
    girdi_idx, agac_idx = agac.query(noktalar, predicate="within")
    sira = np.argsort(agac_idx, kind="stable")
    for i, j in zip(girdi_idx[sira], agac_idx[sira]):
        sonuc[i] = sec[j][0]
    return sonuc


def kumele(idx, satirlar, esik_m=600.0):
    """Tek bağlantılı kümeleme (ızgara ile): birbirine esik_m'den yakın noktalar aynı kümede."""
    hucre = esik_m / 111000.0
    hucre_lon = hucre / 0.7  # Türkiye enlemlerinde (≤ 45°) boylam hücresi en az esik_m genişlikte
    ana = {i: i for i in idx}

    def bul(x):
        while ana[x] != x:
            ana[x] = ana[ana[x]]
            x = ana[x]
        return x

    izgara = {}
    for i in idx:
        izgara.setdefault((int(satirlar[i][5] // hucre), int(satirlar[i][6] // hucre_lon)), []).append(i)
    for (a, b), liste in izgara.items():
        for i in liste:
            la, lo = satirlar[i][5], satirlar[i][6]
            kx = np.cos(np.radians(la))
            for da in (-1, 0, 1):
                for db in (-1, 0, 1):
                    for j in izgara.get((a + da, b + db), ()):
                        if j <= i:
                            continue
                        dy = (satirlar[j][5] - la) * 111000.0
                        dx = (satirlar[j][6] - lo) * 111000.0 * kx
                        if dx * dx + dy * dy <= esik_m * esik_m:
                            ri, rj = bul(i), bul(j)
                            if ri != rj:
                                ana[rj] = ri
    kumeler = {}
    for i in idx:
        kumeler.setdefault(bul(i), []).append(i)
    return list(kumeler.values())


def main():
    girdi, cikti = sys.argv[1:3]
    rapor = sys.argv[3] if len(sys.argv) > 3 else None
    t0 = time.time()
    h = Toplayici()
    h.apply_file(girdi, locations=True, idx="flex_mem")
    print(f"okuma bitti {time.time()-t0:.0f} sn, {h.sayac}, kayıt {len(h.kayit)}, idari {len(h.idari)}",
          flush=True)

    # İdari birimlerin kendileri de kayıt olur (nokta: içteki temsil noktası).
    idari_kayit = []
    for s, ad, g, lvl in h.idari:
        p = g.representative_point()
        onem = {"il": 100, "ilce": 85, "mahalle": 60}[s]
        idari_kayit.append([ad, s, p.y, p.x, onem, {"geom": g}])

    tum = [list(k) for k in h.kayit] + idari_kayit
    noktalar = shapely.points([k[3] for k in tum], [k[2] for k in tum])
    il = ata(noktalar, h.idari, "il")
    ilce = ata(noktalar, h.idari, "ilce")
    mah = ata(noktalar, h.idari, "mahalle")
    print(f"atama bitti {time.time()-t0:.0f} sn", flush=True)

    satirlar = []
    idari_anahtar = {}
    for i, k in enumerate(tum):
        ad, tur, lat, lon, onem, ek = k
        y = ek if "geom" not in ek else {}
        r_il, r_ilce, r_mah = il[i] or y.get("il"), ilce[i] or y.get("ilce"), mah[i] or y.get("mahalle")
        if tur == "il":
            r_il, r_ilce, r_mah = ad, None, None
        elif tur == "ilce":
            r_ilce, r_mah = ad, None
        elif tur == "mahalle" and "geom" in ek:
            r_mah = ad
        satirlar.append([ad, tur, r_il, r_ilce, r_mah, lat, lon, onem, ek])
        if "geom" in ek:
            idari_anahtar[(tur, kok_ad(ad), r_il, None if tur == "il" else r_ilce)] = len(satirlar) - 1

    # Yerleşim noktası (place=*) aynı adlı idari birimin içindeyse: idari kaydın konumunu
    # yerleşim noktasına taşı (sınırın ortası yerine şehir/mahalle merkezi), noktayı ayrıca yazma.
    cikar = set()
    for i, s in enumerate(satirlar):
        ad, tur, r_il, r_ilce, r_mah, lat, lon, onem, ek = s
        if not ek.get("yerlesim"):
            continue
        a = kok_ad(ad)
        if tur == "mahalle":
            denenecek = (("mahalle", a, r_il, r_ilce), ("ilce", a, r_il, r_ilce))
        else:
            denenecek = (("il", a, r_il, None), ("ilce", a, r_il, r_ilce), ("mahalle", a, r_il, r_ilce))
        for anahtar in denenecek:
            j = idari_anahtar.get(anahtar)
            if j is not None:
                hedef = satirlar[j]
                hedef[5], hedef[6] = lat, lon
                hedef[7] = max(hedef[7], onem)
                cikar.add(i)
                break

    # Sokaklar parça parça: aynı ad + ilçe içinde birbirine 600 m'den yakın parçalar (zincirleme)
    # tek kayıt olur; konum, grubun ortasına en yakın parça; önem en yüksek parçanınki.
    gruplar = {}
    for i, s in enumerate(satirlar):
        if i not in cikar and s[1] == "sokak":
            gruplar.setdefault((tr_kucuk(s[0]), s[2], s[3]), []).append(i)
    for idx in gruplar.values():
        if len(idx) > 1:
            for kume in kumele(idx, satirlar):
                if len(kume) == 1:
                    continue
                ort_lat = sum(satirlar[i][5] for i in kume) / len(kume)
                ort_lon = sum(satirlar[i][6] for i in kume) / len(kume)
                sec = min(kume, key=lambda i: (satirlar[i][5] - ort_lat) ** 2 + (satirlar[i][6] - ort_lon) ** 2)
                satirlar[sec][7] = max(satirlar[i][7] for i in kume)
                cikar.update(i for i in kume if i != sec)

    tekil = {}
    for i, s in enumerate(satirlar):
        if i in cikar:
            continue
        ad, tur = s[0], s[1]
        if tur in ("adres", "benzinlik", "tamirci", "yer", "mahalle"):
            if tur in ("benzinlik", "tamirci", "yer"):
                anahtar = (tur, tr_kucuk(ad), round(s[5], 3), round(s[6], 3))
            else:
                anahtar = (tur, tr_kucuk(ad), s[2], s[3], s[4])
            j = tekil.get(anahtar)
            if j is not None:
                if s[7] > satirlar[j][7]:
                    cikar.add(j)
                    tekil[anahtar] = i
                else:
                    cikar.add(i)
            else:
                tekil[anahtar] = i

    if os.path.exists(cikti):
        os.remove(cikti)
    db = sqlite3.connect(cikti)
    db.executescript(SEMA)
    say = {}
    sira = sorted((s for i, s in enumerate(satirlar) if i not in cikar), key=lambda s: -s[7])
    yaz = []
    fts = []
    for n, s in enumerate(sira, 1):
        ad, tur, r_il, r_ilce, r_mah, lat, lon, onem = s[:8]
        yaz.append((n, ad, tur, r_il, r_ilce, r_mah, round(lat, 6), round(lon, 6), onem))
        fts.append((n, katla(ad), katla(r_il), katla(r_ilce), katla(r_mah)))
        say[tur] = say.get(tur, 0) + 1
    db.executemany("INSERT INTO yer VALUES (?,?,?,?,?,?,?,?,?)", yaz)
    db.executemany("INSERT INTO yer_fts(rowid, ad, il, ilce, mahalle) VALUES (?,?,?,?,?)", fts)
    db.execute("INSERT INTO yer_fts(yer_fts) VALUES('optimize')")
    db.commit()
    db.execute("VACUUM")
    db.close()

    seviye_say = {}
    for s, _, _, lvl in h.idari:
        seviye_say[lvl] = seviye_say.get(lvl, 0) + 1
    metin = ["## Arama veritabanı", "",
             f"- Toplam kayıt: {len(yaz)}",
             "- Türlere göre: " + ", ".join(f"{k} {v}" for k, v in sorted(say.items())),
             "- İdari sınır sayısı (admin_level): " + ", ".join(f"{k}: {v}" for k, v in sorted(seviye_say.items())),
             f"- Süre: {time.time()-t0:.0f} sn", f"- Okuma sayaçları: {h.sayac}",
             f"- Konumu eksik adlı yol örnekleri: {h.konumsuz_ornek}", ""]
    print("\n".join(metin))
    if rapor:
        with open(rapor, "w", encoding="utf-8") as f:
            f.write("\n".join(metin))


if __name__ == "__main__":
    main()
