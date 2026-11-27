#!/usr/bin/env python3
"""Rotaya göre indirme denemesi.

Kullanım: koridor.py TAM_TILES ALT_TILES
Tam haritada Kadıköy → Ankara rotasını hesaplar, rotanın geçtiği sokak
parçalarını (ve bir komşu halkasını) seçip sadece onlarla bir paket kurar.
"""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(__file__))
import katman_paketi as kp  # noqa: E402
import test_rotalar as tr  # noqa: E402


def main():
    tam, alt = sys.argv[1:3]
    cevap, hata = tr.rota(8002, "Kadıköy", "Ankara Kızılay", {})
    if hata:
        print("rota alınamadı:", hata)
        sys.exit(1)
    sekil = []
    for leg in cevap["trip"]["legs"]:
        sekil += tr.polyline6(leg["shape"])
    idler = set()
    for lat, lon in sekil:
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                idler.add(kp.l2_id(lat + dy * kp.L2_BOYUT, lon + dx * kp.L2_BOYUT))
    boyut = kp.paket_yap(tam, alt, idler=idler)
    print("koridor", json.dumps(boyut, ensure_ascii=False))
    kp.boyut_kaydet(os.path.dirname(os.path.abspath(alt)), "koridor_kadikoy_ankara", boyut)


if __name__ == "__main__":
    main()
