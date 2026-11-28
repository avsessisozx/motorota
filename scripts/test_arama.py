#!/usr/bin/env python3
"""arama.sqlite doğrulaması: şema ARAYUZ.md ile aynı mı, örnek sorgular sonuç veriyor mu.

Kullanım: test_arama.py arama.sqlite RAPOR.md
Sorgu, Rust tarafının yapacağı gibi katlanıp (ARAYUZ.md) her kelime önek olarak aranır.
"""
import sqlite3
import sys

BEKLENEN_SEMA = [
    "CREATE TABLE yer(id INTEGER PRIMARY KEY, ad TEXT, tur TEXT, il TEXT, ilce TEXT, mahalle TEXT,\n"
    "                 lat REAL, lon REAL, onem INTEGER)",
    "CREATE VIRTUAL TABLE yer_fts USING fts5(ad, il, ilce, mahalle, content='yer', content_rowid='id',\n"
    "                 tokenize=\"unicode61 remove_diacritics 2\")",
]

# (sorgu, beklenen tür, beklenen ilçe): ilk 10 sonuçtan birinde ikisi birden olmalı.
# Sıralama (önem + yakınlık) Rust tarafının işi; burada sadece verinin varlığı denetlenir.
SORGULAR = [
    ("kadıköy", {"ilce"}, "Kadıköy"),
    ("İSTİKLAL", {"sokak"}, "Beyoğlu"),
    ("nişantaşı", None, "Şişli"),
    ("shell", {"benzinlik"}, None),
    ("bağdat caddesi", {"sokak"}, None),
    # Katlama: Türkçe harfsiz yazım da bulmalı
    ("nisantasi", None, "Şişli"),
    ("kadikoy", {"ilce"}, "Kadıköy"),
    ("istiklal", {"sokak"}, "Beyoğlu"),
    ("ISTIKLAL", {"sokak"}, "Beyoğlu"),
]


def tr_kucuk(s):
    return s.replace("İ", "i").replace("I", "ı").lower()


KATLAMA = str.maketrans({"ı": "i", "ş": "s", "ç": "c", "ğ": "g", "ö": "o", "ü": "u",
                         "â": "a", "î": "i", "û": "u"})


def katla(s):
    return tr_kucuk(s).translate(KATLAMA)


def fts_sorgu(metin):
    return " ".join('"' + k.replace('"', "") + '"*' for k in katla(metin).split())


def main():
    db = sqlite3.connect(sys.argv[1])
    rapor = ["## Arama testi", ""]
    hata = 0
    semalar = [r[0] for r in db.execute(
        "SELECT sql FROM sqlite_master WHERE name IN ('yer','yer_fts') ORDER BY name")]
    if semalar != BEKLENEN_SEMA:
        hata += 1
        rapor.append(f"- ŞEMA FARKLI: {semalar}")
    else:
        rapor.append("- Şema ARAYUZ.md ile aynı")
    toplam = db.execute("SELECT count(*) FROM yer").fetchone()[0]
    rapor.append(f"- Kayıt: {toplam}")
    for tur, n in db.execute("SELECT tur, count(*) FROM yer GROUP BY tur ORDER BY 2 DESC"):
        rapor.append(f"  - {tur}: {n}")
    bos = db.execute("SELECT count(*) FROM yer WHERE il IS NULL").fetchone()[0]
    rapor.append(f"- İli boş kayıt: {bos} (%{100*bos/max(toplam,1):.1f})")
    rapor.append("")
    for sorgu, turler, ilce in SORGULAR:
        q = fts_sorgu(sorgu)
        sonuc = db.execute(
            "SELECT yer.ad, yer.tur, yer.il, yer.ilce, yer.mahalle, yer.onem FROM yer_fts "
            "JOIN yer ON yer.id = yer_fts.rowid WHERE yer_fts MATCH ? "
            "ORDER BY yer.onem DESC, length(yer.ad) LIMIT 10", (q,)).fetchall()
        tamam = any((not turler or r[1] in turler) and (not ilce or r[3] == ilce) for r in sonuc)
        if not tamam:
            hata += 1
        rapor.append(f"### `{sorgu}` → MATCH `{q}` {'✔' if tamam else 'BAŞARISIZ'}")
        rapor.append("")
        rapor.append("| ad | tür | il | ilçe | mahalle | önem |")
        rapor.append("|---|---|---|---|---|---|")
        for r in sonuc:
            rapor.append("| " + " | ".join("" if x is None else str(x) for x in r) + " |")
        rapor.append("")
    rapor.append(f"Arama testi hata: {hata}")
    metin = "\n".join(rapor)
    print(metin)
    with open(sys.argv[2], "w", encoding="utf-8") as f:
        f.write(metin + "\n")
    sys.exit(1 if hata else 0)


if __name__ == "__main__":
    main()
