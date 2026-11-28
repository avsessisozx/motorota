package com.avsessisozx.motorota.rota

import com.avsessisozx.motorota.Ayarlar
import com.avsessisozx.motorota.Gunluk
import com.avsessisozx.motorota.core.Konum
import com.avsessisozx.motorota.core.PlanHatasi
import com.avsessisozx.motorota.core.RotaMotoru
import com.avsessisozx.motorota.core.RotaPlani
import com.avsessisozx.motorota.core.rotaPlanla
import com.stadiamaps.ferrostar.core.CustomRouteProvider
import uniffi.ferrostar.GeographicCoordinate
import uniffi.ferrostar.Route
import uniffi.ferrostar.Waypoint
import uniffi.ferrostar.WaypointKind
import uniffi.ferrostar.createRouteFromOsrmRoute

data class PlanSonucu(val plan: RotaPlani, val rota: Route, val izinli: Boolean)

/**
 * Rotayı Rust çekirdeğe (rotaPlanla) hesaplatır ve Ferrostar rotasına çevirir.
 * Ferrostar'ın yolda yeniden hesaplaması da [saglayici] üzerinden aynı yoldan geçer.
 */
class RotaPlanlayici(
    private val motor: () -> RotaMotoru,
    private val ayarlar: Ayarlar,
    private val bolgeler: BolgeDeposu,
    private val silinenYollar: SilinenYollar,
) {
    /** Sadece kullanıcı bu yolculuk için uyarıyı onayladıysa true. Yolculuk bitince false. */
    @Volatile var yolculukIzni: Boolean = false

    @Volatile var sonPlanMs: Long = 0
        private set

    @Throws(PlanHatasi::class)
    fun planla(baslangic: Konum, varis: Konum, izin: Boolean): PlanSonucu {
        val t0 = System.currentTimeMillis()
        val bolgeListesi = bolgeler.etkinYasakBolgeler()
        val noktalar = silinenYollar.yasakNoktalar()
        Gunluk.i(
            ETIKET,
            "Rota: ${yuvarla(baslangic)} → ${yuvarla(varis)}, izin=$izin, bölge=${bolgeListesi.size}, yasak nokta=${noktalar.size}",
        )
        val plan =
            try {
                rotaPlanla(motor(), baslangic, varis, ayarlar.rota.value, bolgeListesi, noktalar, izin)
            } catch (e: PlanHatasi) {
                Gunluk.w(ETIKET, "Plan hatası: ${e.javaClass.simpleName} ${e.message}")
                throw e
            }
        val duraklar = plan.araNoktalar.ifEmpty { listOf(baslangic, varis) }
        val waypoints =
            duraklar.mapIndexed { i, k ->
                Waypoint(
                    coordinate = GeographicCoordinate(k.lat, k.lon),
                    kind = if (i == 0 || i == duraklar.lastIndex) WaypointKind.BREAK else WaypointKind.VIA,
                    properties = null,
                )
            }
        val rota = createRouteFromOsrmRoute(plan.osrmRotaJson.toByteArray(Charsets.UTF_8), waypoints, 6u)
        sonPlanMs = System.currentTimeMillis() - t0
        Gunluk.i(
            ETIKET,
            "Rota hazır: %.1f km, yasak içinde %d m, viraj %.0f, %d ms%s".format(
                rota.distance / 1000, plan.yasakIcindeM.toInt(), plan.virajPuani, sonPlanMs,
                plan.uyari?.let { ", uyarı: $it" } ?: "",
            ),
        )
        return PlanSonucu(plan, rota, izin)
    }

    /**
     * Boğaz geçişi denemesi: Bakırköy → Kadıköy rotası mevcut + [ekNoktalar] yasak noktalarla.
     * Rota uzunluğu (m) ya da rota yoksa null.
     */
    @Volatile var sonGecis: String = ""
        private set

    /** Sadece testler için: Boğaz denemesinin sonucunu (ek nokta sayısına göre) taklit eder. */
    @Volatile var bogazTestKancasi: ((Int) -> Double?)? = null

    fun bogazDene(ekNoktalar: List<com.avsessisozx.motorota.core.YasakNokta>): Double? {
        bogazTestKancasi?.let { return it(ekNoktalar.size) }
        val t0 = System.currentTimeMillis()
        val noktalar = silinenYollar.yasakNoktalar() + ekNoktalar
        val sonuc =
            try {
                val p = rotaPlanla(motor(), BAKIRKOY, KADIKOY, ayarlar.rota.value, bolgeler.etkinYasakBolgeler(), noktalar, false)
                val j = org.json.JSONObject(p.osrmRotaJson)
                // Teşhis: geçiş nereden (feribot / köprü adları)
                val gecisler = mutableSetOf<String>()
                val bacaklar = j.optJSONArray("legs")
                for (i in 0 until (bacaklar?.length() ?: 0)) {
                    val adimlar = bacaklar!!.getJSONObject(i).optJSONArray("steps") ?: continue
                    for (k in 0 until adimlar.length()) {
                        val a = adimlar.getJSONObject(k)
                        val ad = a.optString("name")
                        if (a.optString("mode") == "ferry") gecisler += "feribot: $ad"
                        else if (ad.contains("Köprü", true) || ad.contains("Tünel", true) || ad.contains("TEM") || ad.startsWith("O-")) gecisler += ad
                    }
                }
                sonGecis = gecisler.joinToString(", ")
                j.optDouble("distance", Double.NaN).takeIf { !it.isNaN() }
            } catch (e: PlanHatasi) {
                Gunluk.w(ETIKET, "Boğaz denemesi: rota yok (${e.javaClass.simpleName})")
                null
            }
        Gunluk.i(ETIKET, "Boğaz denemesi: ${sonuc?.let { "%.1f km".format(it / 1000) } ?: "rota yok"}, ${noktalar.size} nokta, ${System.currentTimeMillis() - t0} ms, geçiş: $sonGecis")
        return sonuc
    }

    val saglayici = CustomRouteProvider { konum, waypoints ->
        val varis = waypoints.lastOrNull()?.coordinate ?: return@CustomRouteProvider emptyList()
        val s =
            planla(
                Konum(konum.coordinates.lat, konum.coordinates.lng),
                Konum(varis.lat, varis.lng),
                yolculukIzni,
            )
        listOf(s.rota)
    }

    companion object {
        private const val ETIKET = "Rota"
        val BAKIRKOY = Konum(40.98, 28.87)
        val KADIKOY = Konum(40.99, 29.03)
        const val BOGAZ_SINIRI_M = 100_000.0

        fun yuvarla(k: Konum) = "%.3f,%.3f".format(java.util.Locale.US, k.lat, k.lon)
    }
}
