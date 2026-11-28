package com.avsessisozx.motorota.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.avsessisozx.motorota.MotoRota
import com.avsessisozx.motorota.Tema
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

val Turuncu = Color(0xFFFF6D00)
val TuruncuKoyu = Color(0xFFE65100)

private val Acik =
    lightColorScheme(
        primary = Color(0xFFE65100),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFDCC6),
        onPrimaryContainer = Color(0xFF331200),
        secondary = Color(0xFF37474F),
        secondaryContainer = Color(0xFFDDE3EA),
        onSecondaryContainer = Color(0xFF1C262B),
        tertiary = Color(0xFF1565C0),
        background = Color(0xFFF7F5F2),
        surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFEEE9E4),
        surfaceContainer = Color(0xFFF6F1EC),
        surfaceContainerHigh = Color(0xFFF1EBE5),
        error = Color(0xFFC62828),
    )

private val Koyu =
    darkColorScheme(
        primary = Turuncu,
        onPrimary = Color(0xFF1A0A00),
        primaryContainer = Color(0xFF5A2600),
        onPrimaryContainer = Color(0xFFFFDCC6),
        secondary = Color(0xFFB0BEC5),
        secondaryContainer = Color(0xFF2C3338),
        onSecondaryContainer = Color(0xFFE3E8EC),
        tertiary = Color(0xFF64B5F6),
        background = Color(0xFF111316),
        surface = Color(0xFF1A1D21),
        surfaceVariant = Color(0xFF2A2E33),
        surfaceContainer = Color(0xFF1E2125),
        surfaceContainerHigh = Color(0xFF262A2F),
        onSurface = Color(0xFFECEDEE),
        error = Color(0xFFFF6E6E),
    )

private val Yazi =
    Typography(
        titleLarge = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold),
        titleMedium = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
        titleSmall = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = TextStyle(fontSize = 17.sp),
        bodyMedium = TextStyle(fontSize = 15.sp),
        labelLarge = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    )

private val Kose =
    Shapes(
        small = RoundedCornerShape(10.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(22.dp),
        extraLarge = RoundedCornerShape(28.dp),
    )

/** Gün doğumu ve batımı (yerel saat, dakika). NOAA yaklaşık formülü; kutup durumunda null. */
fun gunesSaatleri(lat: Double, lon: Double, takvim: Calendar = Calendar.getInstance()): Pair<Int, Int>? {
    val gun = takvim.get(Calendar.DAY_OF_YEAR)
    val g = 2 * Math.PI / 365.0 * (gun - 1)
    val denklem = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
    val egim = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) -
        0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
    val r = Math.toRadians(lat)
    val x = cos(Math.toRadians(90.833)) / (cos(r) * cos(egim)) - Math.tan(r) * Math.tan(egim)
    if (x < -1 || x > 1) return null
    val ha = Math.toDegrees(acos(x))
    val ofset = TimeZone.getDefault().getOffset(takvim.timeInMillis) / 60000.0
    val dogus = 720 - 4 * (lon + ha) - denklem + ofset
    val batis = 720 - 4 * (lon - ha) - denklem + ofset
    return dogus.toInt() to batis.toInt()
}

fun geceMi(konum: Pair<Double, Double>?, takvim: Calendar = Calendar.getInstance()): Boolean {
    val dk = takvim.get(Calendar.HOUR_OF_DAY) * 60 + takvim.get(Calendar.MINUTE)
    val saatler = konum?.let { gunesSaatleri(it.first, it.second, takvim) } ?: (7 * 60 to 19 * 60)
    return dk < saatler.first || dk >= saatler.second
}


/** Seçilen temaya göre koyu mu? Otomatikte dakikada bir yeniden değerlendirilir. */
@Composable
fun koyuTemaMi(): Boolean {
    val app = MotoRota.uygulama ?: return isSystemInDarkTheme()
    val tema by app.ayarlar.tema.collectAsState()
    var tik by remember { mutableLongStateOf(0L) }
    LaunchedEffect(tema) {
        while (tema == Tema.OTOMATIK) {
            delay(60_000)
            tik++
        }
    }
    return when (tema) {
        Tema.ACIK -> false
        Tema.KOYU -> true
        Tema.OTOMATIK -> remember(tik, tema) { geceMi(app.ayarlar.sonKonum) }
    }
}

@Composable
fun MotoRotaTemasi(koyu: Boolean, icerik: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (koyu) Koyu else Acik, typography = Yazi, shapes = Kose, content = icerik)
}
