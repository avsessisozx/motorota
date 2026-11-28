package com.avsessisozx.motorota

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.avsessisozx.motorota.ui.GuncellemeDiyalogu
import com.avsessisozx.motorota.ui.MotoRotaTemasi
import com.avsessisozx.motorota.ui.koyuTemaMi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.core.content.ContextCompat
import com.avsessisozx.motorota.ui.AyarlarEkrani
import com.avsessisozx.motorota.ui.BolgelerEkrani
import com.avsessisozx.motorota.ui.HaritaEkrani
import com.avsessisozx.motorota.ui.HataRaporuEkrani
import com.avsessisozx.motorota.ui.VeriEkrani
import com.avsessisozx.motorota.veri.VeriYoneticisi

enum class Ekran { HARITA, VERI, BOLGELER, AYARLAR, HATA, YOL_SIL }

class MainActivity : ComponentActivity() {
    /** Testler ekranı doğrudan değiştirebilsin diye. */
    var ekranDegistir: ((Ekran) -> Unit)? = null

    private val izinIstegi =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { sonuc ->
            if (sonuc[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
                MotoRota.uygulama?.viewModel?.konumIzniVerildi()
            } else {
                Gunluk.w("Izin", "Hassas konum izni verilmedi")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as MotoRota
        izinleriIste()
        app.viewModel.denetimleriYap()
        setContent {
            val koyu = koyuTemaMi()
            MotoRotaTemasi(koyu) {
                // testTag'ler UiAutomator'a kaynak kimliği olarak görünsün (emülatör testleri).
                Surface(Modifier.semantics { testTagsAsResourceId = true }) {
                    var ekran by rememberSaveable {
                        mutableStateOf(if (VeriYoneticisi.hazirMi(this)) Ekran.HARITA else Ekran.VERI)
                    }
                    ekranDegistir = { ekran = it }
                    BackHandler(enabled = ekran != Ekran.HARITA && ekran != Ekran.VERI) { ekran = Ekran.HARITA }
                    when (ekran) {
                        Ekran.HARITA ->
                            HaritaEkrani(app.viewModel, menuAc = { ekran = Ekran.AYARLAR }, bolgelerAc = { ekran = Ekran.BOLGELER })
                        Ekran.VERI ->
                            VeriEkrani(
                                hazir = { ekran = Ekran.HARITA },
                                geri = if (VeriYoneticisi.hazirMi(this)) ({ ekran = Ekran.HARITA }) else null,
                            )
                        Ekran.BOLGELER -> BolgelerEkrani(geri = { ekran = Ekran.HARITA }, yolSilAc = { ekran = Ekran.YOL_SIL })
                        Ekran.YOL_SIL ->
                            com.avsessisozx.motorota.ui.YolSilEkrani(app.viewModel, geri = { ekran = Ekran.HARITA }, haritayaGit = { ekran = Ekran.HARITA })
                        Ekran.AYARLAR ->
                            AyarlarEkrani(
                                geri = { ekran = Ekran.HARITA },
                                veriAc = { ekran = Ekran.VERI },
                                bolgelerAc = { ekran = Ekran.BOLGELER },
                                hataAc = { ekran = Ekran.HATA },
                                yolSilAc = { ekran = Ekran.YOL_SIL },
                            )
                        Ekran.HATA -> HataRaporuEkrani(geri = { ekran = Ekran.AYARLAR })
                    }
                    GuncellemeDiyalogu(app.viewModel)
                    // Ayarlar'dan elle kontrol mesajları (harita ekranı dışında da görünsün)
                    val d by app.viewModel.durum.collectAsState()
                    if (ekran != Ekran.HARITA) d.mesaj?.let { m ->
                        val c = LocalContext.current
                        LaunchedEffect(m) {
                            android.widget.Toast.makeText(c, m, android.widget.Toast.LENGTH_LONG).show()
                            app.viewModel.mesajGosterildi()
                        }
                    }
                }
            }
        }
    }

    private fun izinleriIste() {
        val gerekli = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) gerekli += Manifest.permission.POST_NOTIFICATIONS
        val eksik = gerekli.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            MotoRota.uygulama?.viewModel?.konumIzniVerildi()
        }
        if (eksik.isNotEmpty()) izinIstegi.launch(eksik.toTypedArray())
    }
}
