package com.avsessisozx.motorota.veri

import android.content.Context
import com.avsessisozx.motorota.BuildConfig
import com.avsessisozx.motorota.Gunluk
import java.io.File
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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

/** Hangi bölgenin verisi: release'te İstanbul dosyaları "istanbul-" önekiyle durur. */
enum class PaketTuru(val onek: String, val ad: String, val yaklasik: String) {
    ISTANBUL("istanbul-", "Sadece İstanbul", "~180 MB"),
    TURKIYE("", "Tüm Türkiye", "~1,9 GB"),
}

sealed class IndirmeDurumu {
    data object Bos : IndirmeDurumu()

    data object Araniyor : IndirmeDurumu()

    data class Indiriliyor(
        val etiket: String,
        val tur: PaketTuru,
        val dosya: String,
        val genelIndirilen: Long,
        val genelToplam: Long,
        /** bayt/sn, son birkaç saniyenin ortalaması */
        val hiz: Double,
    ) : IndirmeDurumu() {
        val kalanSn: Long get() = if (hiz > 1) ((genelToplam - genelIndirilen) / hiz).toLong() else -1
    }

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

    private fun prefs(context: Context) = context.getSharedPreferences("veri", Context.MODE_PRIVATE)

    /** Yüklü (veya yüklenmekte olan) paketin türü. 0.1.0'dan gelenler Türkiye'dir. */
    fun tur(context: Context): PaketTuru =
        runCatching { PaketTuru.valueOf(prefs(context).getString("tur", null) ?: "") }.getOrDefault(PaketTuru.TURKIYE)

    fun turKaydet(context: Context, t: PaketTuru) {
        prefs(context).edit().putString("tur", t.name).commit()
    }

    fun paket(context: Context): PaketBilgisi? {
        val f = dosya(context, "paket.json")
        if (!f.exists()) return null
        return runCatching { PaketBilgisi.ayristir(f.readText()) }
            .onFailure { Gunluk.e(ETIKET, "paket.json bozuk", it) }
            .getOrNull()
    }

    /** Uzak dosyanın paket.json'daki kaydı; İstanbul önekli yoksa (eski/test paketi) öneksiz. */
    private fun kayit(p: PaketBilgisi, tur: PaketTuru, ad: String): DosyaBilgisi? =
        p.dosyalar[tur.onek + ad] ?: if (tur == PaketTuru.ISTANBUL) null else p.dosyalar[ad]

    /** Tüm dosyalar var ve boyutları paket.json ile aynıysa hazırdır (sha256 indirmede kontrol edilir). */
    fun hazirMi(context: Context): Boolean {
        val p = paket(context) ?: return false
        val t = tur(context)
        return GEREKLI.all { ad ->
            val bilgi = kayit(p, t, ad) ?: return@all false
            val f = dosya(context, ad)
            f.exists() && f.length() == bilgi.boyut
        }
    }

    /** Yüklü paketin boyutu (bayt). */
    fun yukluBoyut(context: Context): Long = GEREKLI.sumOf { dosya(context, it).let { f -> if (f.exists()) f.length() else 0L } }

    fun sil(context: Context) {
        klasor(context).listFiles()?.forEach { it.delete() }
        Gunluk.i(ETIKET, "Veri paketi silindi")
    }

    data class Surum(val etiket: String, val varliklar: Map<String, Pair<String, Long>>) {
        fun destekler(t: PaketTuru) = (GEREKLI.map { t.onek + it } + "paket.json").all { it in varliklar }

        fun boyut(t: PaketTuru) = GEREKLI.sumOf { varliklar[t.onek + it]?.second ?: 0L }
    }

    /** GitHub'daki veri release'leri (prerelease dahil), en yeni önce. Test için değiştirilebilir. */
    @Volatile var surumKaynagi: () -> String = {
        Indirici.metin("https://api.github.com/repos/$REPO/releases?per_page=100", kisaZaman = true)
    }

