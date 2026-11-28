package com.avsessisozx.motorota

import android.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.avsessisozx.motorota.harita.HaritaKancasi
import com.avsessisozx.motorota.harita.HaritaStili
import com.stadiamaps.ferrostar.maplibreui.runtime.NavigationCameraMode
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.spatialk.geojson.Position

/** (a) Uygulama açılıyor, harita yerel PMTiles dosyasından çiziliyor ve boş değil. */
@RunWith(AndroidJUnit4::class)
class HaritaTesti {
    private val veri = VeriKurali()
    private val kural = createAndroidComposeRule<MainActivity>()

    @get:Rule val zincir = izinliZincir(veri, kural)

    @Test
    fun a_haritaAciliyorVeBosDegil() {
        assumeTrue("veri-test paketi yok (/data/local/tmp/mr-veri)", veri.veriVar)
        assertTrue("Harita durumu oluşmadı", TestYardimci.bekle(30_000) { HaritaKancasi.sorguGuvenli() })
        kural.runOnUiThread {
            val d = HaritaKancasi.durum!!
            d.cameraMode = NavigationCameraMode.FREE
            d.cameraState.position = CameraPosition(target = Position(28.9850, 41.0370), zoom = 14.0)
        }
        val ekran = kural.activity.resources.displayMetrics.let { m -> (m.widthPixels / m.density) to (m.heightPixels / m.density) }
        Thread.sleep(4000) // kamera değişiminden sonra çizim
        var ozellikSayisi = 0
        var yolSayisi = 0
        val bulundu =
            TestYardimci.bekle(45_000, 1000) {
                var tamam = false
                kural.runOnUiThread {
                    val p = HaritaKancasi.durum?.cameraState?.projection
                    val f = p?.queryRenderedFeatures(DpRect(0.dp, 0.dp, ekran.first.dp, ekran.second.dp)) ?: emptyList()
                    ozellikSayisi = f.size
                    yolSayisi = f.count { it.properties?.containsKey("class") == true }
                    tamam = yolSayisi > 20
                }
                tamam
            }
        Thread.sleep(2000)
        val bmp = TestYardimci.ekranGoruntusu("a-harita") { kural.mainClock.advanceTimeBy(500); kural.waitForIdle() }
        Gunluk.i("Test", "Harita: stil=${HaritaStili.kaynak}, özellik=$ozellikSayisi, yol=$yolSayisi")
        assertTrue("Haritada yerel PMTiles'tan yol çizilmedi (özellik=$ozellikSayisi)", bulundu)
        assertTrue("Ekran görüntüsü alınamadı", bmp != null)
        // Haritanın orta bölgesinde farklı renk sayısı: boş/tek renk ekran değil.
        val renkler = HashSet<Int>()
        val b = bmp!!
        for (y in b.height / 4 until b.height * 3 / 4 step 8) for (x in 0 until b.width step 8) {
            val c = b.getPixel(x, y)
            renkler += Color.rgb(Color.red(c) / 8, Color.green(c) / 8, Color.blue(c) / 8)
        }
        assertTrue("Harita görüntüsü boş görünüyor (${renkler.size} renk)", renkler.size >= 6)
    }
}
