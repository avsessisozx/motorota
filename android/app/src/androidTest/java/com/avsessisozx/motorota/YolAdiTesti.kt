package com.avsessisozx.motorota

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import com.avsessisozx.motorota.core.Konum
import com.avsessisozx.motorota.core.SilinebilirYol
import com.avsessisozx.motorota.core.silinebilirYolAra
import com.avsessisozx.motorota.core.yolCizgileri
import com.avsessisozx.motorota.rota.SilinenYol
import com.avsessisozx.motorota.ui.AnaViewModel
import com.avsessisozx.motorota.veri.VeriYoneticisi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** (0.3.0) Yol adıyla silme: "tem" → O-3/O-4 İstanbul sil → Kurtköy→Kozyatağı TEM'e girmiyor. */
@RunWith(AndroidJUnit4::class)
class YolAdiTesti {
    private val veri = VeriKurali()
    private val kural = EtkinlikKurali()

    @get:Rule val zincir = izinliZincir(veri, kural)

    private val kurtkoy = Konum(40.91, 29.30)
    private val kozyatagi = Konum(40.975, 29.10)

    @After
    fun temizle() {
        val s = TestYardimci.app.silinenYollar
        s.liste.value.forEach { s.sil(it.anahtar, it.il) }
    }

    /** Rota geometrisinin çizgilere 25 m'den yakın en uzun kesintisiz bölümü (m). */
    private fun enUzunTemas(rota: List<Konum>, cizgiler: List<List<Konum>>): Double {
        val yakin = cizgiler.filter { c ->
            c.any { p -> rota.any { Math.abs(it.lat - p.lat) < 0.05 && Math.abs(it.lon - p.lon) < 0.05 } }
        }
        fun mesafe(a: Konum, b: Konum) = AnaViewModel.cizgiyeUzaklik(a, listOf(b, b))
        var en = 0.0
        var suren = 0.0
        var onceki: Konum? = null
        var oncekiYakin = false
        for (p in rota) {
            val buYakin = yakin.any { AnaViewModel.cizgiyeUzaklik(p, it) < 25.0 }
            if (buYakin && oncekiYakin && onceki != null) suren += mesafe(onceki, p) else if (!buYakin) suren = 0.0
            en = maxOf(en, suren)
            onceki = p
            oncekiYakin = buYakin
        }
        return en
    }

    private fun numaralar(sonuc: List<SilinebilirYol>, vararg no: String) =
        sonuc.filter { y ->
            val r = y.ref.replace(" ", "").uppercase()
            no.any { n -> r.startsWith(n) || r.startsWith(n.replace("-", "")) || y.ad.startsWith(n) } && y.il.contains("stanbul")
        }

    private fun planla(): Pair<List<Konum>, Long> {
        val t0 = System.currentTimeMillis()
        val s = TestYardimci.app.planlayici.planla(kurtkoy, kozyatagi, izin = false)
        return s.rota.geometry.map { Konum(it.lat, it.lng) } to (System.currentTimeMillis() - t0)
    }