    fun surumler(): List<Surum> {
        val arr = JSONArray(surumKaynagi())
        val hepsi =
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
        val tarihli = hepsi.filter { Regex("""veri-\d{4}-\d{2}-\d{2}""").matches(it.etiket) }.sortedByDescending { it.etiket }
        val test = hepsi.filter { it.etiket == "veri-test" }
        return if (BuildConfig.VERI_TEST) test + tarihli else tarihli + test
    }

    /** Seçilen tür için en yeni uygun veri sürümü. */
    fun enYeniSurum(t: PaketTuru): Surum =
        surumler().firstOrNull { it.destekler(t) }
            ?: throw IOException(
                if (t == PaketTuru.ISTANBUL) "İstanbul paketi henüz yayınlanmamış." else "Yayınlanmış veri paketi bulunamadı."
            )

    /** Yüklü olandan daha yeni bir veri sürümü varsa onu döndürür (yeni harita bildirimi). */
    fun yeniSurum(context: Context): Surum? {
        val yuklu = paket(context)?.surum ?: return null
        val t = tur(context)
        val en = surumler().firstOrNull { it.destekler(t) && it.etiket != "veri-test" } ?: return null
        // Test paketi (veri-test) güncellenmez; tarihli sürümler etikete göre karşılaştırılır.
        if (yuklu == "veri-test") return null
        return if (en.etiket > yuklu) en else null
    }

    /** İndirir, kaldığı yerden devam eder, sha256 kontrol eder. paket.json en son yazılır. */
    suspend fun indir(context: Context, t: PaketTuru, bildir: (IndirmeDurumu) -> Unit) {
        bildir(IndirmeDurumu.Araniyor)
        val surum = enYeniSurum(t)
        Gunluk.i(ETIKET, "Veri sürümü: ${surum.etiket} (${t.name})")
        val klasor = klasor(context)
        if (tur(context) != t) {
            // Tür değişti: eski dosyaların doğrulama kaydı geçersiz
            File(klasor, "paket.json").delete()
            turKaydet(context, t)
        }
        val paketMetni = Indirici.metin(surum.varliklar.getValue("paket.json").first)
        val paket = PaketBilgisi.ayristir(paketMetni)
        val dogrulananlar = dogrulamaOku(context)
        val kayitlar = GEREKLI.associateWith { ad -> kayit(paket, t, ad) ?: throw IOException("paket.json içinde ${t.onek}$ad yok") }

        val genelToplam = kayitlar.values.sumOf { it.boyut }
        val eksikBoyut =
            GEREKLI.sumOf { ad ->
                val b = kayitlar.getValue(ad)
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
        val olcum = ArrayDeque<Pair<Long, Long>>() // (zaman ms, genel bayt)
        for (ad in GEREKLI) {
            currentCoroutineContext().ensureActive()
            val bilgi = kayitlar.getValue(ad)
            val hedef = File(klasor, ad)
            if (hedef.exists() && hedef.length() == bilgi.boyut && dogrulananlar[ad] == bilgi.sha256) {
                oncekiler += bilgi.boyut
                continue
            }
            val parca = File(klasor, "$ad.part")
            val uzak = surum.varliklar[t.onek + ad]?.first ?: surum.varliklar.getValue(ad).first
            Indirici.indir(uzak, parca, bilgi.boyut) { n ->
                val simdi = System.currentTimeMillis()
                val genel = oncekiler + n
                olcum.addLast(simdi to genel)
                while (olcum.size > 2 && simdi - olcum.first().first > 8000) olcum.removeFirst()
                val ilk = olcum.first()
                val hiz = if (simdi > ilk.first) (genel - ilk.second) * 1000.0 / (simdi - ilk.first) else 0.0
                bildir(IndirmeDurumu.Indiriliyor(surum.etiket, t, ad, genel, genelToplam, hiz))
            }
            val ozet = Indirici.sha256(parca) { oran -> bildir(IndirmeDurumu.Dogrulaniyor(ad, oran)) }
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

    fun sha256(f: File, ilerleme: (Float) -> Unit = {}) = Indirici.sha256(f, ilerleme)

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
