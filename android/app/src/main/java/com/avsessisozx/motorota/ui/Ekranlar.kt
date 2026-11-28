package com.avsessisozx.motorota.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.avsessisozx.motorota.BildirimModu
import com.avsessisozx.motorota.BuildConfig
import com.avsessisozx.motorota.MotoRota
import com.avsessisozx.motorota.core.VirajModu
import com.avsessisozx.motorota.etiket
import com.avsessisozx.motorota.rota.BolgeTuru
import com.avsessisozx.motorota.veri.IndirmeDurumu
import com.avsessisozx.motorota.veri.IndirmeServisi
import com.avsessisozx.motorota.veri.VeriYoneticisi

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sayfa(baslik: String, geri: (() -> Unit)?, icerik: @Composable (Modifier) -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(baslik) },
                navigationIcon = {
                    if (geri != null) {
                        IconButton(onClick = geri) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri") }
                    }
                },
            )
        }
    ) { p -> icerik(Modifier.padding(p)) }
}

// ---------------- Veri ----------------

@Composable
fun VeriEkrani(hazir: () -> Unit, geri: (() -> Unit)?) {
    val context = LocalContext.current
    val d by IndirmeServisi.durum.collectAsState()
    var yenile by remember { mutableIntStateOf(0) }
    val paket = remember(yenile, d) { VeriYoneticisi.paket(context) }
    val hazirMi = remember(yenile, d) { VeriYoneticisi.hazirMi(context) }
    LaunchedEffect(d) {
        if (d is IndirmeDurumu.Bitti) {
            MotoRota.uygulama?.motoruSifirla()
            yenile++
        }
    }
    Sayfa("Harita verisi", geri) { m ->
        Column(m.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "MotoRota internetsiz çalışır. Bunun için rota, harita ve arama verisinin bir kez indirilmesi gerekir " +
                    "(Türkiye için birkaç GB). Wi-Fi kullanmanız önerilir. İndirme yarıda kalırsa kaldığı yerden devam eder."
            )
            Text(
                if (paket != null) "Yüklü paket: ${paket.surum} (${paket.tarih})" + if (hazirMi) "" else " — eksik"
                else "Yüklü veri yok.",
                style = MaterialTheme.typography.titleSmall,
            )
            when (val s = d) {
                is IndirmeDurumu.Araniyor -> {
                    Text("Son veri paketi aranıyor…")
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                is IndirmeDurumu.Indiriliyor -> {
                    Text("${s.etiket} · ${s.dosya}")
                    LinearProgressIndicator(
                        progress = { if (s.genelToplam > 0) s.genelIndirilen.toFloat() / s.genelToplam else 0f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("%.0f / %.0f MB".format(s.genelIndirilen / 1e6, s.genelToplam / 1e6))
                }
                is IndirmeDurumu.Dogrulaniyor -> {
                    Text("${s.dosya} doğrulanıyor (sha256)…")
                    LinearProgressIndicator(progress = { s.oran }, modifier = Modifier.fillMaxWidth())
                }
                is IndirmeDurumu.Bitti -> Text("İndirme tamamlandı (${s.etiket}).")
                is IndirmeDurumu.Hata -> Text("Hata: ${s.mesaj}", color = MaterialTheme.colorScheme.error)
                IndirmeDurumu.Bos -> {}
            }
            val calisiyor = d is IndirmeDurumu.Araniyor || d is IndirmeDurumu.Indiriliyor || d is IndirmeDurumu.Dogrulaniyor
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!calisiyor) {
                    Button(onClick = { IndirmeServisi.baslat(context) }, modifier = Modifier.testTag("indir")) {
                        Text(if (paket == null) "İndir" else "Güncelle / tamamla")
                    }
                } else {
                    OutlinedButton(onClick = { IndirmeServisi.durdur(context) }) { Text("Durdur") }
                }
                if (hazirMi && !calisiyor) Button(onClick = hazir) { Text("Haritaya geç") }
            }
            Text("Konum: ${VeriYoneticisi.klasor(context).absolutePath}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

// ---------------- Bölgeler ----------------

@Composable
fun BolgelerEkrani(geri: () -> Unit) {
    val app = MotoRota.uygulama!!
    val liste by app.bolgeler.bolgeler.collectAsState()
    Sayfa("Yasak bölgeler", geri) { m ->
        LazyColumn(m.fillMaxSize().testTag("bolge-listesi")) {
            item {
                Text(
                    "Etkin bölgelere rota hiçbir zaman girmez. Varış bölgedeyse rota oluştururken sorulur.",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            items(liste, key = { it.id }) { b ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(b.ad, style = MaterialTheme.typography.bodyLarge)
                        Text("${b.tur.etiket} · ${b.halka.size} nokta", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = b.etkin, onCheckedChange = { app.bolgeler.etkinlik(b.id, it) })
                    if (b.tur != BolgeTuru.VARSAYILAN) {
                        IconButton(onClick = { app.bolgeler.sil(b.id) }) { Icon(Icons.Filled.Delete, contentDescription = "Sil") }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

// ---------------- Ayarlar ----------------

@Composable
fun AyarlarEkrani(geri: () -> Unit, veriAc: () -> Unit, bolgelerAc: () -> Unit, hataAc: () -> Unit) {
    val context = LocalContext.current
    val app = MotoRota.uygulama!!
    val rota by app.ayarlar.rota.collectAsState()
    val bildirim by app.ayarlar.bildirim.collectAsState()
    val dnd by app.ayarlar.rahatsizEtmeyin.collectAsState()
    var izinYenile by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { izinYenile++ }
    val dndIzni = remember(izinYenile) { app.yolculuk.rahatsizEtmeyinIzniVar() }
    val okumaIzni = remember(izinYenile) { app.yolculuk.bildirimOkumaIzniVar() }

    Sayfa("Ayarlar", geri) { m ->
        Column(m.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Rota", style = MaterialTheme.typography.titleMedium)
            AnahtarSatiri("Otoyoldan kaçın", rota.otoyoldanKacin) { app.ayarlar.rotaKaydet(rota.copy(otoyoldanKacin = it)) }
            AnahtarSatiri("Ücretli yoldan kaçın", rota.ucretlidenKacin) { app.ayarlar.rotaKaydet(rota.copy(ucretlidenKacin = it)) }
            AnahtarSatiri("Ara yolları tercih et", rota.araYolTercih) { app.ayarlar.rotaKaydet(rota.copy(araYolTercih = it)) }
            AnahtarSatiri("Toprak yol kullanılabilir", rota.toprakYol) { app.ayarlar.rotaKaydet(rota.copy(toprakYol = it)) }
            Text("Virajlı yol modu")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VirajModu.entries.forEach { v ->
                    FilterChip(selected = rota.viraj == v, onClick = { app.ayarlar.rotaKaydet(rota.copy(viraj = v)) }, label = { Text(v.etiket()) })
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Yolculuk", style = MaterialTheme.typography.titleMedium)
            AnahtarSatiri("Rahatsız Etmeyin (sadece aramalar)", dnd) { app.ayarlar.rahatsizEtmeyinKaydet(it) }
            if (dnd && !dndIzni) {
                OutlinedButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                }) { Text("Rahatsız Etmeyin izni ver") }
            }
            Text("Yolculukta gelen bildirimler")
            BildirimModu.entries.forEach { b ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = bildirim == b, onClick = {
                        app.ayarlar.bildirimKaydet(b)
                        if (b == BildirimModu.SESLI_OKU && !app.yolculuk.bildirimOkumaIzniVar()) {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }
                    })
                    Text(b.ad)
                }
            }
            if (bildirim == BildirimModu.SESLI_OKU && !okumaIzni) {
                Text("Sesli okuma için bildirim erişimi izni gerekli.", color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
                    Text("Bildirim erişimi ver")
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Diğer", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = veriAc, modifier = Modifier.fillMaxWidth()) { Text("Harita verisi") }
            OutlinedButton(onClick = bolgelerAc, modifier = Modifier.fillMaxWidth()) { Text("Yasak bölgeler") }
            OutlinedButton(onClick = hataAc, modifier = Modifier.fillMaxWidth().testTag("hata-raporu-ac")) { Text("Hata raporu") }
            Text("Sürüm ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_SURUM})", style = MaterialTheme.typography.bodySmall)
            Text("Harita verisi © OpenStreetMap katkıcıları (ODbL)", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun AnahtarSatiri(metin: String, deger: Boolean, degisti: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(metin, Modifier.weight(1f))
        Switch(checked = deger, onCheckedChange = degisti)
    }
}

// ---------------- Hata raporu ----------------

@Composable
fun HataRaporuEkrani(geri: () -> Unit) {
    val context = LocalContext.current
    val metin = remember { HataRaporu.olustur(context) }
    Sayfa("Hata raporu", geri) { m ->
        Column(m.fillMaxSize().padding(12.dp)) {
            Button(onClick = { kopyala(context, metin) }, modifier = Modifier.fillMaxWidth().testTag("kopyala")) {
                Text("Tümünü kopyala")
            }
            Text(
                "Kopyaladıktan sonra Claude'a yapıştırabilirsiniz.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 6.dp),
            )
            SelectionContainer(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Text(metin, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.testTag("rapor-metni"))
            }
        }
    }
}

fun kopyala(context: Context, metin: String) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm.setPrimaryClip(ClipData.newPlainText("MotoRota hata raporu", metin))
    Toast.makeText(context, "Hata raporu kopyalandı", Toast.LENGTH_SHORT).show()
}
