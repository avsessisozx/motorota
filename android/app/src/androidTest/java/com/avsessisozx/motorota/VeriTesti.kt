package com.avsessisozx.motorota

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.avsessisozx.motorota.veri.VeriYoneticisi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** (1) Veri indirme: release bulunuyor, sha256 kontrolü veri işçisinin özetleriyle aynı. */
@RunWith(AndroidJUnit4::class)
class VeriTesti {
    private val veri = VeriKurali()

    @get:Rule val kural = veri

    @Test
    fun g_veriSurumuBulunuyor() {
        val s = VeriYoneticisi.enYeniSurum(com.avsessisozx.motorota.veri.PaketTuru.TURKIYE)
        Gunluk.i("Test", "Veri sürümü: ${s.etiket}, varlıklar=${s.varliklar.keys}")
        assertTrue(s.etiket.startsWith("veri-"))
        assertTrue((VeriYoneticisi.GEREKLI + "paket.json").all { it in s.varliklar })
    }

    @Test
    fun h_sha256PaketleAyni() {
        assumeTrue("veri-test paketi yok", veri.veriVar)
        val ctx = TestYardimci.ctx
        val p = VeriYoneticisi.paket(ctx)!!
        for (ad in VeriYoneticisi.GEREKLI) {
            assertEquals("$ad sha256", p.dosyalar.getValue(ad).sha256, VeriYoneticisi.sha256(VeriYoneticisi.dosya(ctx, ad)))
        }
    }
}