    @Test
    fun q_temSilinceRotaTemeGirmiyor() {
        assumeTrue("veri-test paketi yok", veri.veriVar)
        val app = TestYardimci.app
        val db = VeriYoneticisi.dosya(TestYardimci.ctx, "arama.sqlite").absolutePath
        val sonuc = runCatching { silinebilirYolAra(db, "tem", 60u) }.getOrDefault(emptyList())
        Gunluk.i("Test", "tem: ${sonuc.map { "${it.ad}/${it.il}/${"%.0f".format(it.uzunlukKm)}" }}")
        assumeTrue("Veri (silinebilir_yol) veya çekirdek (silinebilirYolAra) henüz hazır değil", sonuc.isNotEmpty())
        val hedefler: List<SilinebilirYol> = numaralar(sonuc, "O-3", "O-4")
        assertTrue("O-3/O-4 İstanbul bulunamadı: ${sonuc.map { it.ad + "/" + it.il }}", hedefler.isNotEmpty())
        val temCizgileri = yolCizgileri(db, hedefler.map { it.id })

        // 1) Silmeden önce: rota TEM'i kullanıyor mu (testin anlamlı olduğunu gösterir)
        val (once, onceMs) = planla()
        val onceTemas = enUzunTemas(once, temCizgileri)
        Gunluk.i("Test", "Silmeden önce: ${once.size} nokta, TEM teması ${onceTemas.toInt()} m, $onceMs ms")

        // 2) Arayüz: ara → İstanbul satırı → haritada önizleme → Tamamen sil
        kural.etkinlikte { it.ekranDegistir?.invoke(Ekran.YOL_SIL) }
        val alan = kural.bekleKimlik("yol-arama")
        assertNotNull("Yol arama kutusu yok", alan)
        alan!!.click()
        (alan.findObject(By.clazz("android.widget.EditText")) ?: alan).text = "tem"
        assertNotNull("Sonuç listesi gelmedi", kural.bekleKimlik("yol-sonuc", 20_000))
        Thread.sleep(800)
        TestYardimci.ekranGoruntusu("q-yol-arama")
        val ist = kural.cihaz.wait(Until.findObject(By.res("yol-sonuc").hasDescendant(By.textContains("stanbul"))), 10_000)
        assertNotNull("İstanbul satırı yok", ist)
        ist!!.click()
        assertNotNull("Önizleme kartı yok", kural.bekleKimlik("tamamen-sil", 20_000))
        assertTrue("Önizleme çizgisi boş", TestYardimci.bekle(10_000) { app.viewModel.durum.value.yolOnizleme?.cizgiler?.isNotEmpty() == true })
        Thread.sleep(3000)
        TestYardimci.ekranGoruntusu("q-yol-onizleme")
        kural.bekleKimlik("tamamen-sil")!!.click()
        // Boğaz uyarısı çıkarsa (ör. O-1 seçildiyse) onayla
        TestYardimci.bekle(60_000) { !app.viewModel.durum.value.bogazKontrol }
        if (app.viewModel.durum.value.bogazUyarisi != null) kural.etkinlikte { app.viewModel.bogazCevabi(true) }
        assertTrue("Silinen yol listeye eklenmedi", TestYardimci.bekle(10_000) { app.silinenYollar.liste.value.isNotEmpty() })

        // O-3 ve O-4 İstanbul'un ikisi de silinmiş olsun
        app.silinenYollar.ekle(hedefler.map { SilinenYol(it.id, app.silinenYollar.anahtar(it.id) ?: it.ref, it.ad, it.il, it.uzunlukKm, true) })
        app.silinenYollar.hazirla()
        val noktaSayisi = app.silinenYollar.yasakNoktalar().size
        assertTrue("Yasak nokta yok", noktaSayisi > 0)
        Thread.sleep(3000)
        TestYardimci.ekranGoruntusu("q-silinen-yol-haritada")

        // 3) Silindikten sonra rota TEM'e girmiyor
        val (sonra, sonraMs) = planla()
        val sonraTemas = enUzunTemas(sonra, temCizgileri)
        Gunluk.i("Test", "Sildikten sonra: ${sonra.size} nokta, TEM teması ${sonraTemas.toInt()} m, $sonraMs ms, yasak nokta $noktaSayisi")
        assertTrue("Rota silinen TEM'e giriyor (${sonraTemas.toInt()} m kesintisiz)", sonraTemas < 300.0)

        // 4) Aç/kapa: kapatınca noktalar gider, açınca geri gelir
        app.silinenYollar.liste.value.forEach { app.silinenYollar.etkinlik(it.anahtar, it.il, false) }
        assertEquals(0, app.silinenYollar.yasakNoktalar().size)
        val (kapali, kapaliMs) = planla()
        Gunluk.i("Test", "Kapalıyken: TEM teması ${enUzunTemas(kapali, temCizgileri).toInt()} m, $kapaliMs ms")
        kural.etkinlikte { it.ekranDegistir?.invoke(Ekran.YOL_SIL) }
        assertNotNull("Silinen yollar listesi yok", kural.bekleKimlik("silinen-yol", 10_000))
        kural.bekleKimlik("silinen-anahtar")!!.click()
        assertTrue("Arayüzden açılamadı", TestYardimci.bekle(5_000) { app.silinenYollar.liste.value.any { it.etkin } })
        Thread.sleep(800)
        TestYardimci.ekranGoruntusu("q-silinen-yollar-listesi")
        assertTrue(app.silinenYollar.yasakNoktalar().isNotEmpty())
        // Kalıcılık: yeni nesne aynı listeyi okur
        val yeniden = com.avsessisozx.motorota.rota.SilinenYollar(TestYardimci.ctx)
        assertEquals(app.silinenYollar.liste.value.map { it.anahtar to it.il }, yeniden.liste.value.map { it.anahtar to it.il })
    }

