package com.avsessisozx.motorota

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.avsessisozx.motorota.harita.HaritaKancasi
import com.avsessisozx.motorota.harita.HaritaStili
import com.avsessisozx.motorota.ui.geceMi
import com.stadiamaps.ferrostar.maplibreui.runtime.NavigationCameraMode
import java.util.Calendar
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.spatialk.geojson.Position

/** (2) Tema: Açık / Koyu / Otomatik; harita stili temaya göre. Açık ve koyu ekran görüntüleri. */
@RunWith(AndroidJUnit4::class)
class TemaTesti {
    private val veri = VeriKurali()
    private val kural = EtkinlikKurali()

    @get:Rule val zincir = izinliZincir(veri, kural)

    @After
    fun geriAl() = TestYardimci.app.ayarlar.temaKaydet(Tema.OTOMATIK)

    private fun parlaklik(b: Bitmap): Double {
        var t = 0.0
        var n = 0
        for (y in b.height / 3 until b.height * 2 / 3 step 10) for (x in 0 until b.width step 10) {
            val c = b.getPixel(x, y)
            t += (0.3 * Color.red(c) + 0.59 * Color.green(c) + 0.11 * Color.blue(c)) / 255.0
            n++
        }
        return t / n
    }

    private fun ekranlar(ek: String): Double {
        kural.etkinlikte { it.ekranDegistir?.invoke(Ekran.HARITA) }
        assertTrue(TestYardimci.bekle(30_000) { HaritaKancasi.sorguGuvenli() })
        kural.etkinlikte {
            HaritaKancasi.durum?.let { d ->
                d.cameraMode = NavigationCameraMode.FREE
                d.cameraState.position = CameraPosition(target = Position(28.99, 41.04), zoom = 13.5)
            }
        }
        Thread.sleep(6000)
        var yol = 0
        kural.etkinlikte {
            val p = HaritaKancasi.durum?.cameraState?.projection
            val m = TestYardimci.ctx.resources.displayMetrics
            yol = p?.queryRenderedFeatures(
                androidx.compose.ui.unit.DpRect(
                    androidx.compose.ui.unit.Dp(0f), androidx.compose.ui.unit.Dp(0f),
                    androidx.compose.ui.unit.Dp(m.widthPixels / m.density), androidx.compose.ui.unit.Dp(m.heightPixels / m.density),
                )
            )?.count { it.properties?.containsKey("class") == true } ?: 0
        }
        assertTrue("$ek temada harita yolları çizilmedi ($yol)", yol > 20)
        val b = TestYardimci.ekranGoruntusu("o-harita-$ek")!!
        kural.etkinlikte { it.ekranDegistir?.invoke(Ekran.AYARLAR) }
        kural.bekleMetin("Görünüm")
        Thread.sleep(800)
        TestYardimci.ekranGoruntusu("o-ayarlar-$ek")
        kural.etkinlikte { it.ekranDegistir?.invoke(Ekran.VERI) }
        kural.bekleKimlik("veri-ekrani")
        Thread.sleep(800)
        TestYardimci.ekranGoruntusu("o-veri-$ek")
        kural.etkinlikte { it.ekranDegistir?.invoke(Ekran.HARITA) }
        return parlaklik(b)
    }

    @Test
    fun o_acikVeKoyuTema() {
        assumeTrue("veri-test paketi yok", veri.veriVar)
        val app = TestYardimci.app
        kural.etkinlikte { app.ayarlar.temaKaydet(Tema.ACIK) }
        val acik = ekranlar("acik")
        assertFalse("Açık temada koyu stil", HaritaStili.kaynak.contains("koyu"))
        kural.etkinlikte { app.ayarlar.temaKaydet(Tema.KOYU) }
        val koyu = ekranlar("koyu")
        Gunluk.i("Test", "Parlaklık açık=$acik koyu=$koyu, stil=${HaritaStili.kaynak}")
        assertTrue("Koyu temada harita stili koyu değil: ${HaritaStili.kaynak}", HaritaStili.kaynak.contains("koyu"))
        assertTrue("Koyu harita açıktan karanlık değil ($acik / $koyu)", koyu < acik - 0.25)
    }

    @Test
    fun p_otomatikTemaGunesSaati() {
        fun saat(s: Int, d: Int = 0) = Calendar.getInstance().apply {
            set(2026, Calendar.JUNE, 21, s, d)
        }
        val ist = 41.0 to 29.0
        assertFalse(geceMi(ist, saat(13)))
        assertTrue(geceMi(ist, saat(23)))
        assertFalse(geceMi(null, saat(12)))
        assertTrue(geceMi(null, saat(6, 30)))
        assertTrue(geceMi(null, saat(19, 30)))
    }
}
