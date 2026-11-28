package com.avsessisozx.motorota

import android.content.ClipboardManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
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
    private val kural = createAndroidComposeRule<MainActivity>()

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
        kural.runOnUiThread { kural.activity.ekranDegistir?.invoke(Ekran.HATA) }
        kural.waitUntil(10_000) { kural.onAllNodes(androidx.compose.ui.test.hasTestTag("rapor-metni")).fetchSemanticsNodes().isNotEmpty() }
        kural.onNodeWithTag("kopyala").performClick()
        kural.waitForIdle()
        TestYardimci.ekranGoruntusu("f-hata-raporu") { kural.mainClock.advanceTimeBy(500); kural.waitForIdle() }
        var pano = ""
        kural.runOnUiThread {
            pano = kural.activity.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString() ?: ""
        }
        assertTrue("Pano boş", pano.contains("MotoRota hata raporu"))
        assertTrue("Cihaz bilgisi yok", pano.contains("Cihaz:"))
        assertTrue("Günlük yok", pano.contains("Son 200 günlük satırı"))
    }
}
