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
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import com.avsessisozx.motorota.veri.PaketTuru
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val yukluTur = remember(yenile, d) { VeriYoneticisi.tur(context) }
    var secim by remember { mutableStateOf(if (paket == null) PaketTuru.ISTANBUL else yukluTur) }
    var silSor by remember { mutableStateOf(false) }
    // Release'teki gerçek boyutlar (internet yoksa yaklaşık değerler gösterilir)
    var boyutlar by remember { mutableStateOf<Map<PaketTuru, Long>>(emptyMap()) }
    LaunchedEffect(Unit) {
        boyutlar =
            withContext(Dispatchers.IO) {
                runCatching {
                        val liste = VeriYoneticisi.surumler()
                        PaketTuru.entries.associateWith { t -> liste.firstOrNull { it.destekler(t) }?.boyut(t) ?: 0L }
                            .filterValues { it > 0 }
                    }
                    .getOrDefault(emptyMap())
            }
    }
    LaunchedEffect(d) {
        if (d is IndirmeDurumu.Bitti) {
            MotoRota.uygulama?.motoruSifirla()
            yenile++
        }
    }
    val calisiyor = d is IndirmeDurumu.Araniyor || d is IndirmeDurumu.Indiriliyor || d is IndirmeDurumu.Dogrulaniyor
    Sayfa("Harita verisi", geri) { m ->
        Column(
            m.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("veri-ekrani"),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Kart(vurgulu = hazirMi) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (hazirMi) Icons.Filled.CheckCircle else Icons.Filled.Info,
                        null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            if (hazirMi) "${yukluTur.ad} yüklü" else if (paket != null) "Paket eksik" else "Harita yüklü değil",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            if (paket != null) "${paket.surum.removePrefix("veri-")} · ${boyutMetni(VeriYoneticisi.yukluBoyut(context))}"
                            else "MotoRota internetsiz çalışır; veriyi bir kez indirin.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            if (!calisiyor) {
                Text("Paket seçin", style = MaterialTheme.typography.titleMedium)
                PaketTuru.entries.forEach { t ->
                    PaketSecenegi(
                        t,
                        secili = secim == t,
                        boyut = boyutlar[t]?.let { boyutMetni(it) } ?: t.yaklasik,
                        aciklama =
                            if (t == PaketTuru.ISTANBUL) "İstanbul ve çevresi. Hızlı iner, telefonda az yer kaplar."
                            else "Bütün Türkiye: harita, rota ve adres arama. Wi-Fi önerilir.",
                        yuklu = hazirMi && yukluTur == t,
                    ) { secim = t }
                }
                val metin =
                    when {
                        hazirMi && secim == yukluTur -> "Güncelle / onar"
                        hazirMi -> "${secim.ad}'ye geç"
                        else -> "İndir"
                    }
                BuyukButon(metin, { IndirmeServisi.baslat(context, secim) }, Modifier.fillMaxWidth().testTag("indir"), Icons.Filled.KeyboardArrowDown)
                if (hazirMi) BuyukButon("Haritaya geç", hazir, Modifier.fillMaxWidth(), Icons.Filled.Place, ButonTuru.IKINCIL)
                if (paket != null) {
                    BuyukButon("Paketi sil", { silSor = true }, Modifier.fillMaxWidth(), Icons.Filled.Delete, ButonTuru.CERCEVE)
                }
            }

            when (val s = d) {
                is IndirmeDurumu.Araniyor -> Kart {
                    Text("Son veri paketi aranıyor…", style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(10.dp))
                }
                is IndirmeDurumu.Indiriliyor -> Kart {
                    val oran = if (s.genelToplam > 0) s.genelIndirilen.toFloat() / s.genelToplam else 0f
                    Text("${s.tur.ad} indiriliyor", style = MaterialTheme.typography.titleMedium)
                    Text("%%%d".format((oran * 100).toInt()), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                    LinearProgressIndicator(progress = { oran }, modifier = Modifier.fillMaxWidth().height(12.dp))
                    Text("${boyutMetni(s.genelIndirilen)} / ${boyutMetni(s.genelToplam)} · ${hizMetni(s.hiz)}")
                    Text(kalanSureMetni(s.kalanSn), style = MaterialTheme.typography.bodyLarge)
                    Text("Ekran kapansa da indirme sürer; yarıda kalırsa kaldığı yerden devam eder.", style = MaterialTheme.typography.bodySmall)
                }
                is IndirmeDurumu.Dogrulaniyor -> Kart {
                    Text("${s.dosya} doğrulanıyor…", style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(progress = { s.oran }, modifier = Modifier.fillMaxWidth().height(12.dp))
                }
                is IndirmeDurumu.Bitti -> Kart(vurgulu = true) { Text("İndirme tamamlandı (${s.etiket.removePrefix("veri-")}).", style = MaterialTheme.typography.titleMedium) }
                is IndirmeDurumu.Hata -> Kart { Text("Hata: ${s.mesaj}", color = MaterialTheme.colorScheme.error) }
                IndirmeDurumu.Bos -> {}
            }
            if (calisiyor) {
                BuyukButon("Durdur", { IndirmeServisi.durdur(context) }, Modifier.fillMaxWidth(), Icons.Filled.Close, ButonTuru.CERCEVE)
            }
        }
    }
    if (silSor) {
        AlertDialog(
            onDismissRequest = { silSor = false },
            title = { Text("Paketi sil") },
            text = { Text("İndirilen harita verisi silinsin mi? Harita tekrar indirilene kadar kullanılamaz.") },
            confirmButton = {
                TextButton(onClick = {
                    silSor = false
                    MotoRota.uygulama?.motoruSifirla()
                    VeriYoneticisi.sil(context)
                    yenile++
                }) { Text("Sil") }
            },
            dismissButton = { TextButton(onClick = { silSor = false }) { Text("Vazgeç") } },
        )
    }
}

