package com.avsessisozx.motorota

import android.app.NotificationManager
import android.speech.tts.TextToSpeech
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.avsessisozx.motorota.core.RotaPlani
import com.avsessisozx.motorota.rota.PlanSonucu
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import uniffi.ferrostar.GeographicCoordinate
import uniffi.ferrostar.TripState
import uniffi.ferrostar.Waypoint
import uniffi.ferrostar.WaypointKind
import uniffi.ferrostar.createRouteFromOsrmRoute

@RunWith(AndroidJUnit4::class)
class NavigasyonTesti {
    private val veri = VeriKurali()
    private val kural = EtkinlikKurali()

    @get:Rule val zincir = izinliZincir(veri, kural)

    /**
     * Çekirdek hazırsa rotaPlanla, değilse Valhalla'ya doğrudan (çekirdeksiz) istek. İkincisi
     * Valhalla + Ferrostar OSRM dönüşümünün cihazda çalıştığını çekirdekten bağımsız doğrular.
     */
    private fun rota(): PlanSonucu {
        val app = TestYardimci.app
        if (TestYardimci.cekirdekHazir()) {
            return app.planlayici.planla(TestYardimci.TAKSIM, TestYardimci.LEVENT, izin = false)
        }
        val istek =
            """{"locations":[{"lat":41.0370,"lon":28.9850},{"lat":41.0820,"lon":29.0100}],
               "costing":"motorcycle","format":"osrm","banner_instructions":true,"voice_instructions":true,
               "language":"tr-TR","units":"kilometers"}"""
        val cevap = app.motor().rotaHam(istek)
        val osrm = JSONObject(cevap).getJSONArray("routes").getJSONObject(0).toString()
        val wp =
            listOf(TestYardimci.TAKSIM, TestYardimci.LEVENT).mapIndexed { i, k ->
                Waypoint(GeographicCoordinate(k.lat, k.lon), WaypointKind.BREAK, null)
            }
        val r = createRouteFromOsrmRoute(osrm.toByteArray(), wp, 6u)
        Gunluk.i("Test", "Çekirdeksiz Valhalla rotası: ${r.distance} m, ${r.steps.size} adım")
        return PlanSonucu(RotaPlani(osrm, listOf(TestYardimci.TAKSIM, TestYardimci.LEVENT), 0u, null, 0.0), r, false)
    }

    /** (d) SimulatedLocationProvider ile 60 sn navigasyon çökmeden sürüyor ve TTS tr-TR başlıyor. */
    @Test
    fun d_simulasyonla60snNavigasyon() {
        assumeTrue("veri-test paketi yok", veri.veriVar)
        val app = TestYardimci.app
        val vm = app.viewModel
        val nm = TestYardimci.ctx.getSystemService(NotificationManager::class.java)
        val oncekiFiltre = nm.currentInterruptionFilter
        val s = rota()
        assertTrue("Rotada adım yok", s.rota.steps.isNotEmpty())
        assertTrue("Rotada sesli talimat yok", s.rota.steps.any { it.spokenInstructions.isNotEmpty() })
        assertTrue("Sesli talimatlar Türkçe değil: ${s.rota.steps.first().spokenInstructions.firstOrNull()?.text}",
            s.rota.steps.flatMap { it.spokenInstructions }.any { t -> listOf("dön", "devam", "sağ", "sol", "varış", "metre", "kilometre").any { t.text.lowercase().contains(it) } })
        kural.etkinlikte { vm.yolculuguBaslat(simulasyon = true, plan = s, hedefAdi = "Levent") }
        assertTrue("Navigasyon başlamadı", TestYardimci.bekle(15_000) { vm.navigationUiState.value.isNavigating() })
        Thread.sleep(5000)
        TestYardimci.ekranGoruntusu("d-navigasyon-5sn")
        assertTrue("Navigasyon ekranı açılmadı (arama çubuğu hâlâ görünüyor)",
            kural.cihaz.wait(androidx.test.uiautomator.Until.gone(androidx.test.uiautomator.By.res("arama")), 10_000))
        assertTrue("Navigasyon ekranında km gösterilmiyor",
            kural.cihaz.wait(androidx.test.uiautomator.Until.hasObject(androidx.test.uiautomator.By.textEndsWith(" km")), 10_000))
        assertTrue("Navigasyon ekranında mil/feet var",
            kural.cihaz.findObject(androidx.test.uiautomator.By.textEndsWith(" mi")) == null &&
                kural.cihaz.findObject(androidx.test.uiautomator.By.textEndsWith(" ft")) == null)
        TestYardimci.bekle(8_000) { nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY }
        assertEquals("Rahatsız Etmeyin açılmadı", NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)
        val ilk = vm.navigationUiState.value.progress?.distanceRemaining
        val bitis = System.currentTimeMillis() + 55_000
        while (System.currentTimeMillis() < bitis) {
            Thread.sleep(5000)
            var kapali = true
            kural.etkinlikte { a -> kapali = a.isDestroyed }
            assertTrue("Etkinlik kapandı", !kapali)
            val ts = app.ferrostar.state.value.tripState
            assertTrue("Navigasyon durdu: $ts", ts is TripState.Navigating || ts is TripState.Complete)
        }
        TestYardimci.ekranGoruntusu("d-navigasyon-60sn")
        val son = vm.navigationUiState.value.progress?.distanceRemaining
        Gunluk.i("Test", "Kalan mesafe: $ilk → $son, talimat=${app.ses.talimatSayisi}, son='${app.ses.sonTalimat}', tts=${app.ses.durum.value}")
        assertTrue("Simülasyon ilerlemedi ($ilk → $son)", ilk != null && son != null && son < ilk - 100)
        assertTrue("Sesli talimat tetiklenmedi", app.ses.talimatSayisi > 0)
        assertNotNull("TTS başlamadı: ${app.ses.durum.value}", app.ses.dilSonucu)
        kural.etkinlikte { vm.stopNavigation() }
        assertTrue(TestYardimci.bekle(10_000) { !vm.navigationUiState.value.isNavigating() })
        // Sistem Rahatsız Etmeyin değişikliğini eşzamansız uygular
        TestYardimci.bekle(8_000) { nm.currentInterruptionFilter == oncekiFiltre }
        assertEquals("Rahatsız Etmeyin eski haline dönmedi", oncekiFiltre, nm.currentInterruptionFilter)
    }

    /** (d2) TTS motoru Türkçe (tr-TR) dilini kabul ediyor. */
    @Test
    fun d2_ttsTurkce() {
        val ses = TestYardimci.app.ses
        assertTrue("TTS başlamadı", TestYardimci.bekle(20_000) { ses.dilSonucu != null })
        Gunluk.i("Test", "TTS dil sonucu=${ses.dilSonucu}, durum=${ses.durum.value}")
        assertTrue("tr-TR desteklenmiyor: ${ses.durum.value}", (ses.dilSonucu ?: -9) >= TextToSpeech.LANG_AVAILABLE)
    }
}
