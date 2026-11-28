package com.avsessisozx.motorota.ui

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.avsessisozx.motorota.MotoRota
import com.avsessisozx.motorota.core.Konum
import com.avsessisozx.motorota.harita.HaritaKancasi
import com.avsessisozx.motorota.harita.HaritaStili
import com.avsessisozx.motorota.harita.MotoRotaKatmanlari
import com.stadiamaps.ferrostar.composeui.config.VisualNavigationViewConfig
import com.stadiamaps.ferrostar.composeui.runtime.KeepScreenOnDisposableEffect
import com.stadiamaps.ferrostar.maplibreui.NavigationMapClickResult
import com.stadiamaps.ferrostar.maplibreui.runtime.NavigationCameraMode
import com.stadiamaps.ferrostar.maplibreui.runtime.rememberNavigationMapState
import com.stadiamaps.ferrostar.maplibreui.views.DynamicallyOrientingNavigationView
import androidx.compose.foundation.layout.PaddingValues
import com.stadiamaps.ferrostar.core.boundingBox
import kotlinx.coroutines.flow.first
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.style.BaseStyle
import org.maplibre.spatialk.geojson.Position

@Composable
fun HaritaEkrani(vm: AnaViewModel, menuAc: () -> Unit, bolgelerAc: () -> Unit) {
    val context = LocalContext.current
    val app = MotoRota.uygulama!!
    val durum by vm.durum.collectAsState()
    val ui by vm.navigationUiState.collectAsState()
    val bolgeler by app.bolgeler.bolgeler.collectAsState()
    val stil = remember { HaritaStili.hazirla(context) }
    val haritaDurumu = rememberNavigationMapState()
    val navigasyonda = ui.isNavigating()

    DisposableEffect(haritaDurumu) {
        HaritaKancasi.durum = haritaDurumu
        onDispose { if (HaritaKancasi.durum === haritaDurumu) HaritaKancasi.durum = null }
    }
    LaunchedEffect(Unit) {
        if (vm.konum.value == null) {
            haritaDurumu.cameraMode = NavigationCameraMode.FREE
            haritaDurumu.cameraState.position = CameraPosition(target = Position(28.99, 41.05), zoom = 12.0)
        }
    }
    // İlk konum gelince haritayı kullanıcıya ortala (bir kez).
    LaunchedEffect(Unit) {
        vm.konum.first { it != null }
        if (haritaDurumu.cameraMode == NavigationCameraMode.FREE) haritaDurumu.recenter(isNavigating = false)
    }
    // Rota önizlemesi gelince tüm rotayı ekrana sığdır.
    val onizlemeRota = durum.onizleme?.rota
    LaunchedEffect(onizlemeRota) {
        onizlemeRota?.geometry?.boundingBox()?.let {
            haritaDurumu.showRouteOverview(it, PaddingValues(start = 40.dp, end = 40.dp, top = 140.dp, bottom = 260.dp))
        }
    }
    if (navigasyonda) KeepScreenOnDisposableEffect()

    durum.mesaj?.let { m ->
        LaunchedEffect(m) {
            Toast.makeText(context, m, Toast.LENGTH_LONG).show()
            vm.mesajGosterildi()
        }
    }

    Box(Modifier.fillMaxSize()) {
        DynamicallyOrientingNavigationView(
            modifier = Modifier.fillMaxSize().testTag("harita"),
            baseStyle = BaseStyle.Json(stil),
            navigationMapState = haritaDurumu,
            viewModel = vm,
            config = VisualNavigationViewConfig.Default(),
            views = remember { Bicimler.bilesenler() },
            onTapExit = { vm.stopNavigation() },
            onMapClick = { konum, ekran ->
                if (!navigasyonda &&
                    vm.haritaDokunuldu(Konum(konum.lat, konum.lng), ekran, haritaDurumu.cameraState.projection)
                ) NavigationMapClickResult.Consume
                else NavigationMapClickResult.Pass
            },
            onMapLongClick = { konum, _ ->
                if (!navigasyonda && durum.mod == HaritaModu.NORMAL) {
                    vm.hedefSec(Konum(konum.lat, konum.lng), "Seçilen nokta")
                    NavigationMapClickResult.Consume
                } else NavigationMapClickResult.Pass
            },
        ) { _ ->
            MotoRotaKatmanlari(
                bolgeler = bolgeler,
                cizim = durum.cizim,
                onizleme = durum.onizleme?.rota?.geometry?.map { Konum(it.lat, it.lng) },
                hedef = durum.hedef?.konum,
            )
        }

        if (!navigasyonda) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) {
                AramaCubugu(vm, menuAc)
                Spacer(Modifier.weight(1f))
                AltPanel(vm, durum, bolgelerAc)
            }
        }
    }

    Diyaloglar(vm, durum)
}

