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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.LinearProgressIndicator
import com.avsessisozx.motorota.veri.VeriYoneticisi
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
    val silinenCizgiler by app.silinenYollar.cizgiler.collectAsState()
    val koyu = koyuTemaMi()
    val stil = remember(koyu) { HaritaStili.hazirla(context, koyu) }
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
    val yolOniz = durum.yolOnizleme
    LaunchedEffect(yolOniz) {
        yolOniz?.cizgiler?.flatten()?.map { uniffi.ferrostar.GeographicCoordinate(it.lat, it.lon) }?.boundingBox()?.let {
            haritaDurumu.showRouteOverview(it, PaddingValues(start = 40.dp, end = 40.dp, top = 140.dp, bottom = 300.dp))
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
                silinenYollar = silinenCizgiler,
                yolOnizleme = durum.yolOnizleme?.cizgiler ?: emptyList(),
            )
        }

        if (!navigasyonda) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AramaCubugu(vm, menuAc)
                YeniHaritaKarti(vm)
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
        Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 3.dp, shadowElevation = 6.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
                IconButton(onClick = menuAc, modifier = Modifier.size(60.dp).testTag("menu")) {
                    Icon(Icons.Filled.Menu, contentDescription = "Menü", modifier = Modifier.size(30.dp))
                }
                OutlinedTextField(
                    value = metin,
                    onValueChange = {
                        metin = it
                        vm.ara(it)
                    },
                    modifier = Modifier.weight(1f).testTag("arama"),
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                    textStyle = MaterialTheme.typography.bodyLarge,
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
            Card(Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(max = 360.dp), shape = MaterialTheme.shapes.large) {
                LazyColumn(Modifier.testTag("sonuclar")) {
                    items(sonuclar) { s ->
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    metin = ""
                                    vm.aramaTemizle()
                                    vm.hedefSec(s.konum, s.ad)
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp)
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
    Kart {
        when {
            durum.mod == HaritaModu.BOLGE_CIZ -> {
                Text("Bölge çiz", style = MaterialTheme.typography.titleMedium)
                Text("Haritaya dokunarak köşe ekleyin · ${durum.cizim.size} nokta")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BuyukButon("Geri al", { vm.cizimGeriAl() }, Modifier.weight(1f), Icons.AutoMirrored.Filled.ArrowBack, ButonTuru.CERCEVE, durum.cizim.isNotEmpty())
                    BuyukButon("İptal", { vm.modSec(HaritaModu.NORMAL) }, Modifier.weight(1f), Icons.Filled.Close, ButonTuru.CERCEVE)
                    BuyukButon("Bitir", { adSor = true }, Modifier.weight(1f), Icons.Filled.Check, enabled = durum.cizim.size >= 3)
                }
            }
            durum.mod == HaritaModu.YOL_SIL -> {
                Text("Yol sil", style = MaterialTheme.typography.titleMedium)
                Text("Rotalardan çıkarmak istediğiniz yolun üstüne dokunun.")
                BuyukButon("Bitti", { vm.modSec(HaritaModu.NORMAL) }, Modifier.fillMaxWidth(), Icons.Filled.Check, ButonTuru.IKINCIL)
            }
            durum.yolOnizleme != null -> {
                val o = durum.yolOnizleme
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(o.baslik, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("%.0f km · kırmızı çizgi silinecek".format(o.km), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (o.cizgiler.isEmpty()) Text("Çizgi bulunamadı (veri paketi eski olabilir).", color = MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BuyukButon(
                        if (durum.bogazKontrol) "Kontrol ediliyor…" else "Tamamen sil",
                        { vm.yolOnizlemeSil() }, Modifier.weight(2f).testTag("tamamen-sil"), Icons.Filled.Delete,
                        enabled = !durum.bogazKontrol,
                    )
                    BuyukButon("Vazgeç", { vm.yolOnizlemeKapat() }, Modifier.weight(1f), Icons.Filled.Close, ButonTuru.CERCEVE)
                }
            }
            durum.planlaniyor -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(32.dp))
                    Spacer(Modifier.width(16.dp))
                    Text("Rota hesaplanıyor…", style = MaterialTheme.typography.titleMedium)
                }
            }
            durum.onizleme != null -> {
                val s = durum.onizleme
                val dk = s.rota.steps.sumOf { it.duration } / 60
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Place, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(durum.hedef?.ad ?: "Hedef", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("%.1f km · %.0f dk".format(s.rota.distance / 1000, dk).replace('.', ','), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                s.plan.uyari?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (s.izinli) Text("Bu yolculukta yasak bölgeye giriş onaylandı.", color = MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BuyukButon("Başla", { vm.yolculuguBaslat() }, Modifier.weight(2f).testTag("basla"), Icons.Filled.PlayArrow)
                    BuyukButon("Kapat", { vm.onizlemeKapat() }, Modifier.weight(1f), Icons.Filled.Close, ButonTuru.CERCEVE)
                }
            }
            else -> {
                Text("Hedef için haritaya uzun basın veya arayın.", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BuyukButon("Bölge çiz", { vm.modSec(HaritaModu.BOLGE_CIZ) }, Modifier.weight(1f), Icons.Filled.Edit, ButonTuru.IKINCIL, dikey = true)
                    BuyukButon("Yol sil", { vm.modSec(HaritaModu.YOL_SIL) }, Modifier.weight(1f), Icons.Filled.Delete, ButonTuru.IKINCIL, dikey = true)
                    BuyukButon("Bölgeler", bolgelerAc, Modifier.weight(1f), Icons.AutoMirrored.Filled.List, ButonTuru.IKINCIL, dikey = true)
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
private fun YeniHaritaKarti(vm: AnaViewModel) {
    val yeni by vm.yeniHarita.collectAsState()
    val s = yeni ?: return
    Kart(Modifier.testTag("yeni-harita"), vurgulu = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Yeni harita var", style = MaterialTheme.typography.titleMedium)
                Text("${s.etiket.removePrefix("veri-")} · ${boyutMetni(s.boyut(VeriYoneticisi.tur(LocalContext.current)))}")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BuyukButon("İndir", { vm.yeniHaritaIndir() }, Modifier.weight(1f))
            BuyukButon("Sonra", { vm.yeniHaritaErtele() }, Modifier.weight(1f), tur = ButonTuru.CERCEVE)
        }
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
            text = { Text(if (durum.yolAdiAraniyor) "Yol adı aranıyor…" else "\"${y.ad}\" rotalardan çıkarılsın mı?") },
            confirmButton = { TextButton(onClick = { vm.yolSilCevabi(true) }, enabled = !durum.yolAdiAraniyor) { Text("Evet") } },
            dismissButton = { TextButton(onClick = { vm.yolSilCevabi(false) }) { Text("Hayır") } },
        )
    }
    durum.bogazUyarisi?.let { o ->
        AlertDialog(
            onDismissRequest = { vm.bogazCevabi(false) },
            icon = { Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Boğaz geçişi") },
            text = { Text(BOGAZ_UYARISI + "\n\n(${o.baslik})") },
            confirmButton = { TextButton(onClick = { vm.bogazCevabi(true) }) { Text("Evet, sil") } },
            dismissButton = { TextButton(onClick = { vm.bogazCevabi(false) }) { Text("Hayır") } },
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

@Composable
fun GuncellemeDiyalogu(vm: AnaViewModel) {
    val s by vm.guncelleme.collectAsState()
    val ilerleme by vm.guncellemeIlerleme.collectAsState()
    val surum = s ?: return
    AlertDialog(
        onDismissRequest = { if (ilerleme == null) vm.guncellemeErtele() },
        icon = { Icon(Icons.Filled.Refresh, null) },
        title = { Text("Yeni sürüm: ${surum.etiket.removePrefix("v")}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("MotoRota'nın yeni sürümü hazır (${boyutMetni(surum.boyut)}).")
                if (surum.notlar.isNotBlank()) {
                    Text(surum.notlar.take(500), style = MaterialTheme.typography.bodySmall)
                }
                ilerleme?.let {
                    LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
                    Text("İndiriliyor… %%%d".format((it * 100).toInt()))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.guncellemeyiIndir() }, enabled = ilerleme == null) { Text("Güncelle") }
        },
        dismissButton = { TextButton(onClick = { vm.guncellemeErtele() }, enabled = ilerleme == null) { Text("Sonra") } },
    )
}

const val BOGAZ_UYARISI =
    "Bu silmeyle Boğaz'da motorla geçiş kalmıyor; rotalar çok uzayabilir. Yine de silinsin mi?"

const val YASAK_SORUSU = "Varış yasak bölgede. Yine de girilsin mi?"
