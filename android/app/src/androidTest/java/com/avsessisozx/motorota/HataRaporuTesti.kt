package com.avsessisozx.motorota

import android.content.ClipboardManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/** (f) Hata raporu ekranı açılıyor ve kopyalanıyor. */
@RunWith(AndroidJUnit4::class)
class HataRaporuTesti {
    private val kural = EtkinlikKurali()

    @get:Rule
    val zincir: RuleChain =
        RuleChain.outerRule(
                GrantPermissionRule.grant(
                    android.Manifest.permission.ACCESS_FINE_LOCATION,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION,
                )
            )
            .around(kural)

    @Test
    fun f_hataRaporuAciliyorVeKopyalaniyor() {
        Gunluk.i("Test", "hata raporu testi")
        kural.etkinlikte { it.ekranDegistir?.invoke(Ekran.HATA) }
        assertTrue("Rapor metni görünmedi", kural.bekleKimlik("rapor-metni") != null)
        kural.bekleKimlik("kopyala")!!.click()
        Thread.sleep(1000)
        TestYardimci.ekranGoruntusu("f-hata-raporu")
        var pano = ""
        kural.etkinlikte {
            pano = it.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString() ?: ""
        }
        assertTrue("Pano boş", pano.contains("MotoRota hata raporu"))
        assertTrue("Cihaz bilgisi yok", pano.contains("Cihaz:"))
        assertTrue("Günlük yok", pano.contains("Son 200 günlük satırı"))
    }
}
