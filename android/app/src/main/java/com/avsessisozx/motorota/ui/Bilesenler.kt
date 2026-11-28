package com.avsessisozx.motorota.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

enum class ButonTuru { BIRINCIL, IKINCIL, CERCEVE }

/** Eldivenle basılabilir büyük buton (en az 60 dp yükseklik). */
@Composable
fun BuyukButon(
    metin: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ikon: ImageVector? = null,
    tur: ButonTuru = ButonTuru.BIRINCIL,
    enabled: Boolean = true,
    dikey: Boolean = false,
) {
    val m = modifier.defaultMinSize(minHeight = if (dikey) 76.dp else 60.dp)
    val pad = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    val icerik: @Composable () -> Unit = {
        if (dikey) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ikon?.let { Icon(it, contentDescription = null, modifier = Modifier.size(28.dp)) }
                Text(metin, style = MaterialTheme.typography.labelLarge, maxLines = 1, textAlign = TextAlign.Center)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ikon?.let {
                    Icon(it, contentDescription = null, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(10.dp))
                }
                Text(metin, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
    when (tur) {
        ButonTuru.BIRINCIL -> Button(onClick, m, enabled, shape = MaterialTheme.shapes.large, contentPadding = pad) { icerik() }
        ButonTuru.IKINCIL ->
            FilledTonalButton(onClick, m, enabled, shape = MaterialTheme.shapes.large, contentPadding = pad) { icerik() }
        ButonTuru.CERCEVE -> OutlinedButton(onClick, m, enabled, shape = MaterialTheme.shapes.large, contentPadding = pad) { icerik() }
    }
}

@Composable
fun Kart(modifier: Modifier = Modifier, vurgulu: Boolean = false, icerik: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors =
            if (vurgulu) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            else CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { icerik() }
    }
}


fun boyutMetni(b: Long): String =
    if (b >= 1_000_000_000) "%.1f GB".format(b / 1e9).replace('.', ',') else "%.0f MB".format(b / 1e6)

fun kalanSureMetni(sn: Long): String =
    when {
        sn < 0 -> "kalan süre hesaplanıyor"
        sn < 60 -> "1 dakikadan az kaldı"
        sn < 3600 -> "yaklaşık ${(sn + 59) / 60} dk kaldı"
        else -> "yaklaşık ${sn / 3600} sa ${(sn % 3600) / 60} dk kaldı"
    }
