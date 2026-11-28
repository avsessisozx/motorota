package com.avsessisozx.motorota.veri

import android.content.Context
import com.avsessisozx.motorota.BuildConfig
import com.avsessisozx.motorota.Gunluk
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class DosyaBilgisi(val boyut: Long, val sha256: String)

data class PaketBilgisi(val surum: String, val tarih: String, val dosyalar: Map<String, DosyaBilgisi>) {
    companion object {
        fun ayristir(metin: String): PaketBilgisi {
            val j = JSONObject(metin)
            val d = j.getJSONObject("dosyalar")
            val dosyalar =
                d.keys().asSequence().associateWith {
                    val o = d.getJSONObject(it)
                    DosyaBilgisi(o.getLong("boyut"), o.getString("sha256").lowercase())
                }
            return PaketBilgisi(j.optString("surum"), j.optString("tarih"), dosyalar)
        }
    }
}

sealed class IndirmeDurumu {
    data object Bos : IndirmeDurumu()

    data object Araniyor : IndirmeDurumu()

    data class Indiriliyor(
        val etiket: String,
        val dosya: String,
        val indirilen: Long,
        val toplam: Long,
        val genelIndirilen: Long,
        val genelToplam: Long,
    ) : IndirmeDurumu()

    data class Dogrulaniyor(val dosya: String, val oran: Float) : IndirmeDurumu()

    data class Bitti(val etiket: String) : IndirmeDurumu()

    data class Hata(val mesaj: String) : IndirmeDurumu()
}

/** Veri paketlerinin (rota.tar, harita.pmtiles, arama.sqlite) yeri, kontrolü ve indirilmesi. */
object VeriYoneticisi {
    private const val ETIKET = "Veri"
    const val REPO = "avsessisozx/motorota"
    val GEREKLI = listOf("rota.tar", "harita.pmtiles", "arama.sqlite")

    fun klasor(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "veri").also { it.mkdirs() }

    fun dosya(context: Context, ad: String) = File(klasor(context), ad)

    fun paket(context: Context): PaketBilgisi? {
        val f = dosya(context, "paket.json")
        if (!f.exists()) return null
        return runCatching { PaketBilgisi.ayristir(f.readText()) }
            .onFailure { Gunluk.e(ETIKET, "paket.json bozuk", it) }
            .getOrNull()
    }

    /** Tüm dosyalar var ve boyutları paket.json ile aynıysa hazırdır (sha256 indirmede kontrol edilir). */
    fun hazirMi(context: Context): Boolean {
        val p = paket(context) ?: return false
        return GEREKLI.all { ad ->
            val bilgi = p.dosyalar[ad] ?: return@all false
            val f = dosya(context, ad)
            f.exists() && f.length() == bilgi.boyut
        }
    }

    private val istemci by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    data class Surum(val etiket: String, val varliklar: Map<String, Pair<String, Long>>)

    /** En yeni veri-AAAA-AA-GG release'ini bulur (test derlemesinde veri-test). */
    fun enYeniSurum(): Surum {
        val istek =
            Request.Builder()
                .url("https://api.github.com/repos/$REPO/releases?per_page=100")
                .header("Accept", "application/vnd.github+json")
                .build()
        val govde =
            istemci.newCall(istek).execute().use { c ->
                if (!c.isSuccessful) throw IOException("GitHub cevabı: HTTP ${c.code}")
                c.body.string()
            }
        val arr = JSONArray(govde)
        val surumler =
            (0 until arr.length()).map { arr.getJSONObject(it) }.filter { !it.optBoolean("draft") }.map { r ->
                val v = r.getJSONArray("assets")
                Surum(
                    r.getString("tag_name"),
                    (0 until v.length()).associate {
                        val a = v.getJSONObject(it)
                        a.getString("name") to (a.getString("browser_download_url") to a.getLong("size"))
                    },
                )
            }
        val tamam = surumler.filter { s -> (GEREKLI + "paket.json").all { it in s.varliklar } }
        val tarihli = tamam.filter { Regex("""veri-\d{4}-\d{2}-\d{2}""").matches(it.etiket) }.sortedByDescending { it.etiket }
        val test = tamam.firstOrNull { it.etiket == "veri-test" }
        return (if (BuildConfig.VERI_TEST) test ?: tarihli.firstOrNull() else tarihli.firstOrNull() ?: test)
            ?: throw IOException("Yayınlanmış veri paketi bulunamadı (veri-* release yok).")
    }