@Composable
private fun AramaCubugu(vm: AnaViewModel, menuAc: () -> Unit) {
    var metin by remember { mutableStateOf("") }
    val sonuclar by vm.sonuclar.collectAsState()
    Column {
        Surface(shape = MaterialTheme.shapes.large, tonalElevation = 3.dp, shadowElevation = 3.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = menuAc, modifier = Modifier.testTag("menu")) {
                    Icon(Icons.Filled.Menu, contentDescription = "Menü")
                }
                OutlinedTextField(
                    value = metin,
                    onValueChange = {
                        metin = it
                        vm.ara(it)
                    },
                    modifier = Modifier.weight(1f).testTag("arama"),
                    singleLine = true,
                    placeholder = { Text("Yer, adres, benzinlik ara") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (metin.isNotEmpty()) {
                            IconButton(onClick = {
                                metin = ""
                                vm.aramaTemizle()
                            }) { Icon(Icons.Filled.Clear, contentDescription = "Temizle") }
                        }
                    },
                )
                Spacer(Modifier.width(8.dp))
            }
        }
        if (sonuclar.isNotEmpty()) {
            Card(Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(max = 320.dp)) {
                LazyColumn(Modifier.testTag("sonuclar")) {
                    items(sonuclar) { s ->
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    metin = ""
                                    vm.aramaTemizle()
                                    vm.hedefSec(s.konum, s.ad)
                                }
                                .padding(12.dp)
                        ) {
                            Text(s.ad, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOf(turAdi(s.tur), s.aciklama).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

private fun turAdi(t: String) =
    when (t) {
        "il" -> "İl"
        "ilce" -> "İlçe"
        "mahalle" -> "Mahalle"
        "sokak" -> "Sokak"
        "adres" -> "Adres"
        "benzinlik" -> "Benzinlik"
        "tamirci" -> "Tamirci"
        else -> ""
    }

@Composable
private fun AltPanel(vm: AnaViewModel, durum: EkranDurumu, bolgelerAc: () -> Unit) {
    var adSor by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            when {
                durum.mod == HaritaModu.BOLGE_CIZ -> {
                    Text("Bölge çiz: haritaya dokunarak köşe ekleyin (${durum.cizim.size} nokta)")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.cizimGeriAl() }, enabled = durum.cizim.isNotEmpty()) { Text("Geri al") }
                        OutlinedButton(onClick = { vm.modSec(HaritaModu.NORMAL) }) { Text("İptal") }
                        Button(onClick = { adSor = true }, enabled = durum.cizim.size >= 3) { Text("Bitir") }
                    }
                }
                durum.mod == HaritaModu.YOL_SIL -> {
                    Text("Rotalardan çıkarmak istediğiniz yolun üstüne dokunun.")
                    OutlinedButton(onClick = { vm.modSec(HaritaModu.NORMAL) }) { Text("Bitti") }
                }
                durum.planlaniyor -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Rota hesaplanıyor…")
                    }
                }
                durum.onizleme != null -> {
                    val s = durum.onizleme
                    val dk = s.rota.steps.sumOf { it.duration } / 60
                    Text(durum.hedef?.ad ?: "Hedef", style = MaterialTheme.typography.titleMedium)
                    Text("%.1f km · %.0f dk".format(s.rota.distance / 1000, dk))
                    s.plan.uyari?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (s.izinli) Text("Bu yolculukta yasak bölgeye giriş onaylandı.", color = MaterialTheme.colorScheme.error)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.yolculuguBaslat() }, modifier = Modifier.testTag("basla")) { Text("Başla") }
                        OutlinedButton(onClick = { vm.onizlemeKapat() }) { Text("Kapat") }
                    }
                }
                else -> {
                    Text("Hedef için haritaya uzun basın veya arayın.", style = MaterialTheme.typography.bodySmall)
                    val kucuk = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(onClick = { vm.modSec(HaritaModu.BOLGE_CIZ) }, Modifier.weight(1f), contentPadding = kucuk) {
                            Text("Bölge çiz", maxLines = 1)
                        }
                        FilledTonalButton(onClick = { vm.modSec(HaritaModu.YOL_SIL) }, Modifier.weight(1f), contentPadding = kucuk) {
                            Text("Yol sil", maxLines = 1)
                        }
                        FilledTonalButton(onClick = bolgelerAc, Modifier.weight(1f), contentPadding = kucuk) {
                            Text("Bölgeler", maxLines = 1)
                        }
                    }
                }
            }
        }
    }
    if (adSor) {
        var ad by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adSor = false },
            title = { Text("Bölge adı") },
            text = { OutlinedTextField(value = ad, onValueChange = { ad = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    adSor = false
                    vm.cizimBitir(ad)
                }) { Text("Kaydet") }
            },
            dismissButton = { TextButton(onClick = { adSor = false }) { Text("Vazgeç") } },
        )
    }
}

@Composable
private fun Diyaloglar(vm: AnaViewModel, durum: EkranDurumu) {
    val context = LocalContext.current
    if (durum.yasakSorusu != null) {
        AlertDialog(
            onDismissRequest = { vm.yasakCevabi(false) },
            title = { Text("Yasak bölge") },
            text = { Text(YASAK_SORUSU) },
            confirmButton = { TextButton(onClick = { vm.yasakCevabi(true) }) { Text("Evet") } },
            dismissButton = { TextButton(onClick = { vm.yasakCevabi(false) }) { Text("Hayır") } },
        )
    }
    durum.silinecekYol?.let { y ->
        AlertDialog(
            onDismissRequest = { vm.yolSilCevabi(false) },
            title = { Text("Yolu sil") },
            text = { Text("\"${y.ad}\" rotalardan çıkarılsın mı? (${y.cizgiler.size} parça)") },
            confirmButton = { TextButton(onClick = { vm.yolSilCevabi(true) }) { Text("Evet") } },
            dismissButton = { TextButton(onClick = { vm.yolSilCevabi(false) }) { Text("Hayır") } },
        )
    }
    if (durum.dndIzniGerekli) {
        AlertDialog(
            onDismissRequest = { vm.dndUyarisiKapandi() },
            title = { Text("Rahatsız Etmeyin izni") },
            text = {
                Text(
                    "Yolculukta sadece aramaların gelmesi için MotoRota'ya Rahatsız Etmeyin izni verin. " +
                        "Açılan listede MotoRota'yı bulup izin verin."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.dndUyarisiKapandi()
                    context.startActivity(
                        Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }) { Text("İzin ver") }
            },
            dismissButton = { TextButton(onClick = { vm.dndUyarisiKapandi() }) { Text("Şimdi değil") } },
        )
    }
}

const val YASAK_SORUSU = "Varış yasak bölgede. Yine de girilsin mi?"
