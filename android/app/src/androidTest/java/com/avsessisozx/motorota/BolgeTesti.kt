package com.avsessisozx.motorota

import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.avsessisozx.motorota.core.Konum
import com.avsessisozx.motorota.core.VirajModu
import com.avsessisozx.motorota.harita.HaritaKancasi
import com.avsessisozx.motorota.rota.BolgeTuru
import com.avsessisozx.motorota.ui.HaritaModu
import com.stadiamaps.ferrostar.maplibreui.runtime.NavigationCameraMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.spatialk.geojson.Position

/** (4,5) Bölge çizme, yol silme, bölge listesi ve rota ayarları. */
@RunWith(AndroidJUnit4::class)
class BolgeTesti {
    private val veri = VeriKurali()
    private val kural = EtkinlikKurali()

    @get:Rule val zincir = izinliZincir(veri, kural)

    @Test
    fun i_bolgeCizYolSilListe() {
        assumeTrue("veri-test paketi yok", veri.veriVar)
        val app = TestYardimci.app
        val vm = app.viewModel
        val once = app.bolgeler.bolgeler.value.size
        // Bölge çiz: Kadıköy'de üçgen
        kural.etkinlikte { vm.modSec(HaritaModu.BOLGE_CIZ) }
        listOf(Konum(40.990, 29.020), Konum(40.995, 29.035), Konum(40.985, 29.035)).forEach { k ->
            kural.etkinlikte { vm.haritaDokunuldu(k, DpOffset.Zero, null) }
        }
        kural.etkinlikte { vm.cizimBitir("Test bölgesi") }
        assertEquals(once + 1, app.bolgeler.bolgeler.value.size)
        assertTrue(app.bolgeler.bolgeler.value.any { it.ad == "Test bölgesi" && it.tur == BolgeTuru.CIZIM && it.halka.size == 3 })

        // Yol sil: Taksim'de ekranın ortasındaki yola dokun
        assertTrue(TestYardimci.bekle(30_000) { HaritaKancasi.sorguGuvenli() })
        kural.etkinlikte {
            val d = HaritaKancasi.durum!!
            d.cameraMode = NavigationCameraMode.FREE
            d.cameraState.position = CameraPosition(target = Position(28.9850, 41.0370), zoom = 16.0)
        }
        Thread.sleep(5000)
        val m = TestYardimci.ctx.resources.displayMetrics
        val genislik = m.widthPixels / m.density
        val yukseklik = m.heightPixels / m.density
        kural.etkinlikte { vm.modSec(HaritaModu.YOL_SIL) }
        var bulundu = false
        val adlar = mutableListOf<String>()
        // Ortada yol yoksa ya da adsızsa çevresindeki noktaları dene (yol adı traceAttributes ile)
        loop@ for (dx in listOf(0, 30, -30, 60, -60, 90)) for (dy in listOf(0, 40, -40, 80, -80)) {
            kural.etkinlikte {
                vm.haritaDokunuldu(Konum(0.0, 0.0), DpOffset((genislik / 2 + dx).dp, (yukseklik / 2 + dy).dp),
                    HaritaKancasi.durum?.cameraState?.projection)
            }
            Thread.sleep(300)
            if (vm.durum.value.silinecekYol == null) continue
            assertTrue("Yol adı bulunamadı (zaman aşımı)", TestYardimci.bekle(15_000) { !vm.durum.value.yolAdiAraniyor })
            val ad = vm.durum.value.silinecekYol!!.ad
            adlar += ad
            if (ad != "Adsız yol") { bulundu = true; break@loop }
            kural.etkinlikte { vm.yolSilCevabi(false) }
        }
        Gunluk.i("Test", "Dokunulan yol adları: $adlar")
        assertTrue("Adı olan yol bulunamadı: $adlar", bulundu)
        Thread.sleep(800)
        TestYardimci.ekranGoruntusu("i-yol-sil-sorusu")
        val yolAdi = vm.durum.value.silinecekYol!!.ad
        kural.etkinlikte { vm.yolSilCevabi(true) }
        val yollar = app.bolgeler.bolgeler.value.filter { it.tur == BolgeTuru.YOL }
        Gunluk.i("Test", "Silinen yol: $yolAdi, ${yollar.size} tampon, köşe ${yollar.map { it.halka.size }}")
        assertEquals("Tek dokunuş tek yol parçası eklemeli", 1, yollar.size)
        assertTrue("Yol tamponu boş", yollar[0].halka.size >= 3)
        kural.etkinlikte { vm.modSec(HaritaModu.NORMAL) }

        // Silinen yol ve çizilen bölgeyle rota hâlâ planlanıyor (Valhalla sınırları)
        val s = app.planlayici.planla(TestYardimci.TAKSIM, Konum(41.0256, 28.9744), izin = false)
        Gunluk.i("Test", "Bölgelerle rota: ${s.rota.distance} m")
        assertTrue(s.rota.distance > 100)

        // Bölge listesi ekranı
        kural.etkinlikte { it.ekranDegistir?.invoke(Ekran.BOLGELER) }
        assertTrue(kural.bekleKimlik("bolge-listesi") != null)
        assertTrue(kural.bekleMetin("Test bölgesi") != null)
        TestYardimci.ekranGoruntusu("i-bolge-listesi")

        // Temizlik: kullanıcı bölgelerini sil
        app.bolgeler.bolgeler.value.filter { it.tur != BolgeTuru.VARSAYILAN }.forEach { app.bolgeler.sil(it.id) }
        assertEquals(once, app.bolgeler.bolgeler.value.size)
    }

    @Test
    fun j_ayarlarKaliciVeEkranAciliyor() {
        val app = TestYardimci.app
        val eski = app.ayarlar.rota.value
        app.ayarlar.rotaKaydet(eski.copy(otoyoldanKacin = true, viraj = VirajModu.COK))
        val yeni = Ayarlar(TestYardimci.ctx).rota.value
        assertTrue("Ayar kalıcı değil", yeni.otoyoldanKacin && yeni.viraj == VirajModu.COK)
        kural.etkinlikte { it.ekranDegistir?.invoke(Ekran.AYARLAR) }
        assertTrue(kural.bekleMetin("Otoyoldan kaçın") != null)
        TestYardimci.ekranGoruntusu("j-ayarlar")
        if (veri.veriVar) {
            val s = app.planlayici.planla(TestYardimci.TAKSIM, TestYardimci.LEVENT, izin = false)
            Gunluk.i("Test", "Otoyolsuz+virajlı rota: ${s.rota.distance} m, viraj ${s.plan.virajPuani}")
        }
        app.ayarlar.rotaKaydet(eski)
    }
}