    /** İndirir, kaldığı yerden devam eder, sha256 kontrol eder. paket.json en son yazılır. */
    suspend fun indir(context: Context, bildir: (IndirmeDurumu) -> Unit) {
        bildir(IndirmeDurumu.Araniyor)
        val surum = enYeniSurum()
        Gunluk.i(ETIKET, "Veri sürümü: ${surum.etiket}")
        val klasor = klasor(context)
        val paketMetni =
            istemci.newCall(Request.Builder().url(surum.varliklar.getValue("paket.json").first).build()).execute().use {
                if (!it.isSuccessful) throw IOException("paket.json indirilemedi: HTTP ${it.code}")
                it.body.string()
            }
        val paket = PaketBilgisi.ayristir(paketMetni)
        val dogrulananlar = dogrulamaOku(context)

        val genelToplam = GEREKLI.sumOf { paket.dosyalar[it]?.boyut ?: 0L }
        val eksikBoyut =
            GEREKLI.sumOf { ad ->
                val b = paket.dosyalar[ad] ?: throw IOException("paket.json içinde $ad yok")
                val f = File(klasor, ad)
                if (f.exists() && f.length() == b.boyut && dogrulananlar[ad] == b.sha256) 0L
                else b.boyut - File(klasor, "$ad.part").let { if (it.exists()) it.length() else 0L }
            }
        if (klasor.usableSpace < eksikBoyut + 200L * 1024 * 1024) {
            throw IOException(
                "Yer yetersiz: %.1f GB gerekli, %.1f GB boş.".format(eksikBoyut / 1e9, klasor.usableSpace / 1e9)
            )
        }

        var oncekiler = 0L
        for (ad in GEREKLI) {
            currentCoroutineContext().ensureActive()
            val bilgi = paket.dosyalar.getValue(ad)
            val hedef = File(klasor, ad)
            if (hedef.exists() && hedef.length() == bilgi.boyut && dogrulananlar[ad] == bilgi.sha256) {
                oncekiler += bilgi.boyut
                continue
            }
            val parca = File(klasor, "$ad.part")
            dosyaIndir(surum.varliklar.getValue(ad).first, parca, bilgi.boyut) { n ->
                bildir(IndirmeDurumu.Indiriliyor(surum.etiket, ad, n, bilgi.boyut, oncekiler + n, genelToplam))
            }
            val ozet = sha256(parca) { oran -> bildir(IndirmeDurumu.Dogrulaniyor(ad, oran)) }
            if (ozet != bilgi.sha256) {
                parca.delete()
                throw IOException("$ad bozuk indi (sha256 uyuşmadı). Tekrar deneyin.")
            }
            if (hedef.exists()) hedef.delete()
            if (!parca.renameTo(hedef)) throw IOException("$ad yerine konamadı")
            dogrulananlar[ad] = bilgi.sha256
            dogrulamaYaz(context, dogrulananlar)
            oncekiler += bilgi.boyut
            Gunluk.i(ETIKET, "$ad tamam (${bilgi.boyut} bayt)")
        }
        File(klasor, "paket.json").writeText(paketMetni)
        bildir(IndirmeDurumu.Bitti(surum.etiket))
    }

    private suspend fun dosyaIndir(url: String, parca: File, toplam: Long, ilerleme: (Long) -> Unit) {
        var deneme = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val mevcut = if (parca.exists()) parca.length() else 0L
            if (mevcut == toplam) return
            if (mevcut > toplam) parca.delete()
            try {
                val istek = Request.Builder().url(url).apply { if (mevcut > 0) header("Range", "bytes=$mevcut-") }.build()
                istemci.newCall(istek).execute().use { c ->
                    if (c.code == 416) {
                        parca.delete()
                        throw IOException("Sunucu aralığı reddetti, baştan")
                    }
                    if (!c.isSuccessful) throw IOException("HTTP ${c.code}")
                    val ekle = mevcut > 0 && c.code == 206
                    var n = if (ekle) mevcut else 0L
                    FileOutputStream(parca, ekle).use { out ->
                        val girdi = c.body.byteStream()
                        val tampon = ByteArray(256 * 1024)
                        var son = 0L
                        while (true) {
                            val k = girdi.read(tampon)
                            if (k < 0) break
                            out.write(tampon, 0, k)
                            n += k
                            if (n - son > 1_000_000) {
                                son = n
                                ilerleme(n)
                                currentCoroutineContext().ensureActive()
                            }
                        }
                    }
                    ilerleme(n)
                }
                deneme = 0
            } catch (e: IOException) {
                deneme++
                Gunluk.w(ETIKET, "İndirme kesildi (deneme $deneme)", e)
                if (deneme >= 8) throw IOException("İndirme tekrar tekrar kesildi: ${e.message}", e)
                kotlinx.coroutines.delay(2000L * deneme)
            }
        }
    }

    fun sha256(f: File, ilerleme: (Float) -> Unit = {}): String {
        val md = MessageDigest.getInstance("SHA-256")
        val toplam = f.length().coerceAtLeast(1)
        var n = 0L
        var son = 0L
        f.inputStream().use { girdi ->
            val tampon = ByteArray(1024 * 1024)
            while (true) {
                val k = girdi.read(tampon)
                if (k < 0) break
                md.update(tampon, 0, k)
                n += k
                if (n - son > 50_000_000) {
                    son = n
                    ilerleme(n.toFloat() / toplam)
                }
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun dogrulamaOku(context: Context): MutableMap<String, String> {
        val f = dosya(context, "dogrulama.json")
        if (!f.exists()) return mutableMapOf()
        return runCatching {
                val j = JSONObject(f.readText())
                j.keys().asSequence().associateWith { j.getString(it) }.toMutableMap()
            }
            .getOrDefault(mutableMapOf())
    }

    private fun dogrulamaYaz(context: Context, m: Map<String, String>) {
        dosya(context, "dogrulama.json").writeText(JSONObject(m).toString())
    }
}
