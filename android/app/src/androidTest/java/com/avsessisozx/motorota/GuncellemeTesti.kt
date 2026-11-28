package com.avsessisozx.motorota

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import com.avsessisozx.motorota.guncelleme.Guncelleyici
import com.avsessisozx.motorota.veri.VeriYoneticisi
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** (3) Uygulama güncellemesi ve (4) yeni harita kartı, sahte release listesiyle. */
@RunWith(AndroidJUnit4::class)
class GuncellemeTesti {
    private val veri = VeriKurali()
    private val kural = EtkinlikKurali()

    @get:Rule val zincir = izinliZincir(veri, kural)

    private val asilGuncelleme = Guncelleyici.kaynak
    private val asilVeri = VeriYoneticisi.surumKaynagi

    @After
    fun geriAl() {
        Guncelleyici.kaynak = asilGuncelleme
        VeriYoneticisi.surumKaynagi = asilVeri
        TestYardimci.app.viewModel.guncellemeErtele()
    }

    private fun gercekApk(): JSONObject {
        val r = JSONArray(asilGuncelleme()).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .first { it.getString("tag_name").startsWith("v") }
        val a = r.getJSONArray("assets").let { v -> (0 until v.length()).map { v.getJSONObject(it) } }.first { it.getString("name") == "MotoRota.apk" }
        return a
    }

    @Test
    fun k_guncellemeDiyaloguVeIndirme() {
        val apk = gercekApk()
        val sahte =
            JSONArray().put(
                JSONObject().put("tag_name", "v9.9.9").put("draft", false).put("prerelease", false)
                    .put("body", "Deneme sürümü notları").put("assets", JSONArray().put(apk))
            ).put(JSONObject().put("tag_name", "veri-2099-01-01").put("prerelease", true).put("assets", JSONArray()))
        Guncelleyici.kaynak = { sahte.toString() }
        TestYardimci.ctx.getSharedPreferences("guncelleme", Context.MODE_PRIVATE).edit().clear().commit()
        val vm = TestYardimci.app.viewModel
        kural.etkinlikte { vm.denetimleriYap() }
        assertNotNull("Güncelleme diyaloğu çıkmadı", kural.cihaz.wait(Until.findObject(By.textStartsWith("Yeni sürüm: 9.9.9")), 20_000))
        Thread.sleep(800)
        TestYardimci.ekranGoruntusu("k-guncelleme-diyalogu")
        // Günde bir kez: ikinci kontrol internete çıkmaz
        assertEquals(null, Guncelleyici.kontrolEt(TestYardimci.ctx))
        // APK indirilir (gerçek v* dosyası), boyut/sha kontrol edilir, yükleyici niyeti çözülür
        val bekle = CountDownLatch(1)
        var dosya: File? = null
        kural.etkinlikte { vm.guncellemeyiIndir(yukleyiciyiAc = false) { f -> dosya = f; bekle.countDown() } }
        assertTrue("APK inmedi", bekle.await(240, TimeUnit.SECONDS))
        assertNotNull("APK indirme hatası", dosya)
        assertEquals(apk.getLong("size"), dosya!!.length())
        val niyet = Guncelleyici.yukleyiciNiyeti(TestYardimci.ctx, dosya!!)
        assertNotNull("Paket yükleyici bulunamadı", niyet.resolveActivity(TestYardimci.ctx.packageManager))
        dosya!!.delete()
    }

    @Test
    fun l_eskiSurumGuncelSayilir() {
        Guncelleyici.kaynak = {
            JSONArray().put(JSONObject().put("tag_name", "v0.1.0").put("assets", JSONArray().put(gercekApk()))).toString()
        }
        assertEquals(null, Guncelleyici.kontrolEt(TestYardimci.ctx, zorla = true))
        assertTrue(Guncelleyici.karsilastir("v0.10.0", "0.9.1") > 0)
    }

    @Test
    fun m_yeniHaritaKarti() {
        assumeTrue("veri-test paketi yok", veri.veriVar)
        val ctx = TestYardimci.ctx
        val paketDosya = VeriYoneticisi.dosya(ctx, "paket.json")
        val eski = paketDosya.readText()
        try {
            // Yüklü paket "veri-2026-01-01" gibi davranır; listede daha yenisi var.
            paketDosya.writeText(JSONObject(eski).put("surum", "veri-2026-01-01").toString())
            val varlik = { ad: String -> JSONObject().put("name", ad).put("browser_download_url", "https://example.invalid/$ad").put("size", 1000L) }
            val varliklar = JSONArray()
            (VeriYoneticisi.GEREKLI + VeriYoneticisi.GEREKLI.map { "istanbul-$it" } + "paket.json").forEach { varliklar.put(varlik(it)) }
            VeriYoneticisi.surumKaynagi = {
                JSONArray().put(JSONObject().put("tag_name", "veri-2099-02-01").put("prerelease", true).put("assets", varliklar)).toString()
            }
            Guncelleyici.kaynak = { "[]" }
            ctx.getSharedPreferences("guncelleme", Context.MODE_PRIVATE).edit().clear().commit()
            kural.etkinlikte { TestYardimci.app.viewModel.denetimleriYap() }
            assertNotNull("Yeni harita kartı çıkmadı", kural.bekleKimlik("yeni-harita", 20_000))
            assertNotNull(kural.bekleMetin("Yeni harita var"))
            Thread.sleep(800)
            TestYardimci.ekranGoruntusu("m-yeni-harita-karti")
            kural.bekleMetin("Sonra")!!.click()
            assertTrue("Kart kapanmadı", kural.cihaz.wait(Until.gone(By.res("yeni-harita")), 5_000))
        } finally {
            paketDosya.writeText(eski)
        }
    }
}
