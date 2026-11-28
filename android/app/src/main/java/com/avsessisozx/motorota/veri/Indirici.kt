package com.avsessisozx.motorota.veri

import com.avsessisozx.motorota.Gunluk
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request

/** Kaldığı yerden devam eden indirme ve sha256 (veri paketleri ve uygulama güncellemesi ortak). */
object Indirici {
    private const val ETIKET = "Indirici"

    val istemci: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun metin(url: String, kisaZaman: Boolean = false): String {
        val c = if (kisaZaman) istemci.newBuilder().callTimeout(15, TimeUnit.SECONDS).build() else istemci
        val istek = Request.Builder().url(url).header("Accept", "application/vnd.github+json").build()
        return c.newCall(istek).execute().use {
            if (!it.isSuccessful) throw IOException("HTTP ${it.code}: $url")
            it.body.string()
        }
    }

    /** [parca] dosyasına [toplam] bayta ulaşana kadar indirir; kesilirse kaldığı yerden devam eder. */
    suspend fun indir(url: String, parca: File, toplam: Long, ilerleme: (Long) -> Unit) {
        parca.parentFile?.mkdirs()
        var deneme = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val mevcut = if (parca.exists()) parca.length() else 0L
            if (toplam in 1..mevcut) {
                if (mevcut > toplam) parca.delete() else return
                continue
            }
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
                            if (n - son > 512_000) {
                                son = n
                                ilerleme(n)
                                currentCoroutineContext().ensureActive()
                            }
                        }
                    }
                    ilerleme(n)
                    if (toplam <= 0) return
                }
                deneme = 0
            } catch (e: IOException) {
                deneme++
                Gunluk.w(ETIKET, "İndirme kesildi (deneme $deneme)", e)
                if (deneme >= 8) throw IOException("İndirme tekrar tekrar kesildi: ${e.message}", e)
                delay(2000L * deneme)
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
}
