package com.avsessisozx.motorota

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.avsessisozx.motorota.veri.Indirici
import com.avsessisozx.motorota.veri.IndirmeDurumu
import com.avsessisozx.motorota.veri.IndirmeServisi
import com.avsessisozx.motorota.veri.PaketTuru
import com.avsessisozx.motorota.veri.VeriYoneticisi
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * (1) Paket seçimi: "Sadece İstanbul" seçilip indirilir. Release'te istanbul-* dosyaları varsa
 * gerçek release kullanılır; yoksa yerel sahte sunucu İstanbul adlarıyla veri-test dosyalarına yönlendirir.
 */
@RunWith(AndroidJUnit4::class)
class PaketTesti {
    private val veri = VeriKurali()
    private val kural = EtkinlikKurali()

    @get:Rule val zincir = izinliZincir(veri, kural)

    private val asil = VeriYoneticisi.surumKaynagi
    private var sunucu: SahteSunucu? = null

    @After
    fun geriAl() {
        VeriYoneticisi.surumKaynagi = asil
        sunucu?.close()
    }

    private fun kaynakHazirla(): String {
        val gercek = runCatching { VeriYoneticisi.surumler().firstOrNull { it.destekler(PaketTuru.ISTANBUL) } }.getOrNull()
        if (gercek != null) return "gerçek ${gercek.etiket}"
        val test = VeriYoneticisi.surumler().first { it.etiket == "veri-test" }
        val testPaket = JSONObject(Indirici.metin(test.varliklar.getValue("paket.json").first))
        val dosyalar = JSONObject()
        val yollar = HashMap<String, Pair<String?, String?>>()
        val varliklar = JSONArray()
        VeriYoneticisi.GEREKLI.forEach { ad ->
            dosyalar.put("istanbul-$ad", testPaket.getJSONObject("dosyalar").getJSONObject(ad))
            yollar["/istanbul-$ad"] = null to test.varliklar.getValue(ad).first
        }
        val paket = JSONObject().put("surum", "veri-2099-01-01").put("tarih", "2099-01-01").put("dosyalar", dosyalar).toString()
        yollar["/paket.json"] = paket to null
        val s = SahteSunucu(yollar).also { sunucu = it }
        (VeriYoneticisi.GEREKLI.map { "istanbul-$it" } + "paket.json").forEach { ad ->
            val boyut = if (ad == "paket.json") paket.length.toLong() else dosyalar.getJSONObject(ad).getLong("boyut")
            varliklar.put(JSONObject().put("name", ad).put("browser_download_url", "${s.adres}/$ad").put("size", boyut))
        }
        val liste = JSONArray().put(JSONObject().put("tag_name", "veri-2099-01-01").put("prerelease", true).put("assets", varliklar)).toString()
        VeriYoneticisi.surumKaynagi = { liste }
        return "sahte (veri-test dosyaları İstanbul adıyla)"
    }

    @Test
    fun n_istanbulPaketiSecilipIndiriliyor() {
        val ctx = TestYardimci.ctx
        val nereden = kaynakHazirla()
        Gunluk.i("Test", "İstanbul paketi kaynağı: $nereden")
        // Temiz başlangıç: paket silinir, veri ekranı açılır
        TestYardimci.app.motoruSifirla()
        VeriYoneticisi.sil(ctx)
        kural.etkinlikte { it.ekranDegistir?.invoke(Ekran.VERI) }
        assertNotNull("İstanbul seçeneği yok", kural.bekleKimlik("paket-istanbul"))
        assertNotNull("Türkiye seçeneği yok", kural.bekleKimlik("paket-turkiye"))
        kural.bekleKimlik("paket-istanbul")!!.click()
        Thread.sleep(500)
        TestYardimci.ekranGoruntusu("n-paket-secimi")
        kural.bekleKimlik("indir")!!.click()
        var ilerlemeGoruntusu = false
        val bitti =
            TestYardimci.bekle(420_000, 1000) {
                val d = IndirmeServisi.durum.value
                if (!ilerlemeGoruntusu && d is IndirmeDurumu.Indiriliyor && d.genelIndirilen > d.genelToplam / 5) {
                    ilerlemeGoruntusu = true
                    TestYardimci.ekranGoruntusu("n-indirme-ilerleme")
                }
                if (d is IndirmeDurumu.Hata) throw AssertionError("İndirme hatası: ${d.mesaj}")
                d is IndirmeDurumu.Bitti
            }
        assertTrue("İndirme bitmedi: ${IndirmeServisi.durum.value}", bitti)
        assertEquals(PaketTuru.ISTANBUL, VeriYoneticisi.tur(ctx))
        assertTrue("İstanbul paketi hazır değil", VeriYoneticisi.hazirMi(ctx))
        Thread.sleep(1500)
        TestYardimci.ekranGoruntusu("n-istanbul-yuklu")
        // Yüklü İstanbul paketiyle rota çalışıyor
        TestYardimci.app.motoruSifirla()
        val s = TestYardimci.app.planlayici.planla(TestYardimci.TAKSIM, TestYardimci.LEVENT, izin = false)
        assertTrue(s.rota.distance > 1000)
    }
}
