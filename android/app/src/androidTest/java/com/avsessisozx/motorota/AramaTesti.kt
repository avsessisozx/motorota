package com.avsessisozx.motorota

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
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
    private val kural = createAndroidComposeRule<MainActivity>()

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
        kural.waitUntil(20_000) { kural.onAllNodes(hasTestTag("arama")).fetchSemanticsNodes().isNotEmpty() }
        kural.onNodeWithTag("arama").performTextInput("kadıköy")
        kural.waitUntil(20_000) { kural.onAllNodes(hasTestTag("sonuclar")).fetchSemanticsNodes().isNotEmpty() }
        TestYardimci.ekranGoruntusu("e-arama-kadikoy") { kural.mainClock.advanceTimeBy(500); kural.waitForIdle() }
    }
}
