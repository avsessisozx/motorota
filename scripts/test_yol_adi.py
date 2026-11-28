#!/usr/bin/env python3
"""Yol adına/numarasına göre silme denemesi (yöntem 1: exclude_locations + yol sınıfı filtresi).

Kullanım: test_yol_adi.py ISTANBUL.osm.pbf RAPOR_KLASORU
Valhalla sunucusu localhost:8002'de (istanbul-rota.tar) çalışıyor olmalı.
"""
import json
import math
import os
import sys
import time
import urllib.error
import urllib.request

import osmium

sys.path.insert(0, os.path.dirname(__file__))
from test_rotalar import polyline6  # noqa: E402

ANA = {"motorway", "trunk", "primary", "secondary"}
SINIF = {"motorway": "motorway", "trunk": "trunk", "primary": "primary", "secondary": "secondary"}

def _norm(x):
    return x.replace("-", "").replace(" ", "").upper()


def _refler(t):
    return {_norm(r) for k in ("ref", "int_ref") for r in t.get(k, "").split(";") if r.strip()}


HEDEFLER = {
    "Kuzey Marmara (O-7)": lambda t: "O7" in _refler(t) or "kuzey marmara" in t.get("name", "").lower(),
    "E5 (D-100)": lambda t: "D100" in _refler(t),
    "TEM (O-3 + O-4)": lambda t: bool({"O3", "O4"} & _refler(t)),
}

N = {
    "Hadımköy": (41.1000, 28.6200), "Göktürk": (41.1800, 28.8800),
    "Avcılar": (40.9800, 28.7200), "Bakırköy": (40.9800, 28.8700),
    "Şirinevler kuzey": (41.0050, 28.8450), "Şirinevler güney": (40.9850, 28.8450),
    "Mahmutbey": (41.0550, 28.8200), "Kağıthane": (41.0800, 28.9700),
    "Kurtköy": (40.9100, 29.3000), "Kadıköy": (40.9903, 29.0290),
    "Bağcılar": (41.0390, 28.8560), "Kozyatağı": (40.9750, 29.1000), "Yenibosna": (40.9970, 28.8270),
}


