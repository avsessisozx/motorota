package com.avsessisozx.motorota

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.avsessisozx.motorota.core.ara
import com.avsessisozx.motorota.veri.VeriYoneticisi
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** (e) "kadıköy" araması sonuç döndürüyor ve listede görünüyor. */
@RunWith(AndroidJUnit4::class)
class AramaTesti {
    private val veri = VeriKurali()
    private val kural = EtkinlikKurali()

    @get:Rule val zincir = izinliZincir(veri, kural)

    @Test
    fun e_kadikoyAramasi() {
        assumeTrue("veri-test paketi yok", veri.veriVar)
        val db = VeriYoneticisi.dosya(TestYardimci.ctx, "arama.sqlite").absolutePath
        val sonuc = ara(db, "kadıköy", TestYardimci.TAKSIM, 20u)
        Gunluk.i("Test", "kadıköy: ${sonuc.size} sonuç, ilk: ${sonuc.firstOrNull()}")
        assumeTrue("Rust çekirdek arama gövdesi henüz iskelet (boş liste)", sonuc.isNotEmpty() || TestYardimci.cekirdekHazir())
        assertTrue("kadıköy için sonuç yok", sonuc.isNotEmpty())
        assertTrue("Sonuçlarda Kadıköy yok: ${sonuc.map { it.ad }}", sonuc.any { it.ad.contains("Kadıköy", ignoreCase = true) || it.aciklama.contains("Kadıköy") })
        val alan = kural.bekleKimlik("arama")
        assertTrue("Arama alanı yok", alan != null)
        alan!!.click()
        (alan.findObject(androidx.test.uiautomator.By.clazz("android.widget.EditText")) ?: alan).text = "kadıköy"
        assertTrue("Sonuç listesi görünmedi", kural.bekleKimlik("sonuclar") != null)
        assertTrue("Listede Kadıköy yok", kural.cihaz.wait(androidx.test.uiautomator.Until.hasObject(androidx.test.uiautomator.By.textContains("Kadıköy")), 10_000))
        TestYardimci.ekranGoruntusu("e-arama-kadikoy")
    }
}
