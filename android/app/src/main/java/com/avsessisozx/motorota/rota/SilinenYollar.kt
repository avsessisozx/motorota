package com.avsessisozx.motorota.rota

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.avsessisozx.motorota.Gunluk
import com.avsessisozx.motorota.core.Konum
import com.avsessisozx.motorota.core.YasakNokta
import com.avsessisozx.motorota.core.yolCizgileri
import com.avsessisozx.motorota.core.yolNoktalari
import com.avsessisozx.motorota.veri.VeriYoneticisi
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Adıyla silinen yol (bir il). Veri güncellenince [anahtar] + [il] ile [id] yeniden bulunur. */
data class SilinenYol(
    val id: Long,
    val anahtar: String,
    val ad: String,
    val il: String,
    val uzunlukKm: Double,
    val etkin: Boolean,
)

/**
 * Yol adıyla silinen yollar (docs/ARAYUZ.md 0.3.0). Kalıcı: filesDir/silinen-yollar.json.
 * Etkin yolların yasak noktaları her rota isteğine verilir; çizgileri haritada soluk kırmızı.
 */
class SilinenYollar(private val context: Context) {
    private val dosya = File(context.filesDir, "silinen-yollar.json")
    private val _liste = MutableStateFlow<List<SilinenYol>>(emptyList())
    val liste: StateFlow<List<SilinenYol>> = _liste.asStateFlow()

    private val _cizgiler = MutableStateFlow<List<List<Konum>>>(emptyList())
    /** Etkin silinen yolların çizgileri (harita gösterimi). */
    val cizgiler: StateFlow<List<List<Konum>>> = _cizgiler.asStateFlow()

    @Volatile private var noktalar: List<YasakNokta> = emptyList()
    @Volatile private var hazirlanan: Pair<String, Set<Long>>? = null
    private var veriSurumu: String? = null

    init {
        yukle()
    }

    private fun db() = VeriYoneticisi.dosya(context, "arama.sqlite").absolutePath

    /** Rota isteklerine verilecek yasak noktalar (önbellekli). */
    @Synchronized
    fun yasakNoktalar(): List<YasakNokta> {
        hazirla()
        return noktalar
    }

    /** Veri değiştiyse id'leri yeniden bulur; etkin kümenin noktalarını ve çizgilerini yükler. */
    @Synchronized
    fun hazirla() {
        val surum = VeriYoneticisi.paket(context)?.surum ?: return
        if (veriSurumu != surum) {
            yenidenEsle()
            veriSurumu = surum
        }
        val etkin = _liste.value.filter { it.etkin && it.id > 0 }.map { it.id }.toSet()
        val anahtar = surum to etkin
        if (hazirlanan == anahtar) return
        val t0 = System.currentTimeMillis()
        noktalar = if (etkin.isEmpty()) emptyList() else runCatching { yolNoktalari(db(), etkin.toList()) }
            .onFailure { Gunluk.e(ETIKET, "Yol noktaları okunamadı", it) }.getOrDefault(emptyList())
        _cizgiler.value = if (etkin.isEmpty()) emptyList() else runCatching { yolCizgileri(db(), etkin.toList()) }
            .onFailure { Gunluk.e(ETIKET, "Yol çizgileri okunamadı", it) }.getOrDefault(emptyList())
        hazirlanan = anahtar
        Gunluk.i(ETIKET, "Silinen yollar: ${etkin.size} etkin, ${noktalar.size} yasak nokta (${System.currentTimeMillis() - t0} ms)")
    }

    /** Veri paketi değişince satır id'leri değişebilir: anahtar + il ile yeniden bul. */
    private fun yenidenEsle() {
        if (_liste.value.isEmpty()) return
        val yeni =
            runCatching {
                    SQLiteDatabase.openDatabase(db(), null, SQLiteDatabase.OPEN_READONLY).use { d ->
                        _liste.value.map { y ->
                            d.rawQuery("SELECT id, uzunluk_km FROM silinebilir_yol WHERE anahtar=? AND il=? LIMIT 1", arrayOf(y.anahtar, y.il))
                                .use { c -> if (c.moveToFirst()) y.copy(id = c.getLong(0), uzunlukKm = c.getDouble(1)) else y.copy(id = -1) }
                        }
                    }
                }
                .onFailure { Gunluk.e(ETIKET, "Silinen yollar yeniden eşlenemedi", it) }
                .getOrNull() ?: return
        val kayip = yeni.filter { it.id < 0 }
        if (kayip.isNotEmpty()) Gunluk.w(ETIKET, "Yeni veride bulunamayan yollar: ${kayip.map { "${it.ad}/${it.il}" }}")
        _liste.value = yeni
        kaydet()
    }

    /** Arama sonucu satırının anahtarı (veritabanından). */
    fun anahtar(id: Long): String? =
        runCatching {
                SQLiteDatabase.openDatabase(db(), null, SQLiteDatabase.OPEN_READONLY).use { d ->
                    d.rawQuery("SELECT anahtar FROM silinebilir_yol WHERE id=?", arrayOf(id.toString())).use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }
            }
            .onFailure { Gunluk.w(ETIKET, "Anahtar okunamadı", it) }
            .getOrNull()

    @Synchronized
    fun ekle(yollar: List<SilinenYol>) {
        val varolan = _liste.value.associateBy { it.anahtar to it.il }
        val eklenecek = yollar.filter { (it.anahtar to it.il) !in varolan }
        _liste.value = _liste.value.map { y -> if (yollar.any { it.anahtar == y.anahtar && it.il == y.il }) y.copy(etkin = true) else y } + eklenecek
        hazirlanan = null
        kaydet()
        Gunluk.i(ETIKET, "Silinen yol eklendi: ${yollar.joinToString { "${it.ad}/${it.il}" }}")
    }

    @Synchronized
    fun etkinlik(anahtar: String, il: String, etkin: Boolean) {
        _liste.value = _liste.value.map { if (it.anahtar == anahtar && it.il == il) it.copy(etkin = etkin) else it }
        hazirlanan = null
        kaydet()
    }

    @Synchronized
    fun sil(anahtar: String, il: String) {
        _liste.value = _liste.value.filterNot { it.anahtar == anahtar && it.il == il }
        hazirlanan = null
        kaydet()
    }

    private fun yukle() {
        if (!dosya.exists()) return
        runCatching {
                val j = JSONObject(dosya.readText())
                veriSurumu = j.optString("veri").takeIf { it.isNotEmpty() }
                val a = j.getJSONArray("yollar")
                _liste.value =
                    (0 until a.length()).map {
                        val o = a.getJSONObject(it)
                        SilinenYol(o.getLong("id"), o.getString("anahtar"), o.getString("ad"), o.getString("il"),
                            o.optDouble("km", 0.0), o.optBoolean("etkin", true))
                    }
            }
            .onFailure { Gunluk.e(ETIKET, "silinen-yollar.json okunamadı", it) }
    }

    private fun kaydet() {
        val a = JSONArray()
        _liste.value.forEach {
            a.put(JSONObject().put("id", it.id).put("anahtar", it.anahtar).put("ad", it.ad).put("il", it.il)
                .put("km", it.uzunlukKm).put("etkin", it.etkin))
        }
        val g = File(dosya.parentFile, dosya.name + ".tmp")
        g.writeText(JSONObject().put("veri", veriSurumu ?: VeriYoneticisi.paket(context)?.surum ?: "").put("yollar", a).toString())
        g.renameTo(dosya)
    }

    companion object {
        private const val ETIKET = "SilinenYol"
    }
}
