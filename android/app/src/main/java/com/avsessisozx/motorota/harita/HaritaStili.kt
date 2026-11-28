package com.avsessisozx.motorota.harita

import android.content.Context
import com.avsessisozx.motorota.BuildConfig
import com.avsessisozx.motorota.Gunluk
import com.avsessisozx.motorota.veri.VeriYoneticisi
import java.io.File

/**
 * Harita stilini hazırlar. veri/stil/ (derlemede assets/stil/'e kopyalanır) varsa onu, yoksa
 * uygulamanın yedek stilini kullanır. Yer tutucular çalışma anında değiştirilir:
 * - {HARITA}: yerel harita.pmtiles (pmtiles://file://...)
 * - {GLYPH}, {SPRITE}: assets'ten dosya sistemine açılmış stil klasörü (file://...)
 */
object HaritaStili {
    private const val ETIKET = "Stil"
    var kaynak: String = "?"
        private set

    fun hazirla(context: Context, koyu: Boolean = false): String {
        val pmtiles = VeriYoneticisi.dosya(context, "harita.pmtiles").absolutePath
        val stilKlasoru = stilleriAc(context)
        val ham: String
        val koyuDosya = stilKlasoru?.let { File(it, "stil-koyu.json") }
        if (koyu && koyuDosya != null && koyuDosya.exists()) {
            ham = koyuDosya.readText()
            kaynak = "veri/stil (koyu)"
        } else if (stilKlasoru != null && File(stilKlasoru, "stil.json").exists()) {
            ham = File(stilKlasoru, "stil.json").readText()
            kaynak = "veri/stil"
        } else {
            ham = context.assets.open("yedek-stil.json").bufferedReader().use { it.readText() }
            kaynak = "yedek"
        }
        val kok = "file://" + (stilKlasoru?.absolutePath ?: "")
        // veri/stil/README.md: {GLYPH} = glyphs klasörü, {SPRITE} = uzantısız sprite dosyası.
        val glyph = if (stilKlasoru != null && File(stilKlasoru, "glyphs").isDirectory) "$kok/glyphs" else kok
        val sprite = if (stilKlasoru != null && File(stilKlasoru, "sprite.json").exists()) "$kok/sprite" else kok
        var sonuc =
            ham.replace("pmtiles://{HARITA}", "pmtiles://file://$pmtiles")
                .replace("pmtiles://file://{HARITA}", "pmtiles://file://$pmtiles")
                .replace("file://{HARITA}", "pmtiles://file://$pmtiles")
                .replace("{HARITA}", "pmtiles://file://$pmtiles")
                .replace("{GLYPH}", glyph)
                .replace("{SPRITE}", sprite)
        if (koyu && !kaynak.endsWith("(koyu)")) {
            // Veri paketinde koyu stil yoksa açık stilden koyulaştırılır (yer tutucular değiştikten sonra:
            // org.json "/" karakterini "\\/" yazdığı için önce yapılırsa yer tutucular bulunamaz).
            sonuc = runCatching { KoyuStil.uret(sonuc) }.getOrElse { Gunluk.e(ETIKET, "Koyu stil üretilemedi", it); sonuc }
            kaynak += " (koyulaştırılmış)"
        }
        Gunluk.i(ETIKET, "Stil hazır (kaynak: $kaynak, ${sonuc.length} karakter)")
        return sonuc
    }

    /** assets/stil klasörünü (alt klasörleriyle) bir kez filesDir altına açar; yoksa null. */
    private fun stilleriAc(context: Context): File? {
        val liste = context.assets.list("stil") ?: return null
        if (liste.isEmpty()) return null
        val hedef = File(context.filesDir, "stil-${BuildConfig.VERSION_CODE}")
        val bitti = File(hedef, ".tamam")
        if (!bitti.exists()) {
            hedef.deleteRecursively()
            kopyala(context, "stil", hedef)
            bitti.writeText("1")
            context.filesDir.listFiles()?.filter { it.name.startsWith("stil-") && it != hedef }?.forEach {
                it.deleteRecursively()
            }
        }
        return hedef
    }

    private fun kopyala(context: Context, yol: String, hedef: File) {
        val alt = context.assets.list(yol) ?: emptyArray()
        if (alt.isEmpty()) {
            hedef.parentFile?.mkdirs()
            context.assets.open(yol).use { g -> hedef.outputStream().use { g.copyTo(it) } }
        } else {
            hedef.mkdirs()
            alt.forEach { kopyala(context, "$yol/$it", File(hedef, it)) }
        }
    }
}
