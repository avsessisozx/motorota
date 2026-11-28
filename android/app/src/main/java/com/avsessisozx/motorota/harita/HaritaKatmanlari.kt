package com.avsessisozx.motorota.harita

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.avsessisozx.motorota.core.Konum
import com.avsessisozx.motorota.rota.Bolge
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.layers.CircleLayer
import org.maplibre.compose.layers.FillLayer
import org.maplibre.compose.layers.LineLayer
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.rememberGeoJsonSource
import org.maplibre.compose.util.MaplibreComposable

private fun konumDizisi(h: List<Konum>) = JSONArray().also { a -> h.forEach { a.put(JSONArray().put(it.lon).put(it.lat)) } }

private fun koleksiyon(ozellikler: List<JSONObject>) =
    JSONObject().put("type", "FeatureCollection").put("features", JSONArray(ozellikler)).toString()

private fun ozellik(geometri: JSONObject) =
    JSONObject().put("type", "Feature").put("properties", JSONObject()).put("geometry", geometri)

fun bolgelerGeoJson(bolgeler: List<Bolge>): String =
    koleksiyon(
        bolgeler.filter { it.etkin && it.halka.size >= 3 }.map { b ->
            val halka = b.halka + b.halka.first()
            ozellik(JSONObject().put("type", "Polygon").put("coordinates", JSONArray().put(konumDizisi(halka))))
        }
    )

fun cizgiGeoJson(noktalar: List<Konum>): String =
    koleksiyon(
        if (noktalar.size >= 2) listOf(ozellik(JSONObject().put("type", "LineString").put("coordinates", konumDizisi(noktalar))))
        else emptyList()
    )

fun cizgilerGeoJson(cizgiler: List<List<Konum>>): String =
    koleksiyon(
        cizgiler.filter { it.size >= 2 }.map { ozellik(JSONObject().put("type", "LineString").put("coordinates", konumDizisi(it))) }
    )

fun noktalarGeoJson(noktalar: List<Konum>): String =
    koleksiyon(
        noktalar.map { ozellik(JSONObject().put("type", "Point").put("coordinates", JSONArray().put(it.lon).put(it.lat))) }
    )

/** Yasak bölgeler (kırmızı), çizim önizlemesi, rota önizlemesi ve hedef işareti. */
@Composable
@MaplibreComposable
fun MotoRotaKatmanlari(
    bolgeler: List<Bolge>,
    cizim: List<Konum>,
    onizleme: List<Konum>?,
    hedef: Konum?,
    silinenYollar: List<List<Konum>> = emptyList(),
    yolOnizleme: List<List<Konum>> = emptyList(),
) {
    // Adıyla silinen yollar: soluk kırmızı; silme önizlemesi: koyu kırmızı kalın
    val silinenKaynak = rememberGeoJsonSource(GeoJsonData.JsonString(cizgilerGeoJson(silinenYollar)))
    LineLayer(id = "mr-silinen-yol", source = silinenKaynak, color = const(Color(0xFFE53935)), opacity = const(0.45f), width = const(5.dp))
    val yolOnizKaynak = rememberGeoJsonSource(GeoJsonData.JsonString(cizgilerGeoJson(yolOnizleme)))
    LineLayer(id = "mr-yol-onizleme-kenar", source = yolOnizKaynak, color = const(Color.White), width = const(10.dp))
    LineLayer(id = "mr-yol-onizleme", source = yolOnizKaynak, color = const(Color(0xFFD50000)), width = const(6.dp))

    val bolgeKaynagi = rememberGeoJsonSource(GeoJsonData.JsonString(bolgelerGeoJson(bolgeler)))
    FillLayer(id = "mr-bolge-dolgu", source = bolgeKaynagi, color = const(Color(0xFFD32F2F)), opacity = const(0.22f))
    LineLayer(id = "mr-bolge-cizgi", source = bolgeKaynagi, color = const(Color(0xFFB71C1C)), width = const(2.dp))

    val rotaKaynagi = rememberGeoJsonSource(GeoJsonData.JsonString(cizgiGeoJson(onizleme ?: emptyList())))
    LineLayer(id = "mr-onizleme-kenar", source = rotaKaynagi, color = const(Color.White), width = const(9.dp))
    LineLayer(id = "mr-onizleme", source = rotaKaynagi, color = const(Color(0xFF1565C0)), width = const(5.dp))

    val cizimHalka = if (cizim.size >= 3) cizim + cizim.first() else cizim
    val cizimKaynagi = rememberGeoJsonSource(GeoJsonData.JsonString(cizgiGeoJson(cizimHalka)))
    LineLayer(id = "mr-cizim", source = cizimKaynagi, color = const(Color(0xFFFF6F00)), width = const(3.dp))
    val cizimNoktalari = rememberGeoJsonSource(GeoJsonData.JsonString(noktalarGeoJson(cizim)))
    CircleLayer(
        id = "mr-cizim-nokta", source = cizimNoktalari, color = const(Color(0xFFFF6F00)), radius = const(6.dp),
        strokeColor = const(Color.White), strokeWidth = const(2.dp),
    )

    val hedefKaynagi = rememberGeoJsonSource(GeoJsonData.JsonString(noktalarGeoJson(listOfNotNull(hedef))))
    CircleLayer(
        id = "mr-hedef", source = hedefKaynagi, color = const(Color(0xFFD50000)), radius = const(9.dp),
        strokeColor = const(Color.White), strokeWidth = const(2.dp),
    )
}
