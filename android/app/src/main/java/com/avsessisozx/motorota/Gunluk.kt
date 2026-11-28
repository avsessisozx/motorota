package com.avsessisozx.motorota

import android.content.Context
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Uygulama içi halka tamponlu günlük. Hata raporu ekranı son satırları buradan alır. */
object Gunluk {
    private const val KAPASITE = 600
    private val satirlar = ArrayDeque<String>()
    private val bicim = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private var cokmeDosyasi: File? = null

    fun kur(context: Context) {
        cokmeDosyasi = File(context.filesDir, "son-cokme.txt")
        val onceki = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, hata ->
            try {
                e("COKME", "Yakalanmamış hata (${thread.name})", hata)
                cokmeDosyasi?.writeText(
                    "Zaman: ${Date()}\n" + yiginMetni(hata) + "\n--- Son günlük ---\n" +
                        sonSatirlar(80).joinToString("\n")
                )
            } catch (_: Throwable) {
            }
            onceki?.uncaughtException(thread, hata)
        }
    }

    fun oncekiCokme(): String? = cokmeDosyasi?.takeIf { it.exists() }?.readText()

    fun cokmeyiSil() {
        cokmeDosyasi?.delete()
    }

    fun i(etiket: String, mesaj: String) {
        Log.i(etiket, mesaj)
        ekle("I", etiket, mesaj)
    }

    fun w(etiket: String, mesaj: String, hata: Throwable? = null) {
        Log.w(etiket, mesaj, hata)
        ekle("W", etiket, if (hata != null) "$mesaj: ${hata.javaClass.simpleName}: ${hata.message}" else mesaj)
    }

    fun e(etiket: String, mesaj: String, hata: Throwable? = null) {
        Log.e(etiket, mesaj, hata)
        ekle("E", etiket, if (hata != null) "$mesaj\n${yiginMetni(hata).lines().take(12).joinToString("\n")}" else mesaj)
    }

    @Synchronized
    private fun ekle(seviye: String, etiket: String, mesaj: String) {
        satirlar.addLast("${bicim.format(Date())} $seviye/$etiket: $mesaj")
        while (satirlar.size > KAPASITE) satirlar.removeFirst()
    }

    @Synchronized
    fun sonSatirlar(adet: Int = 200): List<String> = satirlar.toList().takeLast(adet)

    fun yiginMetni(hata: Throwable): String {
        val sw = StringWriter()
        hata.printStackTrace(PrintWriter(sw))
        return sw.toString()
    }
}
