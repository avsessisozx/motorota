#!/usr/bin/env bash
# Tek bir bölge için veri paketi üretir ve doğrular (GitHub Actions içinde çalışır).
#
# Kullanım: scripts/paket_yap.sh GIRDI.pbf CIKTI_KLASORU SINIR [istanbul]
#   GIRDI.pbf      yolları silinmiş OSM verisi (veri_hazirla.py çıktısı), w/ altında
#   CIKTI_KLASORU  w/ altında bir klasör (ör. w/tr); içine rota.tar, harita.pmtiles, arama.sqlite
#                  ve rapor-*.md yazılır
#   SINIR          min_lon,min_lat,max_lon,max_lat (planetiler sınırı)
#   istanbul       verilirse girdi İstanbul kutusudur: silinebilir_yol testi de çalışır
# Ortam: VIMG (Valhalla docker imajı), planetiler.jar çalışma klasöründe.
set -euo pipefail

GIRDI="$1"; OUT="$2"; SINIR="$3"; IST="${4:-}"
case "$GIRDI" in w/*) ;; *) echo "GIRDI w/ altında olmalı"; exit 2;; esac
case "$OUT" in w/*) ;; *) echo "CIKTI w/ altında olmalı"; exit 2;; esac
AD=$(basename "$OUT")
C="/w/${OUT#w/}"          # konteyner içi çıktı yolu
CG="/w/${GIRDI#w/}"       # konteyner içi girdi yolu
mkdir -p "$OUT"
V="docker run --rm -u $(id -u):$(id -g) -v $PWD/w:/w"

echo "::group::[$AD] arama.sqlite"
osmium tags-filter "$GIRDI" \
  n/name w/name nw/addr:housenumber nwr/amenity=fuel \
  nw/shop=motorcycle,motorcycle_repair,car_repair,tyres nw/craft=motorcycle_repair \
  nwr/boundary=administrative -o "$OUT/arama-girdi.osm.pbf" --overwrite
python3 scripts/arama_uret.py "$OUT/arama-girdi.osm.pbf" "$OUT/arama.sqlite" "$OUT/rapor-arama-uret.md"
rm -f "$OUT/arama-girdi.osm.pbf"
osmium tags-filter "$GIRDI" w/highway r/boundary=administrative -o "$OUT/yol-girdi.osm.pbf" --overwrite
python3 scripts/yol_adi_uret.py "$OUT/yol-girdi.osm.pbf" "$OUT/arama.sqlite" "$OUT/rapor-yol-adi-uret.md"
rm -f "$OUT/yol-girdi.osm.pbf"
set +e
python3 scripts/test_arama.py "$OUT/arama.sqlite" "$OUT/rapor-arama.md" > /dev/null
ARAMA_SONUC=$?
set -e
grep -E "###|hata" "$OUT/rapor-arama.md"
echo "::endgroup::"

echo "::group::[$AD] Valhalla rota dosyaları"
$V --entrypoint valhalla_build_config "$VIMG" \
  --mjolnir-tile-dir "$C/tiles" \
  --mjolnir-tile-extract "$C/rota.tar" \
  --mjolnir-admin "$C/admins.sqlite" \
  --service-limits-motorcycle-max-distance 2000000 \
  --service-limits-max-exclude-polygons-length 200000 \
  --service-limits-max-exclude-locations 200000 \
  --service-limits-max-alternates 3 > "$OUT/valhalla.json"
$V --entrypoint valhalla_build_admins "$VIMG" -c "$C/valhalla.json" "$CG" 2>&1 | grep -v "NOT NULL constraint" | tail -5
time $V --entrypoint valhalla_build_tiles "$VIMG" -c "$C/valhalla.json" "$CG" 2>&1 | tail -5
du -sh "$OUT/tiles"
$V --entrypoint valhalla_build_extract "$VIMG" -c "$C/valhalla.json" -v --overwrite 2>&1 | tail -3
ls -lh "$OUT/rota.tar"
rm -rf "$OUT/tiles"
echo "::endgroup::"

echo "::group::[$AD] rota.tar doğrulama (sadece tile_extract, tile_dir boş)"
mkdir -p "$OUT/bos"
jq ".mjolnir.tile_dir=\"$C/bos\" | .mjolnir.tile_extract=\"$C/rota.tar\" | .mjolnir.admin=\"/w/yok.sqlite\" | .mjolnir.timezone=\"/w/yok_tz.sqlite\"" \
  "$OUT/valhalla.json" > "$OUT/valhalla_tar.json"
docker rm -f "tar-$AD" >/dev/null 2>&1 || true
docker run -d --name "tar-$AD" -p 8002:8002 -v $PWD/w:/w --entrypoint valhalla_service "$VIMG" "$C/valhalla_tar.json" 2 >/dev/null
for i in $(seq 1 60); do curl -sf localhost:8002/status >/dev/null && break; sleep 5; done
docker logs "tar-$AD" 2>&1 | grep -i "tile extract successfully" | head -1 || true
set +e
python3 scripts/test_rota_tar.py http://localhost:8002 "$OUT/rapor-rota-tar.md"
ROTA_SONUC=$?
YOL_SONUC=0
if [ -n "$IST" ]; then
  python3 scripts/test_yol_tablo.py "$GIRDI" "$OUT/arama.sqlite" "$OUT/rapor-yol-tablo.md"
  YOL_SONUC=$?
fi
set -e
docker rm -f "tar-$AD" >/dev/null
rm -rf "$OUT/bos" "$OUT/admins.sqlite"
echo "::endgroup::"

echo "::group::[$AD] harita.pmtiles"
BELLEK=$(( $(free -g | awk '/Mem/{print $2}') * 2 / 3 ))
time java -Xmx${BELLEK}g -jar planetiler.jar \
  --osm-path="$GIRDI" --download --output="$OUT/harita.pmtiles" --force \
  --languages=tr,en --storage=mmap --nodemap-type=sparsearray --bounds="$SINIR" 2>&1 | tail -15
rm -rf data/tmp
ls -lh "$OUT/harita.pmtiles"
echo "::endgroup::"

echo "[$AD] rota testi çıkış: $ROTA_SONUC, arama testi çıkış: $ARAMA_SONUC, yol tablosu testi çıkış: $YOL_SONUC"
[ "$ROTA_SONUC" = 0 ] && [ "$ARAMA_SONUC" = 0 ] && [ "$YOL_SONUC" = 0 ]
