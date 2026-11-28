package com.avsessisozx.motorota

import android.content.Context
import com.avsessisozx.motorota.core.RotaAyarlari
import com.avsessisozx.motorota.core.VirajModu
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class BildirimModu(val ad: String) {
    GIZLE("Gizle"),
    SESLI_OKU("Sesli oku"),
}

/** Kalıcı kullanıcı ayarları (SharedPreferences). */
class Ayarlar(context: Context) {
    private val prefs = context.getSharedPreferences("ayarlar", Context.MODE_PRIVATE)

    private val _rota = MutableStateFlow(rotaOku())
    val rota: StateFlow<RotaAyarlari> = _rota.asStateFlow()

    private val _bildirim =
        MutableStateFlow(
            runCatching { BildirimModu.valueOf(prefs.getString("bildirim", null) ?: "") }
                .getOrDefault(BildirimModu.GIZLE)
        )
    val bildirim: StateFlow<BildirimModu> = _bildirim.asStateFlow()

    private val _rahatsizEtmeyin = MutableStateFlow(prefs.getBoolean("rahatsiz_etmeyin", true))
    val rahatsizEtmeyin: StateFlow<Boolean> = _rahatsizEtmeyin.asStateFlow()

    private fun rotaOku() =
        RotaAyarlari(
            otoyoldanKacin = prefs.getBoolean("otoyoldan_kacin", false),
            ucretlidenKacin = prefs.getBoolean("ucretliden_kacin", false),
            araYolTercih = prefs.getBoolean("ara_yol_tercih", false),
            toprakYol = prefs.getBoolean("toprak_yol", false),
            viraj =
                runCatching { VirajModu.valueOf(prefs.getString("viraj", null) ?: "") }
                    .getOrDefault(VirajModu.KAPALI),
        )

    fun rotaKaydet(a: RotaAyarlari) {
        prefs
            .edit()
            .putBoolean("otoyoldan_kacin", a.otoyoldanKacin)
            .putBoolean("ucretliden_kacin", a.ucretlidenKacin)
            .putBoolean("ara_yol_tercih", a.araYolTercih)
            .putBoolean("toprak_yol", a.toprakYol)
            .putString("viraj", a.viraj.name)
            .apply()
        _rota.value = a.copy()
    }

    fun bildirimKaydet(m: BildirimModu) {
        prefs.edit().putString("bildirim", m.name).apply()
        _bildirim.value = m
    }

    fun rahatsizEtmeyinKaydet(acik: Boolean) {
        prefs.edit().putBoolean("rahatsiz_etmeyin", acik).apply()
        _rahatsizEtmeyin.value = acik
    }
}

fun VirajModu.etiket(): String =
    when (this) {
        VirajModu.KAPALI -> "Kapalı"
        VirajModu.HAFIF -> "Hafif"
        VirajModu.COK -> "Çok"
    }