@Composable
private fun PaketSecenegi(t: PaketTuru, secili: Boolean, boyut: String, aciklama: String, yuklu: Boolean, sec: () -> Unit) {
    val renk = if (secili) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Card(
        onClick = sec,
        modifier = Modifier.fillMaxWidth().testTag("paket-${t.name.lowercase()}"),
        shape = MaterialTheme.shapes.large,
        border = androidx.compose.foundation.BorderStroke(if (secili) 3.dp else 1.dp, renk),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = secili, onClick = sec)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(t.ad + if (yuklu) " (yüklü)" else "", style = MaterialTheme.typography.titleMedium)
                Text(aciklama, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.width(8.dp))
            Text(boyut, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

fun hizMetni(bps: Double): String =
    when {
        bps <= 0 -> "—"
        bps >= 1e6 -> "%.1f MB/sn".format(bps / 1e6).replace('.', ',')
        else -> "%.0f KB/sn".format(bps / 1e3)
    }

// ---------------- Bölgeler ----------------

@Composable
fun BolgelerEkrani(geri: () -> Unit, yolSilAc: () -> Unit = {}) {
    val app = MotoRota.uygulama!!
    val liste by app.bolgeler.bolgeler.collectAsState()
    Sayfa("Yasak bölgeler", geri) { m ->
        LazyColumn(m.fillMaxSize().testTag("bolge-listesi")) {
            item {
                BuyukButon(
                    "Yol adıyla sil (TEM, D-100…)", yolSilAc,
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("yol-adiyla-sil"),
                    Icons.Filled.Delete, ButonTuru.IKINCIL,
                )
            }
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
fun AyarlarEkrani(geri: () -> Unit, veriAc: () -> Unit, bolgelerAc: () -> Unit, hataAc: () -> Unit, yolSilAc: () -> Unit = {}) {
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
            Text("Görünüm", style = MaterialTheme.typography.titleMedium)
            val tema by app.ayarlar.tema.collectAsState()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.avsessisozx.motorota.Tema.entries.forEach { t ->
                    FilterChip(
                        selected = tema == t,
                        onClick = { app.ayarlar.temaKaydet(t) },
                        label = { Text(t.ad, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(vertical = 10.dp)) },
                        modifier = Modifier.testTag("tema-${t.name.lowercase()}"),
                    )
                }
            }
            if (tema == com.avsessisozx.motorota.Tema.OTOMATIK) {
                Text("Gündüz açık, gece koyu (gün doğumu/batımı konuma göre; konum yoksa 07-19).", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(12.dp))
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
            BuyukButon("Harita verisi", veriAc, Modifier.fillMaxWidth(), Icons.Filled.Place, ButonTuru.IKINCIL)
            BuyukButon("Yol adıyla sil", yolSilAc, Modifier.fillMaxWidth().testTag("ayar-yol-sil"), Icons.Filled.Delete, ButonTuru.IKINCIL)
            BuyukButon("Yasak bölgeler", bolgelerAc, Modifier.fillMaxWidth(), Icons.AutoMirrored.Filled.List, ButonTuru.IKINCIL)
            BuyukButon(
                "Güncellemeleri kontrol et",
                { app.viewModel.elleGuncellemeKontrol() },
                Modifier.fillMaxWidth().testTag("guncelleme-kontrol"),
                Icons.Filled.Refresh,
                ButonTuru.IKINCIL,
            )
            BuyukButon("Hata raporu", hataAc, Modifier.fillMaxWidth().testTag("hata-raporu-ac"), Icons.Filled.Warning, ButonTuru.CERCEVE)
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
