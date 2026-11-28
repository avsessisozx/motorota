#!/usr/bin/env python3
"""paket.json yazar (ARAYUZ.md biçimi).

Kullanım: paket_json.py KLASOR SURUM [ek bilgi anahtar=değer ...]
"""
import datetime
import hashlib
import json
import os
import sys

DOSYALAR = ("rota.tar", "harita.pmtiles", "arama.sqlite")
SINIR = 2 * 1024 ** 3  # GitHub Release dosya sınırı


def sha256(yol):
    h = hashlib.sha256()
    with open(yol, "rb") as f:
        for parca in iter(lambda: f.read(1 << 20), b""):
            h.update(parca)
    return h.hexdigest()


def main():
    klasor, surum = sys.argv[1:3]
    paket = {"surum": surum,
             "tarih": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
             "dosyalar": {}}
    for ek in sys.argv[3:]:
        k, v = ek.split("=", 1)
        paket[k] = v
    for ad in DOSYALAR:
        yol = os.path.join(klasor, ad)
        boyut = os.path.getsize(yol)
        if boyut >= SINIR:
            sys.exit(f"{ad} 2 GB sınırını aşıyor: {boyut}")
        paket["dosyalar"][ad] = {"boyut": boyut, "sha256": sha256(yol)}
    with open(os.path.join(klasor, "paket.json"), "w", encoding="utf-8") as f:
        json.dump(paket, f, ensure_ascii=False, indent=1)
    print(json.dumps(paket, ensure_ascii=False, indent=1))


if __name__ == "__main__":
    main()
