package com.avsessisozx.motorota.guncelleme

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.avsessisozx.motorota.BuildConfig
import com.avsessisozx.motorota.Gunluk
import com.avsessisozx.motorota.veri.Indirici
import com.avsessisozx.motorota.veri.VeriYoneticisi
import java.io.File
import java.io.IOException
import org.json.JSONArray

data class UygulamaSurumu(
    val etiket: String,
    val url: String,
    val boyut: Long,
    /** GitHub'ın verdiği sha256 (yoksa sadece boyut kontrol edilir) */
    val sha256: String?,
    val notlar: String,
)

/** GitHub releases'ten uygulama güncellemesi: sadece `v*` etiketleri, dosya `MotoRota.apk`. */
object Guncelleyici {
    private const val ETIKET = "Guncelleme"
    private const val GUN_MS = 24L * 60 * 60 * 1000

    @Volatile var kaynak: () -> String = {
        Indirici.metin("https://api.github.com/repos/${VeriYoneticisi.REPO}/releases?per_page=30", kisaZaman = true)
    }

    /** Test için mevcut sürümü değiştirmeye izin verir. */
    @Volatile var mevcutSurum: String = BuildConfig.VERSION_NAME

    fun karsilastir(a: String, b: String): Int {
        fun parca(s: String) = s.trimStart('v').split('.', '-').mapNotNull { it.toIntOrNull() }
        val x = parca(a)
        val y = parca(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    fun enYeni(): UygulamaSurumu? {
        val arr = JSONArray(kaynak())
        return (0 until arr.length())
            .map { arr.getJSONObject(it) }
            .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") }
            .filter { Regex("""v\d+\.\d+\.\d+""").matches(it.getString("tag_name")) }
            .mapNotNull { r ->
                val v = r.getJSONArray("assets")
                (0 until v.length()).map { v.getJSONObject(it) }.firstOrNull { it.getString("name") == "MotoRota.apk" }?.let { a ->
                    UygulamaSurumu(
                        r.getString("tag_name"),
                        a.getString("browser_download_url"),
                        a.getLong("size"),
                        a.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"),
                        r.optString("body"),
                    )
                }
            }
            .maxWithOrNull { a, b -> karsilastir(a.etiket, b.etiket) }
    }

    /**
     * Mevcut sürümden yeni bir sürüm varsa döndürür. [zorla] değilse günde en fazla bir kez
     * internete çıkar; internet yoksa sessizce null.
     */
    fun kontrolEt(context: Context, zorla: Boolean = false): UygulamaSurumu? {
        val prefs = context.getSharedPreferences("guncelleme", Context.MODE_PRIVATE)
        val simdi = System.currentTimeMillis()
        if (!zorla && simdi - prefs.getLong("son_kontrol", 0) < GUN_MS) return null
        return try {
            val en = enYeni()
            prefs.edit().putLong("son_kontrol", simdi).apply()
            Gunluk.i(ETIKET, "En yeni sürüm: ${en?.etiket}, mevcut: $mevcutSurum")
            en?.takeIf { karsilastir(it.etiket, mevcutSurum) > 0 }
        } catch (e: Exception) {
            Gunluk.w(ETIKET, "Güncelleme kontrolü yapılamadı", e)
            if (zorla) throw e
            null
        }
    }

    fun apkDosyasi(context: Context, s: UygulamaSurumu) =
        File(File(context.getExternalFilesDir(null) ?: context.filesDir, "guncelleme"), "MotoRota-${s.etiket}.apk")

    /** APK'yı indirir (devam ettirilebilir) ve boyut/sha256 kontrol eder. */
    suspend fun indir(context: Context, s: UygulamaSurumu, ilerleme: (Float) -> Unit): File {
        val hedef = apkDosyasi(context, s)
        hedef.parentFile?.listFiles()?.filter { !it.name.startsWith("MotoRota-${s.etiket}") }?.forEach { it.delete() }
        if (hedef.exists() && hedef.length() == s.boyut) return hedef
        val parca = File(hedef.path + ".part")
        Indirici.indir(s.url, parca, s.boyut) { n -> ilerleme(n.toFloat() / s.boyut) }
        if (parca.length() != s.boyut) throw IOException("APK boyutu tutmadı")
        if (s.sha256 != null && Indirici.sha256(parca) != s.sha256.lowercase()) {
            parca.delete()
            throw IOException("APK bozuk indi (sha256 uyuşmadı)")
        }
        parca.renameTo(hedef)
        Gunluk.i(ETIKET, "APK indi: ${hedef.name}")
        return hedef
    }

    fun kurulumIzniVar(context: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun izinEkrani(context: Context) =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun yukleyiciNiyeti(context: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.dosyalar", apk)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
