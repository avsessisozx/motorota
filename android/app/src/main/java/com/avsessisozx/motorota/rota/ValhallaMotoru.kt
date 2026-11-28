package com.avsessisozx.motorota.rota

import android.content.Context
import com.avsessisozx.motorota.Gunluk
import com.avsessisozx.motorota.core.MotorHatasi
import com.avsessisozx.motorota.core.RotaMotoru
import com.valhalla.config.models.ValhallaConfig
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
            ?: Valhalla(context, yapilandirma()).also {
                valhalla = it
                Gunluk.i(ETIKET, "Valhalla açıldı: ${tarYolu.name} (${tarYolu.length() / 1_000_000} MB)")
            }

    /**
     * Valhalla varsayılanı yasak bölgeleri toplam 10 km çevre ve 100 köşe ile sınırlar
     * (hata 167). Yasak bölgeler ve silinen yol tamponları bunu aşar; sınırlar yükseltilir.
     */
    private fun yapilandirma(): ValhallaConfig {
        val c = ValhallaConfigFactory.usingTileExtract(tarYolu.absolutePath)
        val limitler = c.serviceLimits ?: return c
        return c.copy(
            serviceLimits =
                limitler.copy(
                    maxExcludePolygonsLength = 5_000_000,
                    maxExcludePolygonsVertices = 200_000,
                )
        )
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
