#!/usr/bin/env python3
"""Katmanlı paket denemesi.

Kullanım: katman_paketi.py TAM_TILES ALT_TILES AD BBOX [BBOX ...]
BBOX = min_lon,min_lat,max_lon,max_lat
Tüm Türkiye'nin ana yol katmanlarını (0 ve 1) kopyalar, sokak katmanından (2)
sadece verilen kutulara değen parçaları alır. Telefonda "ana yollar her yerde,
sokaklar sadece indirilen yerlerde" durumunu taklit eder.
"""
import json
import os
import shutil
import sys

L2_BOYUT = 0.25
L2_SUTUN = int(360 / L2_BOYUT)


def klasor_boyutu(yol):
    t = 0
    for kok, _, dosyalar in os.walk(yol):
        for d in dosyalar:
            t += os.path.getsize(os.path.join(kok, d))
    return t


def l2_kutusu(tid):
    satir, sutun = divmod(tid, L2_SUTUN)
    lat0 = -90 + satir * L2_BOYUT
    lon0 = -180 + sutun * L2_BOYUT
    return lon0, lat0, lon0 + L2_BOYUT, lat0 + L2_BOYUT


def l2_id(lat, lon):
    return int((lat + 90) // L2_BOYUT) * L2_SUTUN + int((lon + 180) // L2_BOYUT)


def l2_dosyalari(tam):
    kok2 = os.path.join(tam, "2")
    for kok, _, dosyalar in os.walk(kok2):
        for f in dosyalar:
            if f.endswith(".gph"):
                p = os.path.join(kok, f)
                rel = os.path.relpath(p, kok2)
                yield int(rel.replace(os.sep, "")[:-4]), p, rel


def paket_yap(tam, alt, kutular=(), idler=()):
    if os.path.exists(alt):
        shutil.rmtree(alt)
    os.makedirs(alt)
    for lvl in ("0", "1"):
        if os.path.isdir(os.path.join(tam, lvl)):
            shutil.copytree(os.path.join(tam, lvl), os.path.join(alt, lvl))
    idler = set(idler)
    kopya = 0
    for tid, p, rel in l2_dosyalari(tam):
        x0, y0, x1, y1 = l2_kutusu(tid)
        icinde = tid in idler or any(
            x1 > a and x0 < c and y1 > b and y0 < d for a, b, c, d in kutular)
        if icinde:
            hedef = os.path.join(alt, "2", rel)
            os.makedirs(os.path.dirname(hedef), exist_ok=True)
            shutil.copy2(p, hedef)
            kopya += 1
    mb = lambda x: round(x / 1024 / 1024, 1)
    return {
        "katman0_mb": mb(klasor_boyutu(os.path.join(tam, "0"))),
        "katman1_mb": mb(klasor_boyutu(os.path.join(tam, "1"))),
        "katman2_tum_turkiye_mb": mb(klasor_boyutu(os.path.join(tam, "2"))),
        "sokak_parca_sayisi": kopya,
        "sokak_mb": mb(klasor_boyutu(os.path.join(alt, "2"))),
        "paket_toplam_mb": mb(klasor_boyutu(alt)),
    }


def boyut_kaydet(rapor_dir, ad, boyut):
    yol = os.path.join(rapor_dir, "boyut.json")
    hepsi = {}
    if os.path.exists(yol):
        with open(yol) as f:
            hepsi = json.load(f)
    hepsi[ad] = boyut
    with open(yol, "w") as f:
        json.dump(hepsi, f, ensure_ascii=False, indent=1)


def main():
    tam, alt, ad = sys.argv[1:4]
    kutular = [tuple(float(x) for x in k.split(",")) for k in sys.argv[4:]]
    boyut = paket_yap(tam, alt, kutular)
    print(ad, json.dumps(boyut, ensure_ascii=False))
    boyut_kaydet(os.path.dirname(os.path.abspath(alt)), ad, boyut)


if __name__ == "__main__":
    main()
