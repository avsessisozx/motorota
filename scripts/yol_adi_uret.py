#!/usr/bin/env python3
"""Yol adıyla silme tabloları: arama.sqlite içine silinebilir_yol + silinebilir_yol_fts.

Kullanım: yol_adi_uret.py GIRDI.pbf ARAMA.sqlite [RAPOR.md]
GIRDI: yolları silinmiş OSM verisi; hız için `osmium tags-filter w/highway r/boundary=administrative`
ile süzülmüş olabilir. ARAMA.sqlite önceden arama_uret.py ile üretilmiş olmalı (tablolar eklenir).

Yöntem docs/ARAYUZ.md "(0.3.0) Yol adıyla silme" ve scripts/test_yol_adi.py (CI'da doğrulandı):
- Kapsam: highway = motorway/trunk/primary/secondary (link'ler hariç), ref/int_ref ya da name taşıyan.
- Grup: numaralı yollarda her numara (tire/boşluksuz, katlanmış: "d100") + il; numarasızlarda katlanmış
  ad + il. Numarasız parça, aynı ildeki bir numaralı grubun en sık adını taşıyorsa o gruba katılır.
- uzunluk_km: tek yönlü parçalar (oneway=yes, motorway) yarım sayılır; bölünmüş yolun iki yönü
  toplamda bir kez sayılmış olur.
- Noktalar: yol üstünde her 100 m (ilki 50 m'de), kavşak düğümlerine (iki ya da daha çok yolun
  paylaştığı düğüm) 60 m'den yakın noktalar atlanır; her noktada parçanın Valhalla yol sınıfı.
"""
import json
import math
import re
import sqlite3
import sys
import time
from collections import Counter, defaultdict

import osmium
import shapely
from shapely import wkb as swkb
from shapely.geometry import MultiLineString, mapping

SEMA = """
CREATE TABLE silinebilir_yol(
  id INTEGER PRIMARY KEY,
  anahtar TEXT,
  ad TEXT,
  ref TEXT,
  il TEXT,
  uzunluk_km REAL,
  cizgi TEXT,
  noktalar TEXT
);
CREATE VIRTUAL TABLE silinebilir_yol_fts USING fts5(anahtar, ad, ref, content='silinebilir_yol',
  content_rowid='id', tokenize="unicode61 remove_diacritics 2");
"""

ANA = {"motorway", "trunk", "primary", "secondary"}
YAYA = {"footway", "path", "cycleway", "steps", "pedestrian"}
TAKMA = {"d100": "E5", "o1": "TEM", "o2": "TEM", "o3": "TEM", "o4": "TEM", "o7": "Kuzey Marmara"}
GECERLI_NUMARA = re.compile(r"[a-z]{1,3}\d{1,4}[a-z]?")
ULUSAL = ("d", "o")  # Türkiye devlet yolu / otoyol: gösterimde yol adı da yazılır
ADIM_M = 100
KAVSAK_M = 60
SADELESTIR_DERECE = 5 / 111000.0

KATLAMA = str.maketrans({"ı": "i", "ş": "s", "ç": "c", "ğ": "g", "ö": "o", "ü": "u",
                         "â": "a", "î": "i", "û": "u"})


def katla(s):
    return (s or "").replace("İ", "i").replace("I", "ı").lower().translate(KATLAMA)


def numara_anahtari(r):
    return katla(r.replace("-", "").replace(" ", ""))


def numara_gosterim(anahtar):
    m = re.fullmatch(r"([a-z]+)(\d.*)", anahtar)
    return f"{m.group(1).upper()}-{m.group(2).upper()}" if m else anahtar.upper()


def mesafe(a, b):
    """(lat, lon) noktaları arası yaklaşık metre."""
    kx = 111000 * math.cos(math.radians((a[0] + b[0]) / 2))
    return math.hypot((b[1] - a[1]) * kx, (b[0] - a[0]) * 111000)