class Topla(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.dugum_sayisi = {}
        self.yollar = {k: [] for k in HEDEFLER}
        self.refler = {}

    def way(self, w):
        hw = w.tags.get("highway", "")
        if not hw or hw in ("footway", "path", "cycleway", "steps", "pedestrian"):
            return
        for n in w.nodes:
            self.dugum_sayisi[n.ref] = self.dugum_sayisi.get(n.ref, 0) + 1
        if hw not in ANA:
            return
        t = {k: w.tags.get(k, "") for k in ("ref", "name", "int_ref")}
        if t["ref"] or t["int_ref"]:
            anahtar = f"{t['ref']} | {t['int_ref']}"
            self.refler[anahtar] = self.refler.get(anahtar, 0) + 1
        for ad, f in HEDEFLER.items():
            if f(t):
                try:
                    pts = [(n.ref, n.location.lat, n.location.lon) for n in w.nodes]
                except Exception:
                    continue
                self.yollar[ad].append({"sinif": SINIF[hw], "noktalar": pts, "id": w.id})


def m(a, b):
    return math.hypot((b[1] - a[1]) * 84000, (b[0] - a[0]) * 111000)


def yasak_noktalar(yollar, dugum_sayisi, adim=100, kavsak_m=60):
    out = []
    for y in yollar:
        pts = y["noktalar"]
        kavsaklar = [(la, lo) for ref, la, lo in pts if dugum_sayisi.get(ref, 0) > 1]
        kalan = adim / 2
        for (_, a1, o1), (_, a2, o2) in zip(pts, pts[1:]):
            L = m((a1, o1), (a2, o2))
            d = kalan
            while d < L:
                t = d / L
                p = (a1 + (a2 - a1) * t, o1 + (o2 - o1) * t)
                if all(m(p, k) > kavsak_m for k in kavsaklar):
                    out.append({"lat": p[0], "lon": p[1],
                                "search_filter": {"min_road_class": y["sinif"],
                                                  "max_road_class": y["sinif"]}})
                d += adim
            kalan = d - L
    return out


def iste(govde):
    req = urllib.request.Request("http://localhost:8002/route", data=json.dumps(govde).encode(),
                                 headers={"Content-Type": "application/json"})
    t0 = time.time()
    try:
        with urllib.request.urlopen(req, timeout=300) as r:
            return json.load(r), None, time.time() - t0
    except urllib.error.HTTPError as e:
        return None, e.read().decode(errors="replace")[:200], time.time() - t0
    except Exception as e:  # noqa
        return None, str(e)[:200], time.time() - t0


def govde(a, b, yasak=None):
    g = {"locations": [{"lat": N[a][0], "lon": N[a][1]}, {"lat": N[b][0], "lon": N[b][1]}],
         "costing": "motorcycle", "units": "kilometers"}
    if yasak:
        g["exclude_locations"] = yasak
    return g


def ortusme_m(trip, yollar):
    """Rotanın hedef yol üzerinde (12 m içinde) geçtiği metre."""
    hedef = [(la, lo) for y in yollar for _, la, lo in y["noktalar"]]
    if not hedef:
        return 0
    # hızlı ızgara
    izgara = {}
    for la, lo in hedef:
        izgara.setdefault((round(la, 3), round(lo, 3)), []).append((la, lo))
    sekil = []
    for leg in trip["legs"]:
        sekil += polyline6(leg["shape"])
    toplam = 0.0
    for p, q in zip(sekil, sekil[1:]):
        L = m(p, q)
        n = max(1, int(L / 10))
        for k in range(n):
            t = (k + 0.5) / n
            x = (p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t)
            yakin = False
            for dla in (-0.001, 0, 0.001):
                for dlo in (-0.001, 0, 0.001):
                    for h in izgara.get((round(x[0] + dla, 3), round(x[1] + dlo, 3)), []):
                        if m(x, h) < 25:
                            yakin = True
                            break
                    if yakin:
                        break
                if yakin:
                    break
            if yakin:
                toplam += L / n
    return toplam


def gercek_sizinti_m(trip, yollar):
    """trace_attributes ile rotanın geçtiği OSM yollarından hedef yola ait olanların metresi."""
    hedef_id = {y["id"] for y in yollar}
    sekil = []
    for leg in trip["legs"]:
        sekil += polyline6(leg["shape"])
    g = {"shape": [{"lat": a, "lon": b} for a, b in sekil], "costing": "motorcycle",
         "shape_match": "edge_walk",
         "filters": {"attributes": ["edge.way_id", "edge.length", "edge.names"], "action": "include"}}
    req = urllib.request.Request("http://localhost:8002/trace_attributes", data=json.dumps(g).encode(),
                                 headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            c = json.load(r)
    except Exception as e:  # noqa
        return f"? ({str(e)[:60]})"
    km = sum(e.get("length", 0) for e in c.get("edges", []) if e.get("way_id") in hedef_id)
    return f"{km * 1000:.0f} m"


def main():
    pbf, rapor = sys.argv[1:3]
    t = Topla()
    t.apply_file(pbf, locations=True)

    s = ["## Yol adına göre silme testi (yöntem 1)", "",
         "### İstanbul'daki ana yol numaraları (en sık 15)", ""]
    for k, v in sorted(t.refler.items(), key=lambda x: -x[1])[:15]:
        s.append(f"- `{k}`: {v} parça")

    s += ["", "| Yol | Parça | Yasak nokta | Rota | Normal km / yol üstünde | Silinmiş km / yol üstünde | Süre (sn) |",
          "|---|---|---|---|---|---|---|"]
    rotalar = {
        "Kuzey Marmara (O-7)": [("Hadımköy", "Göktürk"), ("Kurtköy", "Kadıköy")],
        "E5 (D-100)": [("Avcılar", "Bakırköy"), ("Şirinevler kuzey", "Şirinevler güney"),
                       ("Bağcılar", "Yenibosna")],
        "TEM (O-3 + O-4)": [("Mahmutbey", "Kağıthane"), ("Kurtköy", "Kozyatağı")],
    }
    sorun = 0
    for ad, yollar in t.yollar.items():
        yasak = yasak_noktalar(yollar, t.dugum_sayisi)
        for a, b in rotalar[ad]:
            serbest, h0, _ = iste(govde(a, b))
            silinmis, h1, sure = iste(govde(a, b, yasak))
            if h0 or h1:
                s.append(f"| {ad} | {len(yollar)} | {len(yasak)} | {a}→{b} | {h0 or ''} | HATA {h1 or ''} | {sure:.1f} |")
                sorun += 1
                continue
            o0 = ortusme_m(serbest["trip"], yollar)
            o1 = ortusme_m(silinmis["trip"], yollar)
            km0 = serbest["trip"]["summary"]["length"]
            km1 = silinmis["trip"]["summary"]["length"]
            if o1 > 300:
                sorun += 1
            g0 = gercek_sizinti_m(serbest["trip"], yollar)
            g1 = gercek_sizinti_m(silinmis["trip"], yollar)
            s.append(f"| {ad} | {len(yollar)} | {len(yasak)} | {a}→{b} | {km0:.1f} / {o0:.0f} m (gerçek {g0}) | "
                     f"{km1:.1f} / {o1:.0f} m (gerçek {g1}) | {sure:.1f} |")

    # Üçü birden
    hepsi = [y for v in t.yollar.values() for y in v]
    yasak = yasak_noktalar(hepsi, t.dugum_sayisi)
    serbest, _, _ = iste(govde("Avcılar", "Kadıköy"))
    sil, h, sure = iste(govde("Avcılar", "Kadıköy", yasak))
    s += ["", f"### Üçü birden ({len(yasak)} yasak nokta): Avcılar → Kadıköy", ""]
    if h:
        s.append(f"- HATA: {h} ({sure:.1f} sn)")
        sorun += 1
    else:
        s.append(f"- Normal {serbest['trip']['summary']['length']:.1f} km, silinmiş "
                 f"{sil['trip']['summary']['length']:.1f} km, süre {sure:.1f} sn, "
                 f"silinen yollar üstünde {ortusme_m(sil['trip'], hepsi):.0f} m (gerçek {gercek_sizinti_m(sil['trip'], hepsi)})")

    s += ["", "Not: 'yol üstünde' = rotanın hedef yolun 25 m yakınında geçtiği metre; kesişen/üst geçitler "
          "birkaç on metre sayılır. 300 m üstü = sızıntı.", "", f"Sorun: {sorun}", ""]
    metin = "\n".join(s)
    with open(os.path.join(rapor, "rapor-yol-adi.md"), "w", encoding="utf-8") as f:
        f.write(metin)
    print(metin)


if __name__ == "__main__":
    main()
