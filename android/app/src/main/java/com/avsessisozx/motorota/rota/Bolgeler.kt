package com.avsessisozx.motorota.rota

import android.content.Context
import com.avsessisozx.motorota.Gunluk
import com.avsessisozx.motorota.core.Konum
import com.avsessisozx.motorota.core.YasakBolge
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class BolgeTuru(val etiket: String) {
    VARSAYILAN("Varsayılan"),
    CIZIM("Çizilen bölge"),
    YOL("Silinen yol"),
}

data class Bolge(
    val id: String,
    val ad: String,
    val halka: List<Konum>,
    val tur: BolgeTuru,
    val etkin: Boolean,
) {
    fun yasakBolge() = YasakBolge(id = id, ad = ad, halka = halka)
}

/**
 * Yasak bölgeler: varsayılanlar APK içindeki yasak-bolgeler.geojson'dan, kullanıcınınkiler
 * filesDir/bolgeler.json'da. Varsayılanlar silinemez, sadece kapatılabilir.
 */
class BolgeDeposu(private val context: Context) {
    private val dosya = File(context.filesDir, "bolgeler.json")
    private val _bolgeler = MutableStateFlow<List<Bolge>>(emptyList())
    val bolgeler: StateFlow<List<Bolge>> = _bolgeler.asStateFlow()

    init {
        yukle()
    }

    fun etkinYasakBolgeler(): List<YasakBolge> =
        _bolgeler.value.filter { it.etkin && it.halka.size >= 3 }.map { it.yasakBolge() }

    @Synchronized
    fun ekle(ad: String, halka: List<Konum>, tur: BolgeTuru): Bolge {
        val b = Bolge("k-" + UUID.randomUUID().toString().take(8), ad, halka, tur, true)
        _bolgeler.value = _bolgeler.value + b
        kaydet()
        Gunluk.i(ETIKET, "Bölge eklendi: ${b.ad} (${tur.name}, ${halka.size} nokta)")
        return b
    }

    @Synchronized
    fun sil(id: String) {
        _bolgeler.value = _bolgeler.value.filterNot { it.id == id && it.tur != BolgeTuru.VARSAYILAN }
        kaydet()
    }

    @Synchronized
    fun etkinlik(id: String, etkin: Boolean) {
        _bolgeler.value = _bolgeler.value.map { if (it.id == id) it.copy(etkin = etkin) else it }
        kaydet()
    }

    private fun yukle() {
        val varsayilan = runCatching { varsayilanlariOku() }
            .onFailure { Gunluk.e(ETIKET, "Varsayılan bölgeler okunamadı", it) }
            .getOrDefault(emptyList())
        var kapali = emptySet<String>()
        var kullanici = emptyList<Bolge>()
        if (dosya.exists()) {
            runCatching {
                    val j = JSONObject(dosya.readText())
                    kapali = j.optJSONArray("kapali_varsayilan").diziler().toSet()
                    val arr = j.optJSONArray("kullanici") ?: JSONArray()
                    kullanici =
                        (0 until arr.length()).map { i ->
                            val o = arr.getJSONObject(i)
                            Bolge(
                                id = o.getString("id"),
                                ad = o.getString("ad"),
                                halka = halkaOku(o.getJSONArray("halka")),
                                tur = runCatching { BolgeTuru.valueOf(o.getString("tur")) }
                                    .getOrDefault(BolgeTuru.CIZIM),
                                etkin = o.optBoolean("etkin", true),
                            )
                        }
                }
                .onFailure { Gunluk.e(ETIKET, "bolgeler.json okunamadı", it) }
        }
        _bolgeler.value = varsayilan.map { it.copy(etkin = it.id !in kapali) } + kullanici
    }

    private fun kaydet() {
        val j = JSONObject()
        j.put(
            "kapali_varsayilan",
            JSONArray(_bolgeler.value.filter { it.tur == BolgeTuru.VARSAYILAN && !it.etkin }.map { it.id }),
        )
        val arr = JSONArray()
        _bolgeler.value
            .filter { it.tur != BolgeTuru.VARSAYILAN }
            .forEach { b ->
                arr.put(
                    JSONObject()
                        .put("id", b.id)
                        .put("ad", b.ad)
                        .put("tur", b.tur.name)
                        .put("etkin", b.etkin)
                        .put("halka", halkaYaz(b.halka))
                )
            }
        j.put("kullanici", arr)
        val gecici = File(dosya.parentFile, dosya.name + ".tmp")
        gecici.writeText(j.toString())
        gecici.renameTo(dosya)
    }

    private fun varsayilanlariOku(): List<Bolge> {
        val metin = context.assets.open("yasak-bolgeler.geojson").bufferedReader().use { it.readText() }
        val ozellikler = JSONObject(metin).getJSONArray("features")
        val sonuc = mutableListOf<Bolge>()
        for (i in 0 until ozellikler.length()) {
            val f = ozellikler.getJSONObject(i)
            val ad = f.optJSONObject("properties")?.optString("ad")?.takeIf { it.isNotBlank() } ?: "Bölge ${i + 1}"
            val g = f.getJSONObject("geometry")
            val coklu =
                when (g.getString("type")) {
                    "Polygon" -> listOf(g.getJSONArray("coordinates"))
                    "MultiPolygon" -> {
                        val c = g.getJSONArray("coordinates")
                        (0 until c.length()).map { c.getJSONArray(it) }
                    }
                    else -> emptyList()
                }
            coklu.forEachIndexed { k, poligon ->
                val halka = halkaOku(poligon.getJSONArray(0))
                val id = if (coklu.size == 1) "v-$i" else "v-$i-$k"
                sonuc += Bolge(id, ad, halka, BolgeTuru.VARSAYILAN, true)
            }
        }
        return sonuc
    }

    companion object {
        private const val ETIKET = "Bolgeler"

        /** GeoJSON sırası: [lon, lat]. */
        fun halkaOku(a: JSONArray): List<Konum> =
            (0 until a.length()).map {
                val p = a.getJSONArray(it)
                Konum(lat = p.getDouble(1), lon = p.getDouble(0))
            }

        fun halkaYaz(h: List<Konum>): JSONArray =
            JSONArray().also { arr -> h.forEach { arr.put(JSONArray().put(it.lon).put(it.lat)) } }

        private fun JSONArray?.diziler(): List<String> =
            if (this == null) emptyList() else (0 until length()).map { getString(it) }
    }
}