class Topla(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.yollar = []          # dict: id, sinif, refler, ad, dugumler [(ref, lat, lon)]
        self.iller = []           # (ad, geom)
        self.wkb = osmium.geom.WKBFactory()

    def way(self, w):
        hw = w.tags.get("highway", "")
        if hw not in ANA:
            return
        refler = [r.strip() for k in ("ref", "int_ref") for r in w.tags.get(k, "").split(";") if r.strip()]
        ad = w.tags.get("name:tr") or w.tags.get("name") or ""
        if not refler and not ad:
            return
        try:
            dugumler = [(n.ref, n.location.lat, n.location.lon) for n in w.nodes]
        except Exception:
            return
        ow = w.tags.get("oneway", "")
        # tek yönlü parça (bölünmüş yolun bir yönü): gösterilen uzunlukta yarım sayılır.
        # OSM kuralı: motorway etiketsizse de tek yönlüdür.
        tek_yon = ow in ("yes", "1", "true", "-1") or (hw == "motorway" and ow not in ("no", "0", "false"))
        self.yollar.append({"id": w.id, "sinif": hw, "refler": refler, "ad": ad, "dugumler": dugumler,
                            "kat": 0.5 if tek_yon else 1.0})

    def area(self, a):
        if a.tags.get("boundary") != "administrative" or a.tags.get("admin_level") != "4":
            return
        ad = a.tags.get("name:tr") or a.tags.get("name")
        if not ad:
            return
        try:
            g = swkb.loads(self.wkb.create_multipolygon(a), hex=True)
            if not g.is_valid:
                g = shapely.make_valid(g)
        except Exception:
            return
        self.iller.append((ad, g))


class DugumSay(osmium.SimpleHandler):
    """Sadece hedef yolların düğümleri için: kaç (yaya olmayan) yol bu düğümü kullanıyor."""

    def __init__(self, hedef):
        super().__init__()
        self.say = dict.fromkeys(hedef, 0)

    def way(self, w):
        hw = w.tags.get("highway", "")
        if not hw or hw in YAYA:
            return
        s = self.say
        for n in w.nodes:
            if n.ref in s:
                s[n.ref] += 1


def yasak_noktalar(yollar, dugum_sayisi):
    out = []
    for y in yollar:
        pts = y["dugumler"]
        kavsaklar = [(la, lo) for ref, la, lo in pts if dugum_sayisi.get(ref, 0) > 1]
        kalan = ADIM_M / 2
        for (_, a1, o1), (_, a2, o2) in zip(pts, pts[1:]):
            L = mesafe((a1, o1), (a2, o2))
            d = kalan
            while d < L:
                t = d / L
                p = (a1 + (a2 - a1) * t, o1 + (o2 - o1) * t)
                if all(mesafe(p, k) > KAVSAK_M for k in kavsaklar):
                    out.append([round(p[0], 6), round(p[1], 6), y["sinif"]])
                d += ADIM_M
            kalan = d - L
    return out


def yuvarla(o):
    if isinstance(o, (list, tuple)):
        if o and isinstance(o[0], float):
            return [round(x, 6) for x in o]
        return [yuvarla(x) for x in o]
    return o


def main():
    girdi, db_yolu = sys.argv[1:3]
    rapor = sys.argv[3] if len(sys.argv) > 3 else None
    t0 = time.time()
    t = Topla()
    t.apply_file(girdi, locations=True, idx="flex_mem")
    hedef = {ref for y in t.yollar for ref, _, _ in y["dugumler"]}
    d = DugumSay(hedef)
    d.apply_file(girdi)
    print(f"okuma {time.time()-t0:.0f} sn: {len(t.yollar)} yol, {len(t.iller)} il, {len(hedef)} düğüm", flush=True)

    # İl ataması: yolun orta düğümü
    il_adlari = [a for a, _ in t.iller]
    agac = shapely.STRtree([g for _, g in t.iller]) if t.iller else None
    ortalar = shapely.points([y["dugumler"][len(y["dugumler"]) // 2][2] for y in t.yollar],
                             [y["dugumler"][len(y["dugumler"]) // 2][1] for y in t.yollar])
    il_of = [""] * len(t.yollar)
    if agac is not None and len(t.yollar):
        gi, ai = agac.query(ortalar, predicate="within")
        for i, j in zip(gi, ai):
            il_of[i] = il_adlari[j]

    # Gruplama
    gruplar = defaultdict(list)          # (anahtar, il) -> yol indeksleri
    numarali = set()
    adsiz_bekleyen = []
    for i, y in enumerate(t.yollar):
        # sadece "harf(ler) + rakam" biçimli numaralar (d100, o7, e80, ah1); "5", "AH" gibi bozuk yazımlar atılır
        y["refler"] = [r for r in y["refler"] if GECERLI_NUMARA.fullmatch(numara_anahtari(r))]
        if y["refler"]:
            for r in dict.fromkeys(numara_anahtari(r) for r in y["refler"]):
                gruplar[(r, il_of[i])].append(i)
                numarali.add((r, il_of[i]))
        else:
            adsiz_bekleyen.append(i)
    # numaralı grupların en sık adı -> grup
    ad_grup = {}
    for k in numarali:
        adlar = Counter(katla(t.yollar[i]["ad"]) for i in gruplar[k] if t.yollar[i]["ad"])
        if adlar:
            ad_grup.setdefault((adlar.most_common(1)[0][0], k[1]), []).append(k)
    katilan = 0
    for i in adsiz_bekleyen:
        a = katla(t.yollar[i]["ad"])
        hedefler = ad_grup.get((a, il_of[i]))
        if hedefler:
            for k in hedefler:
                gruplar[k].append(i)
            katilan += 1
        else:
            gruplar[(a, il_of[i])].append(i)

    con = sqlite3.connect(db_yolu)
    con.execute("DROP TABLE IF EXISTS silinebilir_yol_fts")
    con.execute("DROP TABLE IF EXISTS silinebilir_yol")
    con.executescript(SEMA)
    satirlar = []
    for (anahtar, il), idx in gruplar.items():
        yollar = [t.yollar[i] for i in idx]
        nokta = yasak_noktalar(yollar, d.say)
        if not nokta:
            continue
        uz = sum(y["kat"] * mesafe((a1, o1), (a2, o2)) for y in yollar
                 for (_, a1, o1), (_, a2, o2) in zip(y["dugumler"], y["dugumler"][1:])) / 1000
        if (anahtar, il) in numarali:
            yazimlar = Counter(r for y in yollar for r in y["refler"] if numara_anahtari(r) == anahtar)
            ref = yazimlar.most_common(1)[0][0] if yazimlar else numara_gosterim(anahtar)
            gos = numara_gosterim(anahtar)
            adlar = Counter(y["ad"] for y in yollar if y["ad"])
            if anahtar == "o7":
                ad = f"Kuzey Marmara Otoyolu ({gos})"
            elif anahtar in TAKMA:
                ad = f"{gos} ({TAKMA[anahtar]})"
            elif adlar and anahtar.startswith(ULUSAL) and anahtar[1:2].isdigit():
                ad = f"{gos} ({adlar.most_common(1)[0][0]})"
            else:
                ad = gos
        else:
            ref = ""
            ad = Counter(y["ad"] for y in yollar).most_common(1)[0][0]
        cizgi = MultiLineString([[(lo, la) for _, la, lo in y["dugumler"]] for y in yollar])
        cizgi = shapely.line_merge(cizgi).simplify(SADELESTIR_DERECE, preserve_topology=False)
        if cizgi.geom_type == "LineString":
            cizgi = MultiLineString([cizgi])
        gj = {"type": "MultiLineString", "coordinates": yuvarla(mapping(cizgi)["coordinates"])}
        satirlar.append((anahtar, ad, ref, il, round(uz, 2),
                         json.dumps(gj, separators=(",", ":")),
                         json.dumps(nokta, separators=(",", ":"), ensure_ascii=False)))
    satirlar.sort(key=lambda s: (s[0], -s[4]))
    for n, s in enumerate(satirlar, 1):
        con.execute("INSERT INTO silinebilir_yol VALUES (?,?,?,?,?,?,?,?)", (n, *s))
        con.execute("INSERT INTO silinebilir_yol_fts(rowid, anahtar, ad, ref) VALUES (?,?,?,?)",
                    (n, katla(s[0]), katla(s[1]), katla(s[2])))
    con.execute("INSERT INTO silinebilir_yol_fts(silinebilir_yol_fts) VALUES('optimize')")
    con.commit()
    con.execute("VACUUM")
    con.close()

    numara_satir = sum(1 for s in satirlar if s[2])
    toplam_nokta = sum(len(json.loads(s[6])) for s in satirlar)
    metin = ["## Yol adıyla silme tabloları", "",
             f"- Satır: {len(satirlar)} (numaralı {numara_satir}, adlı {len(satirlar) - numara_satir})",
             f"- Numaralı gruba katılan numarasız parça: {katilan}",
             f"- Toplam yasak nokta: {toplam_nokta}",
             f"- İli bulunamayan satır: {sum(1 for s in satirlar if not s[3])}",
             f"- Süre: {time.time()-t0:.0f} sn", ""]
    print("\n".join(metin))
    if rapor:
        with open(rapor, "w", encoding="utf-8") as f:
            f.write("\n".join(metin))


if __name__ == "__main__":
    main()
