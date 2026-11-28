package com.avsessisozx.motorota

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import com.avsessisozx.motorota.core.Konum
import com.avsessisozx.motorota.core.bolgedeMi
import com.avsessisozx.motorota.veri.VeriYoneticisi
import java.io.File
import java.io.FileOutputStream

object TestYardimci {
    val TAKSIM = Konum(41.0370, 28.9850)
    val LEVENT = Konum(41.0820, 29.0100)
    val NISANTASI = Konum(41.0500, 28.9940)
    private const val KAYNAK = "/data/local/tmp/mr-veri"

    val ins get() = InstrumentationRegistry.getInstrumentation()
    val ctx get() = ins.targetContext
    val app get() = ctx.applicationContext as MotoRota

    fun kabuk(komut: String): String {
        val pfd = ins.uiAutomation.executeShellCommand(komut)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().decodeToString() }
    }

    /**
     * CI veri-test dosyalarını /data/local/tmp/mr-veri'ye koyar. Uygulama oradan okuyamaz,
     * bu yüzden kabuk (shell) üzerinden uygulamanın veri klasörüne kopyalanır.
     */
    @Synchronized
    fun veriYerlestir(): Boolean {
        if (VeriYoneticisi.hazirMi(ctx)) return true
        val liste = kabuk("ls $KAYNAK").lines().map { it.trim() }.filter { it.isNotEmpty() }
        if ("paket.json" !in liste) return false
        val hedef = VeriYoneticisi.klasor(ctx)
        for (ad in VeriYoneticisi.GEREKLI + "paket.json") {
            if (ad !in liste) return false
            val pfd = ins.uiAutomation.executeShellCommand("cat $KAYNAK/$ad")
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { g ->
                FileOutputStream(File(hedef, ad)).use { g.copyTo(it, 1 shl 20) }
            }
        }
        app.motoruSifirla()
        return VeriYoneticisi.hazirMi(ctx)
    }

    /** Rust çekirdek gövdeleri dolduruldu mu? (iskelette bolgedeMi her zaman null döner) */
    fun cekirdekHazir(): Boolean =
        runCatching { bolgedeMi(NISANTASI, app.bolgeler.etkinYasakBolgeler()) != null }.getOrDefault(false)

    fun dndIzniVer() {
        kabuk("cmd notification allow_dnd ${ctx.packageName}")
    }

    /**
     * Compose test kuralı yeniden çizimi kendi saatiyle yönetir; Thread.sleep sırasında ekran
     * güncellenmez. Ekran görüntüsünden önce [esitle] ile kural saati ilerletilir.
     */
    fun ekranGoruntusu(ad: String, esitle: (() -> Unit)? = null): Bitmap? {
        esitle?.let { runCatching { it() }.onFailure { e -> Gunluk.w("Test", "eşitleme", e) } }
        Thread.sleep(300)
        val bmp = ins.uiAutomation.takeScreenshot() ?: return null
        val klasor = File(ctx.getExternalFilesDir(null), "ekran").also { it.mkdirs() }
        FileOutputStream(File(klasor, "$ad.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        return bmp
    }

    /** Ray casting; halka [lat, lon]. */
    fun icinde(k: Konum, halka: List<Konum>): Boolean {
        var ic = false
        var j = halka.size - 1
        for (i in halka.indices) {
            val a = halka[i]
            val b = halka[j]
            if ((a.lat > k.lat) != (b.lat > k.lat) &&
                k.lon < (b.lon - a.lon) * (k.lat - a.lat) / (b.lat - a.lat) + a.lon
            ) ic = !ic
            j = i
        }
        return ic
    }

    fun bekle(sureMs: Long, aralik: Long = 250, kosul: () -> Boolean): Boolean {
        val son = System.currentTimeMillis() + sureMs
        while (System.currentTimeMillis() < son) {
            if (runCatching(kosul).getOrDefault(false)) return true
            Thread.sleep(aralik)
        }
        return runCatching(kosul).getOrDefault(false)
    }
}
