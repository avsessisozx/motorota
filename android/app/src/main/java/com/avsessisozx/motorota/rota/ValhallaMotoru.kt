package com.avsessisozx.motorota.rota

import android.content.Context
import com.avsessisozx.motorota.Gunluk
import com.avsessisozx.motorota.core.MotorHatasi
import com.avsessisozx.motorota.core.RotaMotoru
import com.valhalla.valhalla.Valhalla
import com.valhalla.valhalla.config.ValhallaConfigFactory
import java.io.File

/** Rust çekirdeğin kullandığı rota motoru: Valhalla `route` (ham JSON) çağrısı. */
class ValhallaMotoru(private val context: Context, private val tarYolu: File) : RotaMotoru {
    private var valhalla: Valhalla? = null

    @Volatile
    var sonIstek: String? = null
        private set

    @Synchronized
    private fun motor(): Valhalla =
        valhalla
            ?: Valhalla(context, ValhallaConfigFactory.usingTileExtract(tarYolu.absolutePath)).also {
                valhalla = it
                Gunluk.i(ETIKET, "Valhalla açıldı: ${tarYolu.name} (${tarYolu.length() / 1_000_000} MB)")
            }

    @Synchronized
    override fun rotaHam(istekJson: String): String {
        sonIstek = istekJson
        return try {
            motor().routeRaw(istekJson)
        } catch (e: Exception) {
            Gunluk.w(ETIKET, "Valhalla hatası", e)
            throw MotorHatasi.Hata(e.message ?: e.toString())
        }
    }

    @Synchronized
    fun kapat() {
        valhalla?.close()
        valhalla = null
    }

    companion object {
        private const val ETIKET = "Valhalla"
    }
}
