package com.avsessisozx.motorota.ui

import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.avsessisozx.motorota.Gunluk
import com.avsessisozx.motorota.MotoRota
import com.avsessisozx.motorota.core.Konum
import com.avsessisozx.motorota.core.PlanHatasi
import com.avsessisozx.motorota.core.YerSonucu
import com.avsessisozx.motorota.core.ara
import com.avsessisozx.motorota.core.yolTamponu
import com.avsessisozx.motorota.rota.BolgeTuru
import com.avsessisozx.motorota.rota.PlanSonucu
import com.avsessisozx.motorota.veri.VeriYoneticisi
import com.stadiamaps.ferrostar.core.DefaultNavigationViewModel
import com.stadiamaps.ferrostar.core.NavigationUiState
import com.stadiamaps.ferrostar.core.annotation.valhalla.valhallaExtendedOSRMAnnotationPublisher
import com.stadiamaps.ferrostar.core.location.toUserLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.compose.camera.CameraProjection
import org.maplibre.spatialk.geojson.LineString
import org.maplibre.spatialk.geojson.MultiLineString
import uniffi.ferrostar.TripState
import uniffi.ferrostar.UserLocation

enum class HaritaModu { NORMAL, BOLGE_CIZ, YOL_SIL }

data class Hedef(val konum: Konum, val ad: String, val baslangic: Konum)

data class SilinecekYol(val ad: String, val cizgiler: List<List<Konum>>)

