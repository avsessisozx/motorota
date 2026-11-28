package com.avsessisozx.motorota

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.avsessisozx.motorota.core.Konum
import com.avsessisozx.motorota.rota.BolgeTuru
import com.avsessisozx.motorota.ui.YASAK_SORUSU
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RotaTesti {
    private val veri = VeriKurali()
    private val kural = EtkinlikKurali()

    @get:Rule val zincir = izinliZincir(veri, kural)

    private fun hazirlik() {
        assumeTrue("veri-test paketi yok", veri.veriVar)
        assumeTrue("Rust çekirdek gövdeleri henüz iskelet (bolgedeMi null döndü)", TestYardimci.cekirdekHazir())
    }

    /** (b) Taksim → Levent rotası planlanıyor ve geometri hiçbir etkin yasak bölgeye girmiyor. */
    @Test
    fun b_taksimLeventYasakBolgeyeGirmiyor() {
        hazirlik()
        val app = TestYardimci.app
        val s = app.planlayici.planla(TestYardimci.TAKSIM, TestYardimci.LEVENT, izin = false)
        val bolgeler = app.bolgeler.bolgeler.value.filter { it.etkin }
        assertTrue("Varsayılan bölge yok", bolgeler.any { it.tur == BolgeTuru.VARSAYILAN })
        val icerdekiler =
            s.rota.geometry.filter { g -> bolgeler.any { TestYardimci.icinde(Konum(g.lat, g.lng), it.halka) } }
        Gunluk.i("Test", "Taksim→Levent: ${s.rota.distance} m, ${s.rota.geometry.size} nokta, içeride ${icerdekiler.size}")
        assertTrue("Rota çok kısa (${s.rota.distance} m)", s.rota.distance > 3000)
        assertEquals("Rota yasak bölgeye giriyor: ${icerdekiler.take(3)}", 0, icerdekiler.size)
        assertEquals(0u, s.plan.yasakIcindeM)
        // Ekranda önizleme
        kural.etkinlikte { app.viewModel.hedefSec(TestYardimci.LEVENT, "Levent", TestYardimci.TAKSIM) }
        assertTrue(TestYardimci.bekle(60_000) { app.viewModel.durum.value.onizleme != null })
        assertTrue("Önizleme kartı görünmedi", kural.bekleKimlik("basla") != null)
        Thread.sleep(1500)
        TestYardimci.ekranGoruntusu("b-taksim-levent")
    }

    /** (c) Varış Nişantaşı (yasak bölge içi) için diyalog çıkıyor; Evet ile izinli rota oluşuyor. */
    @Test
    fun c_nisantasiDiyalogCikiyor() {
        hazirlik()
        val vm = TestYardimci.app.viewModel
        kural.etkinlikte { vm.hedefSec(TestYardimci.NISANTASI, "Nişantaşı", TestYardimci.TAKSIM) }
        assertTrue("Yasak bölge diyaloğu çıkmadı", kural.bekleMetin(YASAK_SORUSU, 60_000) != null)
        TestYardimci.ekranGoruntusu("c-yasak-diyalog")
        kural.bekleMetin("Evet")!!.click()
        assertTrue("İzinli rota oluşmadı", TestYardimci.bekle(90_000) { vm.durum.value.onizleme?.izinli == true })
        val s = vm.durum.value.onizleme!!
        Gunluk.i("Test", "Nişantaşı izinli: ${s.rota.distance} m, içeride ${s.plan.yasakIcindeM} m, uyarı=${s.plan.uyari}")
        assertTrue("Yolculuk izni sadece bu yolculuk için olmalı", !TestYardimci.app.planlayici.yolculukIzni)
        assertTrue("İzinli rota kartı görünmedi", kural.bekleKimlik("basla") != null)
        Thread.sleep(1500)
        TestYardimci.ekranGoruntusu("c-izinli-rota")
        kural.etkinlikte { vm.onizlemeKapat() }
    }
}