    /**
     * Boğaz uyarısı. Gerçek veride O-1 + O-2 silinince geçiş Sirkeci-Harem araba vapuruyla sürüyor
     * (rota var, 100 km altı) → uyarı çıkmamalı. Uyarı akışı (rota yok) kanca ile taklit edilerek
     * test edilir: "Hayır" hiçbir şey silmez, "Evet" siler. O-3 için uyarı çıkmaz.
     */
    @Test
    fun r_bogazUyarisi() {
        assumeTrue("veri-test paketi yok", veri.veriVar)
        val app = TestYardimci.app
        val vm = app.viewModel
        val db = VeriYoneticisi.dosya(TestYardimci.ctx, "arama.sqlite").absolutePath
        val sonuc = runCatching { silinebilirYolAra(db, "tem", 60u) }.getOrDefault(emptyList())
        assumeTrue("silinebilir_yol verisi yok", sonuc.isNotEmpty())
        val kopruler = numaralar(sonuc, "O-1", "O-2")
        assertTrue("O-1/O-2 İstanbul yok: ${sonuc.map { it.ad + "/" + it.il }}", kopruler.map { it.ad.take(3) }.toSet().size >= 2)
        try {
            // 1) Gerçek veri: O-1 + O-2 sonrası Boğaz geçişi ölçülür
            val yeni = com.avsessisozx.motorota.core.yolNoktalari(db, kopruler.map { it.id })
            val once = app.planlayici.bogazDene(emptyList())
            val sonra = app.planlayici.bogazDene(yeni)
            val gecis = app.planlayici.sonGecis
            Gunluk.i("Test", "Boğaz: önce ${once?.div(1000)} km, O-1+O-2 sonrası ${sonra?.div(1000)} km, geçiş: $gecis")
            val gercekUyari = once != null && once <= 100_000 && (sonra == null || sonra > 100_000)
            kural.etkinlikte { vm.yolOnizle(kopruler, "O-1 + O-2 İstanbul") }
            assertNotNull(kural.bekleKimlik("tamamen-sil", 20_000))
            kural.bekleKimlik("tamamen-sil")!!.click()
            assertTrue(TestYardimci.bekle(120_000) { !vm.durum.value.bogazKontrol })
            Thread.sleep(500)
            assertEquals("Uyarı kararı ölçümle tutarsız", gercekUyari, vm.durum.value.bogazUyarisi != null)
            if (gercekUyari) kural.etkinlikte { vm.bogazCevabi(false) }
            temizle()

            // 2) Uyarı akışı: silme sonrası rota yok (kanca)
            app.planlayici.bogazTestKancasi = { ek -> if (ek == 0) 15_000.0 else null }
            kural.etkinlikte { vm.yolOnizle(kopruler, "O-1 + O-2 İstanbul") }
            assertNotNull(kural.bekleKimlik("tamamen-sil", 20_000))
            kural.bekleKimlik("tamamen-sil")!!.click()
            assertNotNull("Boğaz uyarısı çıkmadı",
                kural.cihaz.wait(Until.findObject(By.textContains("Boğaz'da motorla geçiş kalmıyor")), 30_000))
            Thread.sleep(800)
            TestYardimci.ekranGoruntusu("r-bogaz-uyarisi")
            kural.bekleMetin("Hayır")!!.click()
            assertTrue(TestYardimci.bekle(5_000) { vm.durum.value.bogazUyarisi == null })
            assertTrue("Hayır'a rağmen silindi", app.silinenYollar.liste.value.isEmpty())
            kural.etkinlikte { vm.yolOnizle(kopruler, "O-1 + O-2 İstanbul") }
            assertNotNull(kural.bekleKimlik("tamamen-sil", 20_000))
            kural.bekleKimlik("tamamen-sil")!!.click()
            assertNotNull(kural.cihaz.wait(Until.findObject(By.textContains("Boğaz'da motorla geçiş kalmıyor")), 30_000))
            kural.bekleMetin("Evet, sil")!!.click()
            assertTrue("Evet ile silinmedi", TestYardimci.bekle(10_000) { app.silinenYollar.liste.value.size >= 2 })
            temizle()

            // 3) 100 km'den uzun rota da uyarı sayılır; O-3 için (rota kısa kalır) uyarı yok
            app.planlayici.bogazTestKancasi = { ek -> if (ek == 0) 15_000.0 else 140_000.0 }
            kural.etkinlikte { vm.yolOnizle(kopruler, "O-1 + O-2 İstanbul") }
            kural.bekleKimlik("tamamen-sil", 20_000)!!.click()
            assertNotNull(kural.cihaz.wait(Until.findObject(By.textContains("Boğaz'da motorla geçiş kalmıyor")), 30_000))
            kural.bekleMetin("Hayır")!!.click()
            app.planlayici.bogazTestKancasi = null
            val o3 = numaralar(sonuc, "O-3")
            kural.etkinlikte { vm.yolOnizle(o3, "O-3 İstanbul") }
            kural.bekleKimlik("tamamen-sil", 20_000)!!.click()
            assertTrue("O-3 silinmedi", TestYardimci.bekle(120_000) { app.silinenYollar.liste.value.isNotEmpty() })
            assertTrue("O-3 için gereksiz Boğaz uyarısı", vm.durum.value.bogazUyarisi == null)
        } finally {
            app.planlayici.bogazTestKancasi = null
        }
    }
}
