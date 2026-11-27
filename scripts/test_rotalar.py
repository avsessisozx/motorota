#!/usr/bin/env python3
"""Motosiklet rota testleri.

Kullanım: test_rotalar.py RAPOR_KLASORU
8002: tüm Türkiye (yollar silinmiş), 8003: katmanlı paket (ana yollar + İstanbul sokakları).
Silinen yollardan geçen rota çıkarsa test BAŞARISIZ sayılır.
"""
import json
import math
import os
import sys
import urllib.error
import urllib.request

NOKTALAR = {
    "Bakırköy": (40.9799, 28.8721),
    "Kadıköy": (40.9903, 29.0290),
    "Arnavutköy": (41.1840, 28.7400),
    "Beykoz Riva": (41.2120, 29.2190),
    "Gebze": (40.8020, 29.4300),
    "Yalova": (40.6550, 29.2750),
    "Ankara Kızılay": (39.9208, 32.8541),
    "Bolu merkez": (40.7350, 31.6070),
    "Kastamonu": (41.3760, 33.7760),
}
ROTALAR = [
    ("Bakırköy", "Kadıköy", "Avrasya Tüneli normalde en kısa yol"),
    ("Arnavutköy", "Beykoz Riva", "3. Köprü normalde en kısa yol"),
    ("Gebze", "Yalova", "Osmangazi Köprüsü normalde en kısa yol"),
    ("Kadıköy", "Ankara Kızılay", "şehirler arası"),
]
AYARLAR = {
    "varsayılan": {},
    "otoyolsuz": {"use_highways": 0.0},
    "ara yol/macera 0.7": {"use_trails": 0.7},
    "ara yol/macera 1.0": {"use_trails": 1.0},
}


def tr_kucuk(s):
    return s.replace("İ", "i").replace("I", "ı").lower()


def polyline6(s):
    i = lat = lon = 0
    out = []
    while i < len(s):
        for which in (0, 1):
            shift = res = 0
            while True:
                b = ord(s[i]) - 63
                i += 1
                res |= (b & 0x1F) << shift
                shift += 5
                if b < 0x20:
                    break
            d = ~(res >> 1) if res & 1 else res >> 1
            if which == 0:
                lat += d
            else:
                lon += d
        out.append((lat / 1e6, lon / 1e6))
    return out


def nokta_parca_m(p, a, b):
    lat0 = math.radians(p[0])
    kx = 111320 * math.cos(lat0)
    ky = 110540
    px, py = 0.0, 0.0
    ax, ay = (a[1] - p[1]) * kx, (a[0] - p[0]) * ky
    bx, by = (b[1] - p[1]) * kx, (b[0] - p[0]) * ky
    dx, dy = bx - ax, by - ay
    L = dx * dx + dy * dy
    t = 0 if L == 0 else max(0, min(1, ((px - ax) * dx + (py - ay) * dy) / L))
    cx, cy = ax + t * dx, ay + t * dy
    return math.hypot(cx, cy)


def rota(port, a, b, ayar):
    istek = {
        "locations": [{"lat": NOKTALAR[a][0], "lon": NOKTALAR[a][1]},
                      {"lat": NOKTALAR[b][0], "lon": NOKTALAR[b][1]}],
        "costing": "motorcycle",
        "costing_options": {"motorcycle": ayar},
        "turn_lanes": True,
        "units": "kilometers",
    }
    req = urllib.request.Request(f"http://localhost:{port}/route",
                                 data=json.dumps(istek).encode(),
                                 headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            return json.load(r), None
    except urllib.error.HTTPError as e:
        return None, e.read().decode(errors="replace")[:300]
    except Exception as e:  # noqa
        return None, str(e)[:300]


def incele(cevap, silinenler):
    trip = cevap["trip"]
    km = trip["summary"]["length"]
    dk = trip["summary"]["time"] / 60
    manevra = serit = 0
    adlar = set()
    sekil = []
    for leg in trip["legs"]:
        sekil += polyline6(leg["shape"])
        for m in leg["maneuvers"]:
            manevra += 1
            if m.get("lanes"):
                serit += 1
            for ad in m.get("street_names", []) or []:
                adlar.add(ad)
    ihlal = []
    for isim, parcalar in silinenler.items():
        if any(tr_kucuk(isim) in tr_kucuk(ad) for ad in adlar):
            ihlal.append(f"{isim} (sokak adında)")
            continue
        for p in parcalar:
            if not p.get("orta") or p.get("uzunluk_m", 0) < 200:
                continue
            en_yakin = min((nokta_parca_m(p["orta"], sekil[i], sekil[i + 1])
                            for i in range(len(sekil) - 1)), default=1e9)
            if en_yakin < 60:
                ihlal.append(f"{isim} (rota {en_yakin:.0f} m yakından geçiyor)")
                break
    return km, dk, manevra, serit, ihlal


def main():
    rapor_dir = sys.argv[1]
    with open(os.path.join(rapor_dir, "veri.json"), encoding="utf-8") as f:
        silinenler = json.load(f)["eslesme"]

    satir = ["## Rota testleri (motosiklet, tüm Türkiye, yollar silinmiş)", "",
             "| Rota | Ayar | km | dk | Şeritli dönüş | Silinen yol kullanıldı mı |",
             "|---|---|---|---|---|---|"]
    basarisiz = 0
    for a, b, _ in ROTALAR:
        for ad, ayar in AYARLAR.items():
            cevap, hata = rota(8002, a, b, ayar)
            if hata:
                satir.append(f"| {a} → {b} | {ad} | HATA | | | {hata} |")
                basarisiz += 1
                continue
            km, dk, mn, sr, ihlal = incele(cevap, silinenler)
            if ihlal:
                basarisiz += 1
            satir.append(f"| {a} → {b} | {ad} | {km:.1f} | {dk:.0f} | {sr}/{mn} | "
                         f"{'EVET: ' + ', '.join(ihlal) if ihlal else 'hayır'} |")

    satir += ["", "## Paket testleri (ana yollar tüm Türkiye + sokaklar sadece indirilen yerde)", "",
              "| Paket | Rota | Sonuç | km | Tam haritaya göre fark |", "|---|---|---|---|---|"]
    paket_testleri = [
        (8003, "sadece İstanbul", [("Bakırköy", "Kadıköy"), ("Kadıköy", "Ankara Kızılay")]),
        (8004, "İstanbul + Ankara merkezi", [("Kadıköy", "Ankara Kızılay"),
                                            ("Ankara Kızılay", "Kadıköy")]),
        (8005, "rota koridoru", [("Kadıköy", "Ankara Kızılay"), ("Bolu merkez", "Ankara Kızılay"),
                                 ("Kastamonu", "Ankara Kızılay")]),
    ]
    for port, paket, rotalar in paket_testleri:
        for a, b in rotalar:
            tam, _ = rota(8002, a, b, {})
            alt, hata = rota(port, a, b, {})
            if hata:
                satir.append(f"| {paket} | {a} → {b} | ÇALIŞMADI: {hata[:120]} | | |")
                continue
            km = alt["trip"]["summary"]["length"]
            fark = ""
            if tam:
                fark = f"{km - tam['trip']['summary']['length']:+.1f} km"
            satir.append(f"| {paket} | {a} → {b} | çalıştı | {km:.1f} | {fark} |")

    satir += ["", f"Başarısız rota testi: {basarisiz}", ""]
    metin = "\n".join(satir)
    with open(os.path.join(rapor_dir, "rapor-rota.md"), "w", encoding="utf-8") as f:
        f.write(metin)
    print(metin)
    sys.exit(1 if basarisiz else 0)


if __name__ == "__main__":
    main()
