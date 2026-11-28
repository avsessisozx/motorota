#!/usr/bin/env python3
"""rota.tar doğrulaması: valhalla_service sadece tile_extract ile (tile_dir boş) çalışırken
motosiklet rotası alınabiliyor mu, silinen yollar rotada var mı.

Kullanım: test_rota_tar.py SUNUCU_URL RAPOR.md
"""
import json
import sys
import urllib.request

ROTALAR = [
    # ad, başlangıç (lat, lon), varış (lat, lon), içinde geçmemesi gereken yol adları
    ("Taksim → Kadıköy", (41.0369, 28.9850), (40.9903, 29.0275), []),
    ("Kadıköy → Sultanahmet (Avrasya Tüneli silinmiş olmalı)", (40.9903, 29.0275),
     (41.0055, 28.9768), ["avrasya"]),
    ("Levent → Beykoz", (41.0819, 29.0110), (41.1340, 29.0920), []),
]


def tr_kucuk(s):
    return s.replace("İ", "i").replace("I", "ı").lower()


def rota(url, a, b):
    istek = {
        "locations": [{"lat": a[0], "lon": a[1]}, {"lat": b[0], "lon": b[1]}],
        "costing": "motorcycle", "units": "kilometers", "language": "tr-TR",
        "directions_options": {"language": "tr-TR"},
    }
    req = urllib.request.Request(url + "/route", data=json.dumps(istek).encode(),
                                 headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            return json.load(r), None
    except urllib.error.HTTPError as e:
        return None, e.read().decode(errors="replace")[:300]
    except Exception as e:  # noqa
        return None, str(e)


def main():
    url, rapor_yolu = sys.argv[1:3]
    hata = 0
    satir = ["## rota.tar testi (sadece tile_extract)", "",
             "| Rota | km | dk | Sonuç |", "|---|---|---|---|"]
    for ad, a, b, yasak in ROTALAR:
        cevap, h = rota(url, a, b)
        if h:
            hata += 1
            satir.append(f"| {ad} | | | HATA {h} |")
            continue
        ozet = cevap["trip"]["summary"]
        adlar = set()
        for leg in cevap["trip"]["legs"]:
            for m in leg["maneuvers"]:
                for s in m.get("street_names", []) + m.get("begin_street_names", []):
                    adlar.add(tr_kucuk(s))
        bulunan = [y for y in yasak if any(y in s for s in adlar)]
        durum = "✔" if not bulunan else f"SİLİNEN YOL KULLANILDI: {bulunan}"
        if bulunan:
            hata += 1
        satir.append(f"| {ad} | {ozet['length']:.1f} | {ozet['time']/60:.0f} | {durum} |")
    satir += ["", f"rota.tar testi hata: {hata}", ""]
    metin = "\n".join(satir)
    print(metin)
    with open(rapor_yolu, "w", encoding="utf-8") as f:
        f.write(metin)
    sys.exit(1 if hata else 0)


if __name__ == "__main__":
    main()
