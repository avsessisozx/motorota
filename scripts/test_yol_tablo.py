#!/usr/bin/env python3
"""silinebilir_yol tablosu doğrulaması (İstanbul kutusu).

Kullanım: test_yol_tablo.py ISTANBUL.osm.pbf ARAMA.sqlite RAPOR.md
Valhalla localhost:8002'de rota.tar ile, max_exclude_locations >= 200000 olarak çalışıyor olmalı.

1. Arama: "tem", "e5", "d100", "kuzey marmara", "O-7" doğru numarayı bulmalı (katlama + önek).
2. Nokta sayıları prototiple (scripts/test_yol_adi.py, run 46170790028) aynı mertebede olmalı.
3. Prototipteki rotalar, noktalar TABLODAN alınarak yeniden denenir; trace_attributes ile
   hedef OSM yollarında geçen metre (gerçek sızıntı) 0 olmalı.
"""
import json
import os
import sqlite3
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from test_yol_adi import Topla, gercek_sizinti_m, govde, iste  # noqa: E402

KATLAMA = str.maketrans({"ı": "i", "ş": "s", "ç": "c", "ğ": "g", "ö": "o", "ü": "u",
                         "â": "a", "î": "i", "û": "u"})


def katla(s):
    return s.replace("İ", "i").replace("I", "ı").lower().translate(KATLAMA)


def fts(q):
    return " ".join('"' + k.replace('"', "") + '"*' for k in katla(q).split())


SORGULAR = [("tem", {"o3", "o4"}), ("e5", {"d100"}), ("d100", {"d100"}),
            ("kuzey marmara", {"o7"}), ("O-7", {"o7"}), ("D-100", {"d100"})]
# prototipteki İstanbul kutusu nokta sayıları
BEKLENEN = {"O-7": ({"o7"}, 4000), "D-100": ({"d100"}, 1900), "O-3+O-4": ({"o3", "o4"}, 2550)}
ROTALAR = {
    "Kuzey Marmara (O-7)": ({"o7"}, [("Hadımköy", "Göktürk"), ("Kurtköy", "Kadıköy")]),
    "E5 (D-100)": ({"d100"}, [("Avcılar", "Bakırköy"), ("Şirinevler kuzey", "Şirinevler güney"),
                              ("Bağcılar", "Yenibosna")]),
    "TEM (O-3 + O-4)": ({"o3", "o4"}, [("Mahmutbey", "Kağıthane"), ("Kurtköy", "Kozyatağı")]),
}


def noktalar(db, anahtarlar):
    out = []
    q = "SELECT noktalar FROM silinebilir_yol WHERE anahtar IN (%s)" % ",".join("?" * len(anahtarlar))
    for (js,) in db.execute(q, sorted(anahtarlar)):
        for la, lo, s in json.loads(js):
            out.append({"lat": la, "lon": lo, "search_filter": {"min_road_class": s, "max_road_class": s}})
    return out


def metre(s):
    try:
        return float(s.split()[0])
    except Exception:
        return None


