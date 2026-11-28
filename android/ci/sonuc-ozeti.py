"""am instrument -r çıktısını özetler; başarısız test varsa 1 ile çıkar."""
import os
import sys

DURUM = {"0": "GEÇTİ", "-1": "HATA", "-2": "BAŞARISIZ", "-3": "YOK SAYILDI", "-4": "ATLANDI (ön koşul)"}
satirlar = open(sys.argv[1], encoding="utf-8", errors="replace").read().splitlines()
sonuclar, test, sinif, yigin, mesaj_topla = [], None, None, [], False
for s in satirlar:
    if s.startswith("INSTRUMENTATION_STATUS: test="):
        test = s.split("=", 1)[1]
    elif s.startswith("INSTRUMENTATION_STATUS: class="):
        sinif = s.split("=", 1)[1].rsplit(".", 1)[-1]
    elif s.startswith("INSTRUMENTATION_STATUS: stack="):
        yigin = [s.split("=", 1)[1]]
        mesaj_topla = True
    elif s.startswith("INSTRUMENTATION_STATUS_CODE:"):
        kod = s.split(":", 1)[1].strip()
        if kod != "1":
            sonuclar.append((f"{sinif}.{test}", DURUM.get(kod, kod), (yigin[0] if yigin else "")[:300]))
        yigin, mesaj_topla = [], False
    elif mesaj_topla and s.startswith("INSTRUMENTATION_STATUS:"):
        mesaj_topla = False
    elif mesaj_topla:
        yigin.append(s)
acik = None
for s in satirlar:
    if s.startswith("INSTRUMENTATION_STATUS: test="):
        acik = s.split("=", 1)[1]
    if s.startswith("INSTRUMENTATION_RESULT: shortMsg="):
        sonuclar.append((f"{sinif}.{acik}", "ÇÖKTÜ", s.split("=", 1)[1]))
ozet = ["| Test | Sonuç | Ayrıntı |", "|---|---|---|"]
ozet += [f"| {a} | {d} | {m.replace('|', '/')} |" for a, d, m in sonuclar]
metin = "\n".join(ozet)
print(metin)
if os.environ.get("GITHUB_STEP_SUMMARY"):
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as f:
        f.write("## Emülatör testleri\n\n" + metin + "\n")
kotu = [r for r in sonuclar if r[1] in ("HATA", "BAŞARISIZ", "ÇÖKTÜ")]
tamam = any("OK (" in s or "FAILURES!!!" in s for s in satirlar)
if kotu or not tamam or not sonuclar:
    print("Başarısız test var veya test çalışması tamamlanmadı.")
    sys.exit(1)
