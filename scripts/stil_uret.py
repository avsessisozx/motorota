#!/usr/bin/env python3
"""MotoRota harita stilini OSM Bright'tan üretir.

Kullanım: stil_uret.py OSM_BRIGHT_style.json CIKTI_stil.json [--koyu]
  --koyu: gece teması (koyu zemin, turuncu vurgulu yollar, açık renkli etiketler)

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
import colorsys
import copy
import json
import re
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


# Koyu tema: sınıf -> (dolgu, kenar)
RENK_KOYU = {
    "motorway": ("#ff7a1a", "#8a3a00"),
    "trunk": ("#ff9636", "#7a3d08"),
    "primary": ("#f2b04a", "#6b4a12"),
    "secondary": ("#c9a46a", "#4d3d24"),
    "minor": ("#4b515c", "#2a2e35"),
}


def renk_coz(c):
    """CSS rengi -> (r, g, b, a) 0-1 aralığında; çözülemezse None."""
    c = c.strip()
    m = re.fullmatch(r"#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})", c)
    if m:
        h = m.group(1)
        if len(h) == 3:
            h = "".join(x * 2 for x in h)
        return int(h[0:2], 16) / 255, int(h[2:4], 16) / 255, int(h[4:6], 16) / 255, 1.0
    m = re.fullmatch(r"(rgba?|hsla?)\(([^)]*)\)", c)
    if not m:
        return None
    parca = [x.strip() for x in m.group(2).split(",")]
    a = float(parca[3]) if len(parca) > 3 else 1.0
    if m.group(1).startswith("rgb"):
        r, g, b = (float(x) / 255 for x in parca[:3])
    else:
        h = float(parca[0]) / 360
        sat = float(parca[1].rstrip("%")) / 100
        lum = float(parca[2].rstrip("%")) / 100
        r, g, b = colorsys.hls_to_rgb(h, lum, sat)
    return r, g, b, a


def hsla(h, l, s, a):
    return f"hsla({round(h * 360)}, {round(s * 100)}%, {round(l * 100)}%, {round(a, 2)})"


def koyulastir(c, tur):
    """Rengi gece temasına çevirir. tur: 'zemin' (dolgu/çizgi) veya 'yazi'."""
    rgba = renk_coz(c) if isinstance(c, str) else None
    if rgba is None:
        return c
    r, g, b, a = rgba
    h, l, s = colorsys.rgb_to_hls(r, g, b)
    if tur == "yazi":
        return hsla(h, 0.78 + 0.12 * (1 - l), min(s, 0.35), a)
    if tur == "hale":
        return hsla(h, 0.08, min(s, 0.2), a)
    return hsla(h, 0.07 + 0.2 * (1 - l), s * 0.55, a)


def renkleri_donustur(deger, tur):
    if isinstance(deger, str):
        return koyulastir(deger, tur)
    if isinstance(deger, dict) and "stops" in deger:
        deger = copy.deepcopy(deger)
        deger["stops"] = [[z, koyulastir(v, tur)] for z, v in deger["stops"]]
        return deger
    return deger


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
    koyu = "--koyu" in sys.argv[3:]
    renkler = RENK_KOYU if koyu else RENK
    with open(kaynak, encoding="utf-8") as f:
        s = json.load(f)

    s["name"] = "MotoRota Gece" if koyu else "MotoRota Gündüz"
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
        if koyu:
            for k in list(paint):
                if k in ("background-color", "fill-color", "line-color", "fill-outline-color",
                         "icon-color", "fill-extrusion-color"):
                    paint[k] = renkleri_donustur(paint[k], "zemin")
                elif k == "text-color":
                    paint[k] = renkleri_donustur(paint[k], "yazi")
                elif k in ("text-halo-color", "icon-halo-color"):
                    paint[k] = renkleri_donustur(paint[k], "hale")
            if l["type"] == "symbol" and "text-field" in lay:
                paint.setdefault("text-halo-color", "hsla(220, 15%, 8%, 0.9)")
                paint["text-halo-color"] = "hsla(220, 15%, 8%, 0.9)"
                paint["text-halo-width"] = max(1.5, paint.get("text-halo-width", 0) if isinstance(
                    paint.get("text-halo-width"), (int, float)) else 1.5)
            if lid == "water-pattern":
                paint["fill-opacity"] = 0.15
            if lid.startswith("building"):
                paint["fill-color"] = "#2b2f36"
                paint.pop("fill-outline-color", None)
            if lid == "background":
                paint["background-color"] = "#16191e"
            if lid in ("water", "water-intermittent"):
                paint["fill-color"] = "#0d2236"
        if l["type"] == "line" and l.get("source-layer") == "transportation" \
                and (lid.startswith("highway-") or lid.startswith("bridge-")) \
                and "path" not in lid and "construction" not in lid and "railway" not in lid:
            sinif = yol_sinifi(lid)
            if sinif:
                dolgu, kenar = renkler[sinif]
                paint["line-color"] = kenar if lid.endswith("casing") else dolgu
                if "line-width" in paint:
                    paint["line-width"] = kalinlastir(paint["line-width"], 1.25)
        if lid.startswith("highway-name"):
            paint["text-color"] = "#f3e3cc" if koyu else "#3b2f25"
            paint["text-halo-color"] = "#14161a" if koyu else "#ffffff"
            paint["text-halo-width"] = 1.5
        if koyu and lid.startswith("highway-shield"):
            # yol numarası tabelaları (açık renkli simge): yazı koyu kalsın, hale yok
            paint["text-color"] = "#1a1a1a"
            paint.pop("text-halo-color", None)
            paint.pop("text-halo-width", None)
        if koyu and lid.startswith("place-"):
            paint["text-color"] = "#ffd9a8" if lid.startswith("place-city") else "#e6e6e6"
        katmanlar.append(l)
        if lid == "highway-minor":
            katmanlar.append({
                "id": "toprak-yol", "type": "line", "source": "openmaptiles",
                "source-layer": "transportation", "minzoom": 11,
                "filter": ["all", ["==", "$type", "LineString"], ["==", "surface", "unpaved"],
                           ["!in", "class", "motorway", "trunk", "path"]],
                "layout": {"line-cap": "butt", "line-join": "round"},
                "paint": {"line-color": "#b88a55" if koyu else "#9a6b3c", "line-dasharray": [2, 1.5],
                          "line-width": {"base": 1.2, "stops": [[11, 1], [14, 2], [18, 6]]}},
            })
    s["layers"] = katmanlar

    with open(cikti, "w", encoding="utf-8") as f:
        json.dump(s, f, ensure_ascii=False, indent=1)
    print(f"{len(katmanlar)} katman yazıldı: {cikti}")


if __name__ == "__main__":
    main()
