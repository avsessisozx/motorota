package com.avsessisozx.motorota

import androidx.test.core.app.ActivityScenario
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/** Etkinlik açılmadan önce veri-test dosyalarını yerleştirir ve izinleri verir. */
class VeriKurali : TestRule {
    var veriVar = false
        private set

    override fun apply(base: Statement, description: Description): Statement =
        object : Statement() {
            override fun evaluate() {
                veriVar = TestYardimci.veriYerlestir()
                TestYardimci.dndIzniVer()
                base.evaluate()
            }
        }
}

/**
 * MainActivity'yi gerçek çizim saatiyle açar (Compose test kuralı ekranı kendi saatiyle
 * dondurduğu için ekran görüntüleri bayat kalıyordu). Etkileşim UiAutomator ile yapılır.
 */
class EtkinlikKurali : TestRule {
    lateinit var senaryo: ActivityScenario<MainActivity>
    val cihaz: UiDevice get() = UiDevice.getInstance(TestYardimci.ins)

    override fun apply(base: Statement, description: Description): Statement =
        object : Statement() {
            override fun evaluate() {
                senaryo = ActivityScenario.launch(MainActivity::class.java)
                try {
                    base.evaluate()
                } finally {
                    senaryo.close()
                }
            }
        }

    fun etkinlikte(blok: (MainActivity) -> Unit) = senaryo.onActivity(blok)

    fun bekleKimlik(kimlik: String, ms: Long = 20_000) = cihaz.wait(Until.findObject(By.res(kimlik)), ms)

    fun bekleMetin(metin: String, ms: Long = 20_000) = cihaz.wait(Until.findObject(By.text(metin)), ms)
}

fun izinliZincir(veri: VeriKurali, ic: TestRule): RuleChain =
    RuleChain.outerRule(
            GrantPermissionRule.grant(
                android.Manifest.permission.ACCESS_FINE_LOCATION,
                android.Manifest.permission.ACCESS_COARSE_LOCATION,
            )
        )
        .around(veri)
        .around(ic)
