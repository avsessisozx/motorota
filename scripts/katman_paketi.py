#!/usr/bin/env python3
"""Katmanlı paket denemesi.

Kullanım: katman_paketi.py TAM_TILES ALT_TILES
Tüm Türkiye'nin ana yol katmanlarını (0 ve 1) kopyalar, sokak katmanından (2)
sadece İstanbul'u alır. Böylece "ana yollar her yerde + sadece İstanbul sokakları"
durumundaki bir telefonu taklit eder. Boyutları yazdırır.
"""
import json
import os
import shutil
import sys

ISTANBUL = (27.95, 40.80, 29.95, 41.60)
L2_BOYUT = 0.25
L2_SUTUN = int(360 / L2_BOYUT)


def klasor_boyutu(yol):
    t = 0
    for kok, _, dosyalar in os.walk(yol):
        for d in dosyalar:
            t += os.path.getsize(os.path.join(kok, d))
    return t


def main():
    tam, alt = sys.argv[1], sys.argv[2]
    if os.path.exists(alt):
        shutil.rmtree(alt)
    os.makedirs(alt)
    for lvl in ("0", "1"):
        if os.path.isdir(os.path.join(tam, lvl)):
            shutil.copytree(os.path.join(tam, lvl), os.path.join(alt, lvl))

    a, b, c, d = ISTANBUL
    kok2 = os.path.join(tam, "2")
    kopya = 0
    for kok, _, dosyalar in os.walk(kok2):
        for f in dosyalar:
            if not f.endswith(".gph"):
                continue
            tam_yol = os.path.join(kok, f)
            rel = os.path.relpath(tam_yol, kok2)
            tid = int(rel.replace(os.sep, "")[:-4])
            satir, sutun = divmod(tid, L2_SUTUN)
            lat0 = -90 + satir * L2_BOYUT
            lon0 = -180 + sutun * L2_BOYUT
            if lon0 + L2_BOYUT > a and lon0 < c and lat0 + L2_BOYUT > b and lat0 < d:
                hedef = os.path.join(alt, "2", rel)
                os.makedirs(os.path.dirname(hedef), exist_ok=True)
                shutil.copy2(tam_yol, hedef)
                kopya += 1

    mb = lambda x: round(x / 1024 / 1024, 1)
    boyut = {
        "tam_toplam_mb": mb(klasor_boyutu(tam)),
        "katman0_mb": mb(klasor_boyutu(os.path.join(tam, "0"))),
        "katman1_mb": mb(klasor_boyutu(os.path.join(tam, "1"))),
        "katman2_tum_turkiye_mb": mb(klasor_boyutu(kok2)),
        "katman2_istanbul_mb": mb(klasor_boyutu(os.path.join(alt, "2"))),
        "istanbul_tile_sayisi": kopya,
        "alt_paket_toplam_mb": mb(klasor_boyutu(alt)),
    }
    print(json.dumps(boyut, ensure_ascii=False, indent=1))
    with open(os.path.join(os.path.dirname(os.path.abspath(alt)), "boyut.json"), "w") as f:
        json.dump(boyut, f, indent=1)


if __name__ == "__main__":
    main()