def main():
    pbf, db_yolu, rapor = sys.argv[1:4]
    db = sqlite3.connect(db_yolu)
    hata = 0
    r = ["## silinebilir_yol testi", ""]
    n = db.execute("SELECT count(*) FROM silinebilir_yol").fetchone()[0]
    r.append(f"- Satır: {n}")
    sema = db.execute("SELECT sql FROM sqlite_master WHERE name='silinebilir_yol_fts'").fetchone()[0]
    r.append(f"- FTS: `{' '.join(sema.split())}`")
    r += ["", "### Arama", "", "| Sorgu | MATCH | İlk sonuçlar (anahtar · ad · il · nokta) | Sonuç |", "|---|---|---|---|"]
    for q, bek in SORGULAR:
        rows = db.execute(
            "SELECT s.anahtar, s.ad, s.il, json_array_length(s.noktalar), s.uzunluk_km FROM silinebilir_yol_fts f "
            "JOIN silinebilir_yol s ON s.id = f.rowid WHERE silinebilir_yol_fts MATCH ?", (fts(q),)).fetchall()
        # Sıralama Rust'un işi; burada beklenen numaranın sonuçlarda olması denetlenir
        bulunan = {x[0] for x in rows}
        ok = bek <= bulunan
        hata += not ok
        rows.sort(key=lambda x: (x[0] not in bek, x[0], -x[4]))
        ilk = "<br>".join(f"{a} · {b} · {c} · {d}" for a, b, c, d, _ in rows[:4])
        r.append(f"| `{q}` | `{fts(q)}` | {ilk} (toplam {len(rows)}) | {'✔' if ok else 'BAŞARISIZ'} |")

    r += ["", "### Nokta sayıları (bu veritabanındaki tüm iller)", "", "| Yol | Satır (il) | Nokta | Prototip | Sonuç |", "|---|---|---|---|---|"]
    for ad, (anahtarlar, bek) in BEKLENEN.items():
        q = "SELECT il, json_array_length(noktalar) FROM silinebilir_yol WHERE anahtar IN (%s)" % ",".join("?" * len(anahtarlar))
        rows = db.execute(q, sorted(anahtarlar)).fetchall()
        top = sum(x[1] for x in rows)
        ok = 0.7 * bek <= top <= 1.3 * bek
        hata += not ok
        r.append(f"| {ad} | {', '.join(str(a or '?') + ':' + str(b) for a, b in rows)} | {top} | ~{bek} | {'✔' if ok else 'BAŞARISIZ'} |")

    # Gösterilen uzunluk (çift yönlü yollar bir kez): gerçek uzunluklara yakın olmalı.
    # D-100 İstanbul il sınırları içinde ~110-120 km, O-7 İstanbul (Avrupa + Asya + bağlantılar) ~180-200 km.
    r += ["", "### Uzunluk (km, İstanbul satırı)", "", "| Yol | km | Beklenen aralık | Sonuç |", "|---|---|---|---|"]
    for anahtar, alt, ust in (("d100", 90, 150), ("o7", 140, 250)):
        row = db.execute("SELECT uzunluk_km FROM silinebilir_yol WHERE anahtar=? AND il='İstanbul'",
                         (anahtar,)).fetchone()
        km = row[0] if row else None
        ok = km is not None and alt <= km <= ust
        hata += not ok
        r.append(f"| {anahtar} | {km} | {alt}-{ust} | {'✔' if ok else 'BAŞARISIZ'} |")

    t = Topla()
    t.apply_file(pbf, locations=True)
    r += ["", "### Rotalar (noktalar tablodan, Valhalla İstanbul rota.tar)", "",
          "| Yol | Rota | Yasak nokta | Normal km (gerçek) | Silinmiş km (gerçek sızıntı) | Süre sn | Sonuç |",
          "|---|---|---|---|---|---|---|"]
    hepsi = []
    for ad, (anahtarlar, rotalar) in ROTALAR.items():
        yasak = noktalar(db, anahtarlar)
        hepsi += yasak
        for a, b in rotalar:
            s0, h0, _ = iste(govde(a, b))
            s1, h1, sure = iste(govde(a, b, yasak))
            if h0 or h1:
                hata += 1
                r.append(f"| {ad} | {a}→{b} | {len(yasak)} | {h0 or ''} | HATA {h1 or ''} | {sure:.1f} | BAŞARISIZ |")
                continue
            g0 = gercek_sizinti_m(s0["trip"], t.yollar[ad])
            g1 = gercek_sizinti_m(s1["trip"], t.yollar[ad])
            ok = metre(g1) == 0
            hata += not ok
            r.append(f"| {ad} | {a}→{b} | {len(yasak)} | {s0['trip']['summary']['length']:.1f} ({g0}) | "
                     f"{s1['trip']['summary']['length']:.1f} ({g1}) | {sure:.1f} | {'✔' if ok else 'BAŞARISIZ'} |")
    hedef = [y for v in t.yollar.values() for y in v]
    s0, _, _ = iste(govde("Avcılar", "Kadıköy"))
    s1, h, sure = iste(govde("Avcılar", "Kadıköy", hepsi))
    if h:
        hata += 1
        r.append(f"| Üçü birden | Avcılar→Kadıköy | {len(hepsi)} | | HATA {h} | {sure:.1f} | BAŞARISIZ |")
    else:
        g1 = gercek_sizinti_m(s1["trip"], hedef)
        ok = metre(g1) == 0
        hata += not ok
        r.append(f"| Üçü birden | Avcılar→Kadıköy | {len(hepsi)} | {s0['trip']['summary']['length']:.1f} | "
                 f"{s1['trip']['summary']['length']:.1f} ({g1}) | {sure:.1f} | {'✔' if ok else 'BAŞARISIZ'} |")
    r += ["", f"silinebilir_yol testi hata: {hata}", ""]
    metin = "\n".join(r)
    print(metin)
    with open(rapor, "w", encoding="utf-8") as f:
        f.write(metin)
    sys.exit(1 if hata else 0)


if __name__ == "__main__":
    main()
