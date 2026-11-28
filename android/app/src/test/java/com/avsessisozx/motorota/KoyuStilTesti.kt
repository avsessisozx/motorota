package com.avsessisozx.motorota

import com.avsessisozx.motorota.harita.KoyuStil
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KoyuStilTesti {
    private val stilDosyasi = File("../../veri/stil/stil.json")

    @Test
    fun koyuStilGecerliVeKatmanlarKorunuyor() {
        if (!stilDosyasi.exists()) return
        val acik = JSONObject(stilDosyasi.readText())
        val koyu = JSONObject(KoyuStil.uret(stilDosyasi.readText()))
        val a = acik.getJSONArray("layers")
        val k = koyu.getJSONArray("layers")
        assertEquals(a.length(), k.length())
        for (i in 0 until k.length()) {
            val ka = a.getJSONObject(i)
            val kk = k.getJSONObject(i)
            // Boya dışındaki her şey (filtre, düzen, kaynak) aynı kalmalı
            for (alan in listOf("filter", "layout", "source", "source-layer", "type", "minzoom", "maxzoom")) {
                assertEquals("${ka.optString("id")} $alan", ka.opt(alan)?.toString(), kk.opt(alan)?.toString())
            }
            if (kk.optString("source-layer") == "transportation" && kk.optString("type") == "line") {
                println("${kk.getString("id")}: ${kk.getJSONObject("paint").opt("line-color")}")
            }
        }
        assertTrue(KoyuStil.renk("hsl(30, 100%, 50%)") != null)
    }
}
