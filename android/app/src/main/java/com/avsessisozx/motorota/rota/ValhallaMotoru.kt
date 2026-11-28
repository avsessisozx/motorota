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
                    // 0.3.0: adıyla silinen yolların noktaları exclude_locations olarak gider
                    maxExcludeLocations = 250_000,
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

    /**
     * Çizginin sokak adını Valhalla trace_attributes ile bulur (en çok geçen ad). Bulunamazsa null.
     * Önce motosiklet, olmazsa yaya profiliyle eşler (yaya yolları/meydanlar için).
     */
    @Synchronized
    fun yolAdi(cizgi: List<com.avsessisozx.motorota.core.Konum>): String? {
        if (cizgi.size < 2) return null
        val sekil = org.json.JSONArray()
        cizgi.forEach { sekil.put(org.json.JSONObject().put("lat", it.lat).put("lon", it.lon)) }
        for (profil in listOf("motorcycle", "pedestrian")) {
            val istek =
                org.json.JSONObject()
                    .put("shape", sekil)
                    .put("costing", profil)
                    .put("shape_match", "map_snap")
                    .put("trace_options", org.json.JSONObject().put("search_radius", 25))
                    .put(
                        "filters",
                        org.json.JSONObject()
                            .put("attributes", org.json.JSONArray().put("edge.names").put("edge.length"))
                            .put("action", "include"),
                    )
            try {
                val cevap = org.json.JSONObject(motor().traceAttributesRaw(istek.toString()))
                val kenarlar = cevap.optJSONArray("edges") ?: continue
                val sayac = HashMap<String, Double>()
                for (i in 0 until kenarlar.length()) {
                    val k = kenarlar.getJSONObject(i)
                    val adlar = k.optJSONArray("names") ?: continue
                    val uzunluk = k.optDouble("length", 0.01)
                    for (j in 0 until adlar.length()) sayac.merge(adlar.getString(j), uzunluk, Double::plus)
                }
                sayac.maxByOrNull { it.value }?.key?.let {
                    Gunluk.i(ETIKET, "Yol adı ($profil): $it")
                    return it
                }
            } catch (e: Exception) {
                Gunluk.w(ETIKET, "trace_attributes ($profil) başarısız: ${e.message}")
            }
        }
        return null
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
