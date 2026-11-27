#!/usr/bin/env python3
"""Yasak bölge ve virajlı yol testleri (8002: tüm Türkiye sunucusu).

Kullanım: test_yasak_viraj.py RAPOR_KLASORU
"""
import json
import math
import os
import sys
import urllib.error
import urllib.request

sys.path.insert(0, os.path.dirname(__file__))
from test_rotalar import polyline6  # noqa: E402

KOK = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
with open(os.path.join(KOK, "veri", "yasak-bolgeler.geojson"), encoding="utf-8") as f:
    BOLGELER = [ft["geometry"]["coordinates"][0] for ft in json.load(f)["features"]]

N = {
    "Okmeydanı": (41.0650, 28.9550),
    "Ortaköy": (41.0475, 29.0260),
    "Taksim": (41.0370, 28.9850),
    "Levent": (41.0820, 29.0100),
    "Kağıthane": (41.0800, 28.9700),
    "Beşiktaş iskele": (41.0420, 29.0070),
    "Nişantaşı (içeride)": (41.0500, 28.9940),
    "Kadıköy": (40.9903, 29.0290),
    "Şile": (41.1760, 29.6120),
    "Bursa": (40.1950, 29.0600),
    "Uludağ": (40.1000, 29.1300),
}


def icinde(lat, lon, halka):
    ic = False
    j = len(halka) - 1
    for i in range(len(halka)):
        xi, yi = halka[i]
        xj, yj = halka[j]
        if (yi > lat) != (yj > lat) and lon < (xj - xi) * (lat - yi) / (yj - yi) + xi:
            ic = not ic
        j = i
    return ic


def sik(sekil, adim_m=15):
    out = []
    for (a, b), (c, d) in zip(sekil, sekil[1:]):
        uz = math.hypot((d - b) * 84000, (c - a) * 111000)
        n = max(1, int(uz / adim_m))
        for k in range(n):
            t = k / n
            out.append((a + (c - a) * t, b + (d - b) * t))
    if sekil:
        out.append(sekil[-1])
    return out


def iste(govde):
    req = urllib.request.Request("http://localhost:8002/route", data=json.dumps(govde).encode(),
                                 headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            return json.load(r), None
    except urllib.error.HTTPError as e:
        return None, e.read().decode(errors="replace")[:200]
    except Exception as e:  # noqa
        return None, str(e)[:200]


def govde(a, b, yasak=True, ek=None):
    g = {"locations": [{"lat": N[a][0], "lon": N[a][1]}, {"lat": N[b][0], "lon": N[b][1]}],
         "costing": "motorcycle", "units": "kilometers"}
    if yasak:
        g["exclude_polygons"] = BOLGELER
    if ek:
        g.update(ek)
    return g


def sekil_al(trip):
    s = []
    for leg in trip["legs"]:
        s += polyline6(leg["shape"])
    return s


def icerideki_m(sekil):
    nokta = sik(sekil)
    say = sum(1 for la, lo in nokta if any(icinde(la, lo, h) for h in BOLGELER))
    return say * 15


def viraj_puani(sekil):
    """km başına toplam yön değişimi (derece). 10 m'den kısa parçalar atlanır."""
    toplam = 0.0
    uz = 0.0
    onceki = None
    for (a, b), (c, d) in zip(sekil, sekil[1:]):
        dx, dy = (d - b) * 84000, (c - a) * 111000
        L = math.hypot(dx, dy)
        uz += L
        if L < 10:
            continue
        yon = math.degrees(math.atan2(dy, dx))
        if onceki is not None:
            fark = abs((yon - onceki + 180) % 360 - 180)
            if fark < 120:  # U dönüşleri ve kavşak zıplamaları sayılmasın
                toplam += fark
        onceki = yon
    return toplam / (uz / 1000) if uz else 0


def main():
    rapor = sys.argv[1]
    s = ["## Yasak bölge testi (Mecidiyeköy - Şişli - Zincirlikuyu)", "",
         "| Rota | Yasaksız km | Yasaklı km | Yasaklı rotada bölge içinde |", "|---|---|---|---|"]
    basarisiz = 0
    for a, b in [("Okmeydanı", "Ortaköy"), ("Taksim", "Levent"), ("Kağıthane", "Beşiktaş iskele"),
                 ("Levent", "Kadıköy"), ("Ortaköy", "Okmeydanı")]:
        serbest, _ = iste(govde(a, b, yasak=False))
        yasakli, hata = iste(govde(a, b))
        km0 = f"{serbest['trip']['summary']['length']:.1f}" if serbest else "-"
        if hata:
            s.append(f"| {a} → {b} | {km0} | HATA | {hata} |")
            basarisiz += 1
            continue
        ic = icerideki_m(sekil_al(yasakli["trip"]))
        if ic > 0:
            basarisiz += 1
        s.append(f"| {a} → {b} | {km0} | {yasakli['trip']['summary']['length']:.1f} | "
                 f"{'GİRDİ ~' + str(ic) + ' m' if ic else 'girmedi'} |")

    s += ["", "### Varış bölgenin içinde", ""]
    yasakli, hata = iste(govde("Taksim", "Nişantaşı (içeride)"))
    if hata:
        s.append(f"- Yasak açıkken: rota yok ({hata})")
    else:
        s.append(f"- Yasak açıkken: rota var, bölge içinde ~{icerideki_m(sekil_al(yasakli['trip']))} m")
    serbest, _ = iste(govde("Taksim", "Nişantaşı (içeride)", yasak=False))
    if serbest:
        s.append(f"- Yasak kapalıyken: bölge içinde ~{icerideki_m(sekil_al(serbest['trip']))} m")

    s += ["", "## Virajlı yol testi (alternatif rotalar)", "",
          "| Rota | Seçenek | km | dk | Viraj puanı (°/km) |", "|---|---|---|---|---|"]
    for a, b in [("Kadıköy", "Şile"), ("Bursa", "Uludağ")]:
        cevap, hata = iste(govde(a, b, yasak=False, ek={"alternates": 3}))
        if hata:
            s.append(f"| {a} → {b} | HATA | | | {hata} |")
            continue
        triplar = [cevap["trip"]] + [x["trip"] for x in cevap.get("alternates", [])]
        for i, t in enumerate(triplar):
            ad = "ana" if i == 0 else f"alternatif {i}"
            s.append(f"| {a} → {b} | {ad} | {t['summary']['length']:.1f} | "
                     f"{t['summary']['time'] / 60:.0f} | {viraj_puani(sekil_al(t)):.0f} |")

    s += ["", f"Yasak bölge ihlali / hata: {basarisiz}", ""]
    metin = "\n".join(s)
    with open(os.path.join(rapor, "rapor-yasak-viraj.md"), "w", encoding="utf-8") as f:
        f.write(metin)
    print(metin)
    sys.exit(1 if basarisiz else 0)


if __name__ == "__main__":
    main()
