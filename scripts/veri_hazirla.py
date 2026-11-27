#!/usr/bin/env python3
"""Yol silme ve şerit verisi ölçümü.

Kullanım: veri_hazirla.py GIRDI.pbf CIKTI.pbf yol-silme.txt RAPOR_KLASORU
- Listedeki isimleri taşıyan köprü/tünel yollarını siler.
- İstanbul'daki ana yollarda şerit (turn:lanes) verisinin oranını ölçer.
"""
import json
import os
import sys

import osmium
from osmium.geom import haversine_distance

ISTANBUL = (27.95, 40.80, 29.95, 41.60)  # min_lon, min_lat, max_lon, max_lat
ANA_YOLLAR = {
    "motorway", "trunk", "primary", "secondary", "tertiary",
    "motorway_link", "trunk_link", "primary_link", "secondary_link",
}
ISIM_ANAHTARLARI = ("name", "tunnel:name", "bridge:name", "alt_name", "official_name")


def tr_kucuk(s: str) -> str:
    return s.replace("İ", "i").replace("I", "ı").lower()


def istanbul_icinde(lon: float, lat: float) -> bool:
    a, b, c, d = ISTANBUL
    return a <= lon <= c and b <= lat <= d


class Tarayici(osmium.SimpleHandler):
    def __init__(self, isimler):
        super().__init__()
        self.isimler = isimler
        self.silinecek = set()
        self.eslesme = {i: [] for i in isimler}
        self.serit = {"toplam_km": 0.0, "lanes_km": 0.0, "turn_lanes_km": 0.0,
                      "toplam_yol": 0, "turn_lanes_yol": 0}

    def way(self, w):
        hw = w.tags.get("highway")
        if not hw:
            return
        # Yol silme: sadece köprü/tünel olarak işaretli ana yollar
        # (aynı adı taşıyan küçük köy köprüleri silinmesin)
        if ("bridge" in w.tags or "tunnel" in w.tags) and hw in ANA_YOLLAR:
            adlar = [tr_kucuk(w.tags.get(k, "")) for k in ISIM_ANAHTARLARI]
            for isim in self.isimler:
                aranan = tr_kucuk(isim)
                if any(aranan in ad for ad in adlar if ad):
                    self.silinecek.add(w.id)
                    try:
                        n = w.nodes[len(w.nodes) // 2]
                        orta = [n.location.lat, n.location.lon]
                        uzunluk = haversine_distance(w.nodes)
                    except Exception:
                        orta, uzunluk = None, 0
                    self.eslesme[isim].append({
                        "id": w.id, "ad": w.tags.get("name", ""),
                        "highway": hw, "orta": orta, "uzunluk_m": round(uzunluk),
                    })
                    break
        # Şerit ölçümü
        if hw in ANA_YOLLAR:
            try:
                ilk = w.nodes[0].location
                if not istanbul_icinde(ilk.lon, ilk.lat):
                    return
                uz = haversine_distance(w.nodes) / 1000.0
            except Exception:
                return
            s = self.serit
            s["toplam_km"] += uz
            s["toplam_yol"] += 1
            if "lanes" in w.tags:
                s["lanes_km"] += uz
            if any(t.k.startswith("turn:lanes") for t in w.tags):
                s["turn_lanes_km"] += uz
                s["turn_lanes_yol"] += 1


class Yazici(osmium.SimpleHandler):
    def __init__(self, cikti, silinecek):
        super().__init__()
        self.w = osmium.SimpleWriter(cikti)
        self.silinecek = silinecek
        self.atlanan = 0

    def node(self, n):
        self.w.add_node(n)

    def way(self, w):
        if w.id in self.silinecek:
            self.atlanan += 1
            return
        self.w.add_way(w)

    def relation(self, r):
        self.w.add_relation(r)

    def kapat(self):
        self.w.close()


def main():
    girdi, cikti, liste, rapor_dir = sys.argv[1:5]
    with open(liste, encoding="utf-8") as f:
        isimler = [l.strip() for l in f if l.strip() and not l.strip().startswith("#")]

    t = Tarayici(isimler)
    t.apply_file(girdi, locations=True)

    if os.path.exists(cikti):
        os.remove(cikti)
    y = Yazici(cikti, t.silinecek)
    y.apply_file(girdi)
    y.kapat()

    s = t.serit
    oran_turn = 100 * s["turn_lanes_km"] / s["toplam_km"] if s["toplam_km"] else 0
    oran_lanes = 100 * s["lanes_km"] / s["toplam_km"] if s["toplam_km"] else 0

    sonuc = {"eslesme": t.eslesme, "silinen_yol_sayisi": y.atlanan,
             "serit": {**{k: round(v, 1) for k, v in s.items()},
                       "turn_lanes_orani_yuzde": round(oran_turn, 1),
                       "lanes_orani_yuzde": round(oran_lanes, 1)}}
    with open(os.path.join(rapor_dir, "veri.json"), "w", encoding="utf-8") as f:
        json.dump(sonuc, f, ensure_ascii=False, indent=1)

    satirlar = ["## Yol silme", ""]
    for isim, liste_ in t.eslesme.items():
        durum = "BULUNAMADI" if not liste_ else f"{len(liste_)} yol parçası silindi"
        satirlar.append(f"- **{isim}**: {durum}")
    satirlar += ["", f"Toplam silinen yol parçası: {y.atlanan}", "",
                 "## İstanbul şerit verisi (ana yollar)", "",
                 f"- Ana yol uzunluğu: {s['toplam_km']:.0f} km ({s['toplam_yol']} parça)",
                 f"- Şerit sayısı (lanes) olan: %{oran_lanes:.1f}",
                 f"- Dönüş şeridi (turn:lanes) olan: %{oran_turn:.1f} "
                 f"({s['turn_lanes_yol']} parça)", ""]
    with open(os.path.join(rapor_dir, "rapor-veri.md"), "w", encoding="utf-8") as f:
        f.write("\n".join(satirlar))
    print("\n".join(satirlar))


if __name__ == "__main__":
    main()
