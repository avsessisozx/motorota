package com.avsessisozx.motorota.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.avsessisozx.motorota.MotoRota
import com.avsessisozx.motorota.core.SilinebilirYol

/** "Yol adıyla sil": TEM, D-100, Kuzey Marmara… ara, seç, haritada önizle, tamamen sil. */
@Composable
fun YolSilEkrani(vm: AnaViewModel, geri: () -> Unit, haritayaGit: () -> Unit) {
    val app = MotoRota.uygulama!!
    var metin by remember { mutableStateOf("") }
    val sonuclar by vm.yolSonuclari.collectAsState()
    val silinenler by app.silinenYollar.liste.collectAsState()
    // Aynı numara (ad) art arda gelir: gruplanır
    val gruplar = remember(sonuclar) { sonuclar.groupBy { it.ad }.toList() }

    fun sec(yollar: List<SilinebilirYol>, baslik: String) {
        vm.yolOnizle(yollar, baslik)
        haritayaGit()
    }

    Sayfa("Yol adıyla sil", geri) { m ->
        Column(m.fillMaxSize().padding(horizontal = 12.dp)) {
            OutlinedTextField(
                value = metin,
                onValueChange = {
                    metin = it
                    vm.yolAra(it)
                },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("yol-arama"),
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                textStyle = MaterialTheme.typography.bodyLarge,
                placeholder = { Text("TEM, D-100, Kuzey Marmara…") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (metin.isNotEmpty()) IconButton(onClick = { metin = ""; vm.yolAra("") }) { Icon(Icons.Filled.Clear, "Temizle") }
                },
            )
            LazyColumn(Modifier.weight(1f).testTag("yol-listesi"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (metin.isNotBlank()) {
                    if (sonuclar.isEmpty()) item { Text("Sonuç yok.", Modifier.padding(16.dp)) }
                    items(gruplar, key = { it.first }) { (ad, yollar) ->
                        Kart {
                            Text(ad, style = MaterialTheme.typography.titleMedium)
                            if (yollar.size > 1) {
                                Satir(
                                    "Tüm Türkiye", "${yollar.size} il · %.0f km".format(yollar.sumOf { it.uzunlukKm }),
                                    Modifier.testTag("yol-tumu"), vurgulu = true,
                                ) { sec(yollar, "$ad · Tüm Türkiye") }
                                HorizontalDivider()
                            }
                            yollar.forEach { y ->
                                Satir(y.il, "%.0f km".format(y.uzunlukKm), Modifier.testTag("yol-sonuc")) { sec(listOf(y), "$ad · ${y.il}") }
                            }
                        }
                    }
                } else {
                    item {
                        Text(
                            "Silinen yollara rota hiç girmez. Alt/üst geçitler ve yan yollar açık kalır.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                    item { Text("Silinen yollar", style = MaterialTheme.typography.titleMedium) }
                    if (silinenler.isEmpty()) item { Text("Henüz yok. Yukarıdan arayın.", style = MaterialTheme.typography.bodyMedium) }
                    items(silinenler, key = { it.anahtar + "|" + it.il }) { y ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("silinen-yol"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(y.ad, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "${y.il} · %.0f km".format(y.uzunlukKm) + if (y.id < 0) " · yeni veride bulunamadı" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Switch(checked = y.etkin, onCheckedChange = { vm.silinenYolEtkinlik(y, it) }, modifier = Modifier.testTag("silinen-anahtar"))
                            IconButton(onClick = { vm.silinenYolSil(y) }, modifier = Modifier.size(56.dp)) {
                                Icon(Icons.Filled.Delete, "Listeden çıkar")
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun Satir(sol: String, sag: String, modifier: Modifier, vurgulu: Boolean = false, tikla: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = tikla).padding(vertical = 14.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            sol,
            Modifier.weight(1f),
            style = if (vurgulu) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyLarge,
            color = if (vurgulu) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(8.dp))
        Text(sag, style = MaterialTheme.typography.bodyMedium)
    }
}
