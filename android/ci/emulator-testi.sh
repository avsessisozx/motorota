#!/usr/bin/env bash
# Emülatörde enstrümantasyon testleri. android-emulator-runner içinden çağrılır.
# Kullanım: emulator-testi.sh <apk klasörü> <veri klasörü (boş olabilir)> <çıktı klasörü>
set -u
APK="$1"; VERI="$2"; CIKTI="$3"
PKG=com.avsessisozx.motorota
mkdir -p "$CIKTI"
adb wait-for-device
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb install -r -g "$APK/app-release.apk" || exit 1
adb install -r -g "$APK/app-release-androidTest.apk" || exit 1
if [ -f "$VERI/paket.json" ]; then
  adb shell mkdir -p /data/local/tmp/mr-veri
  for f in "$VERI"/*; do adb push "$f" /data/local/tmp/mr-veri/ || exit 1; done
  adb shell ls -l /data/local/tmp/mr-veri
else
  echo "UYARI: veri-test paketi yok; veri gerektiren testler atlanacak."
fi
adb emu geo fix 28.9850 41.0370 || true
adb shell cmd notification allow_dnd $PKG || true
adb shell cmd notification allow_listener $PKG/$PKG.yolculuk.BildirimDinleyici || true
adb shell settings get secure tts_default_synth || true
adb shell cmd package query-services -a android.intent.action.TTS_SERVICE 2>/dev/null | head -20 || true
adb logcat -c
# Her sınıf ayrı çalışır: biri çökerse diğerleri yine koşar.
: > "$CIKTI/test-sonuc.txt"
TUMU="VeriTesti HataRaporuTesti HaritaTesti AramaTesti RotaTesti BolgeTesti NavigasyonTesti TemaTesti GuncellemeTesti YolAdiTesti PaketTesti"
for SINIF in ${SINIFLAR:-$TUMU}; do
  echo "=== $SINIF ===" | tee -a "$CIKTI/test-sonuc.txt"
  adb shell am instrument -w -r -e class $PKG.$SINIF $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee -a "$CIKTI/test-sonuc.txt"
done
adb logcat -d > "$CIKTI/logcat.txt"
adb pull /sdcard/Android/data/$PKG/files/ekran "$CIKTI/ekran" || true
exit 0