data class EkranDurumu(
    val mod: HaritaModu = HaritaModu.NORMAL,
    val cizim: List<Konum> = emptyList(),
    val hedef: Hedef? = null,
    val onizleme: PlanSonucu? = null,
    val planlaniyor: Boolean = false,
    val yasakSorusu: Hedef? = null,
    val mesaj: String? = null,
    val silinecekYol: SilinecekYol? = null,
    val dndIzniGerekli: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class AnaViewModel(private val app: MotoRota) :
    DefaultNavigationViewModel(app.ferrostar, valhallaExtendedOSRMAnnotationPublisher()) {

    private val _konum = MutableStateFlow<UserLocation?>(null)
    val konum: StateFlow<UserLocation?> = _konum.asStateFlow()

    private val _durum = MutableStateFlow(EkranDurumu())
    val durum: StateFlow<EkranDurumu> = _durum.asStateFlow()

    private val _sonuclar = MutableStateFlow<List<YerSonucu>>(emptyList())
    val sonuclar: StateFlow<List<YerSonucu>> = _sonuclar.asStateFlow()

    private val konumIzni = MutableStateFlow(false)
    private var aramaIsi: Job? = null

    override val navigationUiState: StateFlow<NavigationUiState> =
        combine(super.navigationUiState, _konum) { a, b -> a to b }
            .map { (ui, k) -> if (ui.isNavigating()) ui else ui.copy(location = k) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), NavigationUiState.empty())

    init {
        viewModelScope.launch {
            konumIzni
                .flatMapLatest { izin ->
                    if (izin) app.konumSaglayici.locationUpdates(2000L).map { it.toUserLocation() } else emptyFlow()
                }
                .collect { _konum.value = it }
        }
        viewModelScope.launch {
            app.ferrostar.state.collect { s ->
                val ts = s.tripState
                if (app.yolculuk.aktif.value && (ts is TripState.Complete || ts is TripState.Idle)) {
                    Gunluk.i(ETIKET, "Yolculuk bitti (${ts.javaClass.simpleName})")
                    yolculukSonu()
                }
            }
        }
    }

    fun konumIzniVerildi() {
        konumIzni.value = true
    }

    fun mesajGosterildi() = _durum.update { it.copy(mesaj = null) }

    fun mesaj(m: String) = _durum.update { it.copy(mesaj = m) }

    private fun mevcutKonum(): Konum? = _konum.value?.let { Konum(it.coordinates.lat, it.coordinates.lng) }

    // ---------- Rota ----------

    /** Hedef seçer ve rotayı planlar. [baslangic] verilmezse mevcut konum kullanılır. */
    fun hedefSec(varis: Konum, ad: String, baslangic: Konum? = null) {
        val bas = baslangic ?: mevcutKonum()
        if (bas == null) {
            mesaj("Konum bekleniyor. GPS açık mı?")
            return
        }
        val h = Hedef(varis, ad, bas)
        _durum.update { it.copy(hedef = h, onizleme = null, yasakSorusu = null) }
        planla(h, izin = false)
    }

    /** "Varış yasak bölgede. Yine de girilsin mi?" cevabı. */
    fun yasakCevabi(evet: Boolean) {
        val h = _durum.value.yasakSorusu ?: return
        _durum.update { it.copy(yasakSorusu = null) }
        if (evet) planla(h, izin = true) else _durum.update { it.copy(hedef = null) }
    }

    private fun planla(h: Hedef, izin: Boolean) {
        _durum.update { it.copy(planlaniyor = true) }
        viewModelScope.launch {
            try {
                val s = withContext(Dispatchers.Default) { app.planlayici.planla(h.baslangic, h.konum, izin) }
                _durum.update { it.copy(onizleme = s) }
            } catch (e: PlanHatasi.YasakBolgeGerekli) {
                _durum.update { it.copy(yasakSorusu = h) }
            } catch (e: PlanHatasi) {
                _durum.update { it.copy(hedef = null, mesaj = planHataMetni(e)) }
            } catch (e: Throwable) {
                Gunluk.e(ETIKET, "Rota planlanamadı", e)
                _durum.update { it.copy(hedef = null, mesaj = "Rota planlanamadı: ${e.message ?: e.javaClass.simpleName}") }
            } finally {
                _durum.update { it.copy(planlaniyor = false) }
            }
        }
    }

    fun onizlemeKapat() = _durum.update { it.copy(onizleme = null, hedef = null) }

    fun yolculuguBaslat(simulasyon: Boolean = false, plan: PlanSonucu? = null, hedefAdi: String? = null) {
        val d = _durum.value
        val s = plan ?: d.onizleme ?: return
        app.planlayici.yolculukIzni = s.izinli
        if (simulasyon) app.konumSaglayici.enableSimulationOn(s.rota) else app.konumSaglayici.disableSimulation()
        try {
            app.ferrostar.startNavigation(s.rota)
        } catch (e: Throwable) {
            Gunluk.e(ETIKET, "Navigasyon başlatılamadı", e)
            mesaj("Navigasyon başlatılamadı: ${e.message}")
            return
        }
        // Navigasyon durumu "Navigating" olduktan sonra yolculuk modu açılır (bitiş algılaması için).
        val rahatsizEtmeyin = app.ayarlar.rahatsizEtmeyin.value
        val dndTamam = app.yolculuk.baslat(rahatsizEtmeyin)
        setDestination(hedefAdi ?: d.hedef?.ad)
        Gunluk.i(ETIKET, "Yolculuk başladı (izinli=${s.izinli}, simülasyon=$simulasyon)")
        _durum.update { it.copy(onizleme = null, hedef = null, dndIzniGerekli = rahatsizEtmeyin && !dndTamam) }
    }

    fun dndUyarisiKapandi() = _durum.update { it.copy(dndIzniGerekli = false) }

    override fun stopNavigation() {
        app.konumSaglayici.disableSimulation()
        app.ferrostar.stopNavigation()
        yolculukSonu()
    }

    private fun yolculukSonu() {
        app.planlayici.yolculukIzni = false
        app.yolculuk.bitir()
    }

    override fun toggleMute() {
        val g = app.ferrostar.spokenInstructionObserver ?: return
        g.setMuted(!g.isMuted)
    }

    // ---------- Arama ----------

    fun ara(metin: String) {
        aramaIsi?.cancel()
        if (metin.isBlank()) {
            _sonuclar.value = emptyList()
            return
        }
        aramaIsi =
            viewModelScope.launch {
                delay(250)
                val db = VeriYoneticisi.dosya(app, "arama.sqlite").absolutePath
                val s =
                    withContext(Dispatchers.IO) {
                        try {
                            ara(db, metin.trim(), mevcutKonum(), 20u)
                        } catch (e: Throwable) {
                            Gunluk.e(ETIKET, "Arama hatası", e)
                            emptyList()
                        }
                    }
                _sonuclar.value = s
            }
    }

    fun aramaTemizle() {
        aramaIsi?.cancel()
        _sonuclar.value = emptyList()
    }

    // ---------- Yasak bölge düzenleme ----------

    fun modSec(m: HaritaModu) = _durum.update { it.copy(mod = m, cizim = emptyList(), silinecekYol = null) }

    /** Harita dokunuşu; işlendiyse true. */
    fun haritaDokunuldu(konum: Konum, ekran: DpOffset, projeksiyon: CameraProjection?): Boolean =
        when (_durum.value.mod) {
            HaritaModu.NORMAL -> false
            HaritaModu.BOLGE_CIZ -> {
                _durum.update { it.copy(cizim = it.cizim + konum) }
                true
            }
            HaritaModu.YOL_SIL -> {
                yolBul(ekran, projeksiyon)
                true
            }
        }

    fun cizimGeriAl() = _durum.update { it.copy(cizim = it.cizim.dropLast(1)) }

    fun cizimBitir(ad: String) {
        val c = _durum.value.cizim
        if (c.size < 3) {
            mesaj("Bölge için en az 3 nokta gerekli")
            return
        }
        app.bolgeler.ekle(ad.ifBlank { "Bölge" }, c, BolgeTuru.CIZIM)
        _durum.update { it.copy(mod = HaritaModu.NORMAL, cizim = emptyList(), mesaj = "Yasak bölge eklendi") }
    }

    private fun yolBul(ekran: DpOffset, projeksiyon: CameraProjection?) {
        if (projeksiyon == null || !com.avsessisozx.motorota.harita.HaritaKancasi.sorguGuvenli()) {
            mesaj("Harita hazır değil, birkaç saniye sonra tekrar dokunun")
            return
        }
        val r = 14.dp
        val ozellikler =
            try {
                projeksiyon.queryRenderedFeatures(DpRect(ekran.x - r, ekran.y - r, ekran.x + r, ekran.y + r))
            } catch (e: Throwable) {
                Gunluk.e(ETIKET, "queryRenderedFeatures hatası", e)
                emptyList()
            }
        // OpenMapTiles aynı özellikli yolları karo içinde tek MultiLineString'de birleştirir;
        // bu yüzden sadece dokunulan noktaya en yakın parça alınır.
        val dokunus = projeksiyon.positionFromScreenLocation(ekran)
        fun parcalar(f: org.maplibre.spatialk.geojson.Feature<*, kotlinx.serialization.json.JsonObject?>) =
            when (val g = f.geometry) {
                is LineString -> listOf(g.coordinates)
                is MultiLineString -> g.coordinates
                else -> emptyList()
            }.map { c -> c.map { Konum(it.latitude, it.longitude) } }.filter { it.size >= 2 }
        val hedefK = Konum(dokunus.latitude, dokunus.longitude)
        val yollar =
            ozellikler.filter { f ->
                val p = f.properties
                (f.geometry is LineString || f.geometry is MultiLineString) && p != null && p.containsKey("class") &&
                    !p.containsKey("admin_level")
            }
        val enYakin =
            yollar.flatMap { f -> parcalar(f).map { f to it } }.minByOrNull { (_, c) -> cizgiyeUzaklik(hedefK, c) }
        if (enYakin == null) {
            mesaj("Dokunulan yerde yol bulunamadı. Biraz yakınlaştırıp yolun üstüne dokunun.")
            return
        }
        val cizgiler = listOf(enYakin.second)
        // Ad: transportation_name katmanındaki en yakın adlı çizgi (yoksa yolun kendi adı/ref).
        fun adi(p: kotlinx.serialization.json.JsonObject?) =
            listOf("name:tr", "name", "ref").firstNotNullOfOrNull { k ->
                p?.get(k)?.toString()?.trim('"')?.takeIf { it.isNotBlank() && it != "null" }
            }
        val ad =
            adi(enYakin.first.properties)
                ?: ozellikler
                    .filter { adi(it.properties) != null && (it.geometry is LineString || it.geometry is MultiLineString) }
                    .minByOrNull { f -> parcalar(f).minOfOrNull { cizgiyeUzaklik(hedefK, it) } ?: Double.MAX_VALUE }
                    ?.let { adi(it.properties) }
                ?: "Adsız yol"
        _durum.update { it.copy(silinecekYol = SilinecekYol(ad, cizgiler)) }
    }

    fun yolSilCevabi(evet: Boolean) {
        val y = _durum.value.silinecekYol ?: return
        _durum.update { it.copy(silinecekYol = null) }
        if (!evet) return
        var eklenen = 0
        for (c in y.cizgiler) {
            val t = yolTamponu(c, 20.0, y.ad)
            if (t.halka.size >= 3) {
                app.bolgeler.ekle(y.ad, t.halka, BolgeTuru.YOL)
                eklenen++
            }
        }
        mesaj(if (eklenen > 0) "\"${y.ad}\" rotalardan çıkarıldı" else "Yol tamponu oluşturulamadı (çekirdek boş döndü)")
    }

    companion object {
        private const val ETIKET = "AnaVM"

        /** Noktanın çizgiye yaklaşık uzaklığı (metre, yerel düzlem). */
        fun cizgiyeUzaklik(k: Konum, c: List<Konum>): Double {
            val kx = Math.cos(Math.toRadians(k.lat)) * 111_320.0
            val ky = 110_540.0
            var en = Double.MAX_VALUE
            for (i in 0 until c.size - 1) {
                val ax = (c[i].lon - k.lon) * kx; val ay = (c[i].lat - k.lat) * ky
                val bx = (c[i + 1].lon - k.lon) * kx; val by = (c[i + 1].lat - k.lat) * ky
                val dx = bx - ax; val dy = by - ay
                val l = dx * dx + dy * dy
                val t = if (l == 0.0) 0.0 else (-(ax * dx + ay * dy) / l).coerceIn(0.0, 1.0)
                val px = ax + t * dx; val py = ay + t * dy
                en = minOf(en, Math.sqrt(px * px + py * py))
            }
            return en
        }

        fun planHataMetni(e: PlanHatasi): String =
            when (e) {
                is PlanHatasi.RotaYok -> "Rota bulunamadı: ${e.mesaj}"
                is PlanHatasi.Motor -> "Rota motoru hatası: ${e.mesaj}"
                is PlanHatasi.Ic -> "Çekirdek hatası: ${e.mesaj}"
                is PlanHatasi.YasakBolgeGerekli -> "Varış yasak bölgede (${e.bolge})"
            }
    }
}
