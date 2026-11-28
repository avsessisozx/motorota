# Harita stilleri (gündüz ve gece)

`stil.json` (gündüz) ve `stil-koyu.json` (gece), MapLibre için OpenMapTiles şemasına uygun harita stilleridir.
Gece stili: koyu zemin, turuncu vurgulu ana yollar, açık renkli ve koyu haleli etiketler. `harita.pmtiles` ile birlikte çalışır.

## Kaynak ve lisanslar

| Parça | Kaynak | Lisans |
|---|---|---|
| `stil.json` | [OSM Bright](https://github.com/openmaptiles/osm-bright-gl-style) (`master/style.json`) üzerinden `scripts/stil_uret.py` ile üretildi | Kod BSD-3-Clause, tasarım CC-BY 4.0 (© MapTiler / OpenMapTiles katkıcıları, © Mapbox). Tam metin: `LISANS-osm-bright.md` |
| `sprite.json`, `sprite.png`, `sprite@2x.*` | OSM Bright `gh-pages` dalı | Aynı (BSD-3-Clause / CC-BY 4.0) |
| `glyphs/Klokantech Noto Sans *` | [openmaptiles/fonts](https://github.com/openmaptiles/fonts) `gh-pages` dalı (Noto Sans) | SIL Open Font License |

Haritanın köşesinde şu yazı görünmeli: `© OpenMapTiles © OpenStreetMap katkıcıları`
(stildeki kaynak `attribution` alanında hazır).

## Yer tutucular (Android değiştirir)

- `"url": "pmtiles://{HARITA}"` → `harita.pmtiles` dosyasının yolu
- `"glyphs": "{GLYPH}/{fontstack}/{range}.pbf"` → `{GLYPH}` yerine `glyphs` klasörünün yolu
- `"sprite": "{SPRITE}"` → uzantısız `sprite` dosya yolu (MapLibre `.json`/`.png`/`@2x` ekler)

## OSM Bright'a göre değişiklikler

- İsimler: `name:tr` varsa o, yoksa `name`.
- Yollar daha renkli ve %25 daha kalın: otoyol turuncu-kırmızı, devlet yolu turuncu, ana yol sarı,
  ikincil yol açık sarı, sokaklar beyaz/gri kenarlı.
- Asfaltsız yollar (`surface=unpaved`) kahverengi kesik çizgi (`toprak-yol` katmanı).

Yazı tiplerinin 0-65535 arasındaki tüm aralıkları (256 dosya × 3 yazı tipi, ~11 MB) var;
eksik aralık yüzünden harita çizimi hata vermez (CI'da eksik aralık İstanbul z15 görüntüsünü bozmuştu).

Yeniden üretmek için: OSM Bright `style.json` dosyasını indirip
`python3 scripts/stil_uret.py style.json veri/stil/stil.json` ve
`python3 scripts/stil_uret.py style.json veri/stil/stil-koyu.json --koyu`.
