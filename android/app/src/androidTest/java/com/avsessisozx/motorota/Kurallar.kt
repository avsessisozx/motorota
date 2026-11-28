package com.avsessisozx.motorota

import androidx.test.rule.GrantPermissionRule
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

fun izinliZincir(veri: VeriKurali, ic: TestRule): RuleChain =
    RuleChain.outerRule(
            GrantPermissionRule.grant(
                android.Manifest.permission.ACCESS_FINE_LOCATION,
                android.Manifest.permission.ACCESS_COARSE_LOCATION,
            )
        )
        .around(veri)
        .around(ic)
