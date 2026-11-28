package com.avsessisozx.motorota.ui

import android.content.Context
import android.os.Build
import com.avsessisozx.motorota.BuildConfig
import com.avsessisozx.motorota.Gunluk
import com.avsessisozx.motorota.MotoRota
import com.avsessisozx.motorota.harita.HaritaStili
import com.avsessisozx.motorota.veri.VeriYoneticisi

/** Kopyalanabilir hata raporu metni (docs/ARAYUZ.md "Hata raporu"). */
object HataRaporu {
    fun olustur(context: Context): String {
        val u = MotoRota.uygulama
        val sb = StringBuilder()
        sb.appendLine("=== MotoRota hata raporu ===")
        sb.appendLine("Sürüm: ${BuildConfig.VERSION_NAME} (kod ${BuildConfig.VERSION_CODE}, ${BuildConfig.GIT_SURUM})")
        sb.appendLine("Cihaz: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        sb.appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
        val cekirdek = runCatching { com.avsessisozx.motorota.core.surum() }.getOrElse { "yüklenemedi: ${it.message}" }
        sb.appendLine("Paketler: çekirdek $cekirdek, Ferrostar 0.59.0, valhalla-mobile 0.6.6, maplibre-compose 0.13.0")
        val p = VeriYoneticisi.paket(context)
        sb.appendLine("Veri paketi: ${p?.let { "${it.surum} (${it.tarih})" } ?: "yok"}, hazır=${VeriYoneticisi.hazirMi(context)}")
        VeriYoneticisi.GEREKLI.forEach { ad ->
            val f = VeriYoneticisi.dosya(context, ad)
            sb.appendLine("  $ad: ${if (f.exists()) "${f.length()} bayt" else "yok"} (beklenen ${p?.dosyalar?.get(ad)?.boyut ?: "?"})")
        }
        sb.appendLine("Paket türü: ${VeriYoneticisi.tur(context).ad}")
        sb.appendLine("Harita stili: ${HaritaStili.kaynak}")
        u?.let { sb.appendLine("Tema: ${it.ayarlar.tema.value.ad}") }
        if (u != null) {
            sb.appendLine("TTS: ${u.ses.durum.value}")
            sb.appendLine(
                "İzinler: Rahatsız Etmeyin=${if (u.yolculuk.rahatsizEtmeyinIzniVar()) "var" else "yok"}, " +
                    "bildirim okuma=${if (u.yolculuk.bildirimOkumaIzniVar()) "var" else "yok"}"
            )
            val a = u.ayarlar.rota.value
            sb.appendLine(
                "Rota ayarları: otoyoldan kaçın=${a.otoyoldanKacin}, ücretliden kaçın=${a.ucretlidenKacin}, " +
                    "ara yol=${a.araYolTercih}, toprak=${a.toprakYol}, viraj=${a.viraj}"
            )
            sb.appendLine("Etkin yasak bölge: ${u.bolgeler.etkinYasakBolgeler().size} / ${u.bolgeler.bolgeler.value.size}")
            sb.appendLine("Son rota isteği (konumlar yuvarlanmış):")
            sb.appendLine(u.motorSonIstek()?.let { yuvarla(it) } ?: "  yok")
        }
        Gunluk.oncekiCokme()?.let {
            sb.appendLine("--- Önceki çökme ---")
            sb.appendLine(it.take(4000))
        }
        sb.appendLine("--- Son 200 günlük satırı ---")
        Gunluk.sonSatirlar(200).forEach { sb.appendLine(it) }
        return sb.toString()
    }

    /** Koordinatları 3 basamağa (~100 m) yuvarlar ve uzun isteği kısaltır. */
    fun yuvarla(json: String): String {
        val r = Regex("-?\\d+\\.\\d{4,}").replace(json) { m ->
            String.format(java.util.Locale.US, "%.3f", m.value.toDouble())
        }
        return if (r.length > 3000) r.take(3000) + "… (${r.length} karakter)" else r
    }
}
