package com.avsessisozx.motorota.harita

import org.json.JSONArray
import org.json.JSONObject

/**
 * Açık MapLibre stilinden koyu (gece) stil üretir: zemin ve alanlar koyulaşır, yollar
 * turuncu tonlarında kalır, yazılar açık renk olur. veri/stil/stil-koyu.json yoksa kullanılır.
 */
object KoyuStil {
    fun uret(stilJson: String): String {
        val stil = JSONObject(stilJson)
        val katmanlar = stil.getJSONArray("layers")
        for (i in 0 until katmanlar.length()) {
            val k = katmanlar.getJSONObject(i)
            val tur = k.optString("type")
            val kaynakKatman = k.optString("source-layer")
            val boya = k.optJSONObject("paint") ?: continue
            val anahtarlar = boya.keys().asSequence().toList()
            for (a in anahtarlar) {
                if (!a.endsWith("color")) continue
                val donustur: (FloatArray) -> FloatArray =
                    when {
                        tur == "background" -> { _ -> floatArrayOf(215f, 0.10f, 0.09f) }
                        tur == "symbol" && a == "text-color" -> { h -> floatArrayOf(h[0], h[1] * 0.4f, 0.86f) }
                        tur == "symbol" && a.contains("halo") -> { _ -> floatArrayOf(215f, 0.12f, 0.08f) }
                        tur == "symbol" -> { h -> floatArrayOf(h[0], h[1], 0.75f) }
                        kaynakKatman == "water" || kaynakKatman == "waterway" -> { _ -> floatArrayOf(210f, 0.35f, 0.17f) }
                        kaynakKatman == "transportation" && tur == "line" -> { h ->
                            if (h[1] < 0.15f) floatArrayOf(h[0], h[1], 0.30f + h[2] * 0.12f) // sokaklar gri
                            else floatArrayOf(if (h[0] in 20f..70f) h[0] - 8f else h[0], minOf(1f, h[1] * 1.05f), 0.38f + h[2] * 0.12f)
                        }
                        tur == "fill-extrusion" || kaynakKatman == "building" -> { _ -> floatArrayOf(215f, 0.06f, 0.16f) }
                        tur == "fill" -> { h -> floatArrayOf(h[0], h[1] * 0.35f, 0.11f + h[2] * 0.06f) }
                        else -> { h -> floatArrayOf(h[0], h[1] * 0.5f, 0.25f + h[2] * 0.2f) }
                    }
                boya.put(a, degistir(boya.get(a), donustur))
            }
        }
        stil.put("name", stil.optString("name", "MotoRota") + " (koyu)")
        return stil.toString()
    }

    private fun degistir(deger: Any, f: (FloatArray) -> FloatArray): Any =
        when (deger) {
            is String -> renk(deger)?.let { yaz(f(it.first), it.second) } ?: deger
            is JSONArray -> JSONArray().also { y -> for (i in 0 until deger.length()) y.put(degistir(deger.get(i), f)) }
            is JSONObject -> {
                // eski "stops" biçimi
                val stops = deger.optJSONArray("stops")
                if (stops != null) deger.put("stops", degistir(stops, f))
                deger
            }
            else -> deger
        }

    /** Renk metnini HSL + alfa olarak çözer (#rgb, #rrggbb, rgb(), rgba(), hsl(), hsla()). */
    fun renk(s: String): Pair<FloatArray, Float>? {
        val t = s.trim().lowercase()
        try {
            if (t.startsWith("#")) {
                val h = t.substring(1)
                val tam = if (h.length == 3) h.map { "$it$it" }.joinToString("") else h.take(6)
                if (tam.length != 6) return null
                val r = tam.substring(0, 2).toInt(16) / 255f
                val g = tam.substring(2, 4).toInt(16) / 255f
                val b = tam.substring(4, 6).toInt(16) / 255f
                return rgbdenHsl(r, g, b) to 1f
            }
            val ic = t.substringAfter("(", "").substringBefore(")", "")
            if (ic.isEmpty()) return null
            val p = ic.split(",").map { it.trim() }
            if (t.startsWith("rgb")) {
                val a = if (p.size > 3) p[3].toFloat() else 1f
                return rgbdenHsl(p[0].toFloat() / 255f, p[1].toFloat() / 255f, p[2].toFloat() / 255f) to a
            }
            if (t.startsWith("hsl")) {
                val a = if (p.size > 3) p[3].toFloat() else 1f
                return floatArrayOf(p[0].toFloat(), p[1].removeSuffix("%").toFloat() / 100f, p[2].removeSuffix("%").toFloat() / 100f) to a
            }
        } catch (_: Exception) {
        }
        return null
    }

    private fun rgbdenHsl(r: Float, g: Float, b: Float): FloatArray {
        val mx = maxOf(r, g, b)
        val mn = minOf(r, g, b)
        val l = (mx + mn) / 2
        if (mx == mn) return floatArrayOf(0f, 0f, l)
        val d = mx - mn
        val s = if (l > 0.5f) d / (2 - mx - mn) else d / (mx + mn)
        val h =
            when (mx) {
                r -> ((g - b) / d + (if (g < b) 6 else 0))
                g -> ((b - r) / d + 2)
                else -> ((r - g) / d + 4)
            } * 60
        return floatArrayOf(h, s, l)
    }

    private fun yaz(hsl: FloatArray, a: Float): String {
        val h = ((hsl[0] % 360) + 360) % 360
        val s = hsl[1].coerceIn(0f, 1f) * 100
        val l = hsl[2].coerceIn(0f, 1f) * 100
        return if (a >= 0.999f) "hsl(%.0f, %.0f%%, %.0f%%)".format(java.util.Locale.US, h, s, l)
        else "hsla(%.0f, %.0f%%, %.0f%%, %.2f)".format(java.util.Locale.US, h, s, l, a)
    }
}
