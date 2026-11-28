#!/usr/bin/env python3
"""MotoRota harita stilini OSM Bright'tan üretir.

Kullanım: stil_uret.py OSM_BRIGHT_style.json CIKTI_stil.json

Kaynak: https://github.com/openmaptiles/osm-bright-gl-style
(kod BSD-3-Clause, tasarım CC-BY 4.0, © MapTiler / OpenMapTiles katkıcıları, © Mapbox).

Yapılan değişiklikler:
- Kaynak, yazı tipi ve simge adresleri yer tutucu: {HARITA}, {GLYPH}, {SPRITE}
  (Android bunları dosya yollarıyla değiştirir).
- Yazı tipleri: Klokantech Noto Sans (veri/stil/glyphs altında, OFL).
- İsimler: name:tr varsa o, yoksa name.
- Yollar motorcu için daha belirgin renkli ve biraz daha kalın.
- Toprak (asfaltsız) yollar kesik kahverengi çizgiyle ayrıca işaretlenir.
"""
import copy
import json
import sys

AD = ["coalesce", ["get", "name:tr"], ["get", "name"]]

# sınıf -> (dolgu, kenar)
RENK = {
    "motorway": ("#f26b3a", "#b8431c"),
    "trunk": ("#f79a3e", "#c06a18"),
    "primary": ("#ffc93c", "#c09220"),
    "secondary": ("#fff176", "#b9a640"),
    "minor": ("#ffffff", "#a9a39b"),
}


def yol_sinifi(lid):
    if "motorway" in lid:
        return "motorway"
    if "trunk-primary" in lid:
        return "primary"
    if "trunk" in lid:
        return "trunk"
    if "primary" in lid:
        return "primary"
    if "secondary-tertiary" in lid or lid.endswith("-link") or lid.endswith("-link-casing"):
        return "secondary"
    if "minor" in lid:
        return "minor"
    return None


def kalinlastir(deger, kat):
    if isinstance(deger, dict) and "stops" in deger:
        deger = copy.deepcopy(deger)
        deger["stops"] = [[z, round(w * kat, 2)] for z, w in deger["stops"]]
        return deger
    if isinstance(deger, (int, float)):
        return round(deger * kat, 2)
    return deger


def main():
    kaynak, cikti = sys.argv[1:3]
    with open(kaynak, encoding="utf-8") as f:
        s = json.load(f)

    s["name"] = "MotoRota Gündüz"
    s["metadata"] = {"motorota:kaynak": "OSM Bright (openmaptiles/osm-bright-gl-style), BSD-3-Clause + CC-BY 4.0"}
    s["sources"] = {"openmaptiles": {
        "type": "vector", "url": "pmtiles://{HARITA}",
        "attribution": "© OpenMapTiles © OpenStreetMap katkıcıları"}}
    s["glyphs"] = "{GLYPH}/{fontstack}/{range}.pbf"
    s["sprite"] = "{SPRITE}"
    s.pop("id", None)

    katmanlar = []
    for l in s["layers"]:
        lay = l.get("layout", {})
        paint = l.get("paint", {})
        if "text-font" in lay:
            lay["text-font"] = ["Klokantech " + x for x in lay["text-font"]]
        tf = lay.get("text-field")
        if isinstance(tf, str) and "{name" in tf:
            lay["text-field"] = AD
        lid = l["id"]
        if l["type"] == "line" and l.get("source-layer") == "transportation" \
                and (lid.startswith("highway-") or lid.startswith("bridge-")) \
                and "path" not in lid and "construction" not in lid and "railway" not in lid:
            sinif = yol_sinifi(lid)
            if sinif:
                dolgu, kenar = RENK[sinif]
                paint["line-color"] = kenar if lid.endswith("casing") else dolgu
                if "line-width" in paint:
                    paint["line-width"] = kalinlastir(paint["line-width"], 1.25)
        if lid.startswith("highway-name"):
            paint["text-color"] = "#3b2f25"
            paint["text-halo-color"] = "#ffffff"
            paint["text-halo-width"] = 1.5
        katmanlar.append(l)
        if lid == "highway-minor":
            katmanlar.append({
                "id": "toprak-yol", "type": "line", "source": "openmaptiles",
                "source-layer": "transportation", "minzoom": 11,
                "filter": ["all", ["==", "$type", "LineString"], ["==", "surface", "unpaved"],
                           ["!in", "class", "motorway", "trunk", "path"]],
                "layout": {"line-cap": "butt", "line-join": "round"},
                "paint": {"line-color": "#9a6b3c", "line-dasharray": [2, 1.5],
                          "line-width": {"base": 1.2, "stops": [[11, 1], [14, 2], [18, 6]]}},
            })
    s["layers"] = katmanlar

    with open(cikti, "w", encoding="utf-8") as f:
        json.dump(s, f, ensure_ascii=False, indent=1)
    print(f"{len(katmanlar)} katman yazıldı: {cikti}")


if __name__ == "__main__":
    main()
