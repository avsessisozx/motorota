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
    "Ortaköy (içeride)": (41.0475, 29.0260),
    "Bebek": (41.0770, 29.0430),
    "Kabataş": (41.0365, 28.9930),
    "Taksim": (41.0370, 28.9850),
    "Levent": (41.0820, 29.0100),
    "Kağıthane": (41.0800, 28.9700),
    "Beşiktaş iskele (sınırda)": (41.0420, 29.0070),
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
    for a, b in [("Okmeydanı", "Bebek"), ("Taksim", "Levent"), ("Kağıthane", "Kabataş"),
                 ("Levent", "Kadıköy"), ("Bebek", "Okmeydanı")]:
        for x in (a, b):
            if any(icinde(N[x][0], N[x][1], h) for h in BOLGELER):
                s.append(f"| UYARI: {x} bölgenin içinde, test noktası yanlış | | | |")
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

    s += ["", "### Varış bölgenin içinde (iki parçalı rota: dışarıdan en yakın girişe, sonra varışa)", "",
          "| Rota | Yasaksız: içeride | İki parçalı: içeride | İki parçalı km | Yasaksız km |",
          "|---|---|---|---|---|"]
    for a, b in [("Taksim", "Nişantaşı (içeride)"), ("Okmeydanı", "Ortaköy (içeride)"),
                 ("Levent", "Beşiktaş iskele (sınırda)"), ("Kadıköy", "Nişantaşı (içeride)")]:
        serbest, hata = iste(govde(a, b, yasak=False))
        if hata:
            s.append(f"| {a} → {b} | HATA {hata} | | | |")
            basarisiz += 1
            continue
        ss = sik(sekil_al(serbest["trip"]))
        giris = None
        for la, lo in reversed(ss):
            if not any(icinde(la, lo, h) for h in BOLGELER):
                giris = (la, lo)
                break
        N["_giris"] = giris
        p1, h1 = iste(govde(a, "_giris"))
        p2, h2 = iste(govde("_giris", b, yasak=False))
        if h1 or h2:
            s.append(f"| {a} → {b} | {icerideki_m(sekil_al(serbest['trip']))} m | HATA {h1 or h2} | | |")
            basarisiz += 1
            continue
        ic = icerideki_m(sekil_al(p1["trip"])) + icerideki_m(sekil_al(p2["trip"]))
        km = p1["trip"]["summary"]["length"] + p2["trip"]["summary"]["length"]
        s.append(f"| {a} → {b} | {icerideki_m(sekil_al(serbest['trip']))} m | {ic} m | {km:.1f} | "
                 f"{serbest['trip']['summary']['length']:.1f} |")

    s += ["", "## Virajlı yol testi (aday rotalar, en fazla %30 daha uzun süre)", "",
          "| Rota | Aday | km | dk | Viraj puanı (°/km) | Seçilen |", "|---|---|---|---|---|---|"]
    adaylar = {
        "normal": {},
        "otoyolsuz": {"costing_options": {"motorcycle": {"use_highways": 0.0}}},
        "otoyolsuz+ikincil": {"costing_options": {"motorcycle": {"use_highways": 0.0, "use_trails": 1.0}}},
        "kısa": {"costing_options": {"motorcycle": {"shortest": True}}},
    }
    for a, b in [("Kadıköy", "Şile"), ("Bursa", "Uludağ"), ("Taksim", "Levent")]:
        liste = []
        for ad, ek in adaylar.items():
            ek = dict(ek, alternates=2)
            cevap, hata = iste(govde(a, b, yasak=True, ek=ek))
            if hata:
                continue
            triplar = [cevap["trip"]] + [x["trip"] for x in cevap.get("alternates", [])]
            for i, t in enumerate(triplar):
                liste.append((f"{ad}{'' if i == 0 else ' alt' + str(i)}", t))
        if not liste:
            s.append(f"| {a} → {b} | HATA | | | | |")
            continue
        en_hizli = min(t["summary"]["time"] for _, t in liste)
        uygun = [(ad, t, viraj_puani(sekil_al(t))) for ad, t in liste
                 if t["summary"]["time"] <= en_hizli * 1.3]
        secilen = max(uygun, key=lambda x: x[2])[0]
        for ad, t in liste:
            v = viraj_puani(sekil_al(t))
            s.append(f"| {a} → {b} | {ad} | {t['summary']['length']:.1f} | {t['summary']['time'] / 60:.0f} "
                     f"| {v:.0f} | {'✔' if ad == secilen else ''} |")

    s += ["", f"Yasak bölge ihlali / hata: {basarisiz}", ""]
    metin = "\n".join(s)
    with open(os.path.join(rapor, "rapor-yasak-viraj.md"), "w", encoding="utf-8") as f:
        f.write(metin)
    print(metin)
    sys.exit(1 if basarisiz else 0)


if __name__ == "__main__":
    main()
