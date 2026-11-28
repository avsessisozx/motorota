package com.avsessisozx.motorota.veri

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.avsessisozx.motorota.Gunluk
import com.avsessisozx.motorota.MainActivity
import com.avsessisozx.motorota.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Büyük veri dosyalarını ekran kapalıyken de indirmeye devam eden ön plan servisi. */
class IndirmeServisi : Service() {
    companion object {
        private const val KANAL = "indirme"
        private const val BILDIRIM_ID = 41
        private val _durum = MutableStateFlow<IndirmeDurumu>(IndirmeDurumu.Bos)
        val durum: StateFlow<IndirmeDurumu> = _durum.asStateFlow()

        fun baslat(context: Context, tur: PaketTuru) {
            ContextCompat.startForegroundService(
                context, Intent(context, IndirmeServisi::class.java).putExtra("tur", tur.name),
            )
        }

        fun durdur(context: Context) {
            context.stopService(Intent(context, IndirmeServisi::class.java))
        }
    }

    private val kapsam = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var is_: Job? = null
    private var kilit: PowerManager.WakeLock? = null
    private var sonBildirim = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        kanalOlustur()
        val servisTuru =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, BILDIRIM_ID, bildirim("Hazırlanıyor…", 0, true), servisTuru)
        if (is_?.isActive == true) return START_NOT_STICKY
        kilit =
            (getSystemService(POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MotoRota:indirme")
                .apply { acquire(6 * 60 * 60 * 1000L) }
        val tur =
            runCatching { PaketTuru.valueOf(intent?.getStringExtra("tur") ?: "") }
                .getOrDefault(VeriYoneticisi.tur(this))
        is_ =
            kapsam.launch {
                try {
                    VeriYoneticisi.indir(this@IndirmeServisi, tur) { d ->
                        _durum.value = d
                        guncelle(d)
                    }
                } catch (e: Exception) {
                    Gunluk.e("Indirme", "İndirme hatası", e)
                    _durum.value = IndirmeDurumu.Hata(e.message ?: e.toString())
                } finally {
                    kilit?.let { if (it.isHeld) it.release() }
                    ServiceCompat.stopForeground(this@IndirmeServisi, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        is_?.cancel()
        kilit?.let { if (it.isHeld) it.release() }
        if (_durum.value is IndirmeDurumu.Indiriliyor || _durum.value is IndirmeDurumu.Dogrulaniyor) {
            _durum.value = IndirmeDurumu.Hata("İndirme durduruldu. Devam etmek için tekrar başlatın.")
        }
        super.onDestroy()
    }

    private fun guncelle(d: IndirmeDurumu) {
        val simdi = System.currentTimeMillis()
        if (simdi - sonBildirim < 1000) return
        sonBildirim = simdi
        val (metin, yuzde) =
            when (d) {
                is IndirmeDurumu.Indiriliyor ->
                    "%.0f / %.0f MB · %s".format(d.genelIndirilen / 1e6, d.genelToplam / 1e6, kalanMetni(d.kalanSn)) to
                        (if (d.genelToplam > 0) (d.genelIndirilen * 100 / d.genelToplam).toInt() else 0)
                is IndirmeDurumu.Dogrulaniyor -> "${d.dosya} doğrulanıyor" to (d.oran * 100).toInt()
                else -> "Hazırlanıyor…" to 0
            }
        getSystemService(NotificationManager::class.java).notify(BILDIRIM_ID, bildirim(metin, yuzde, false))
    }

    private fun kalanMetni(sn: Long) = com.avsessisozx.motorota.ui.kalanSureMetni(sn)

    private fun bildirim(metin: String, yuzde: Int, belirsiz: Boolean): Notification {
        val ac =
            PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat.Builder(this, KANAL)
            .setSmallIcon(R.drawable.ic_bildirim)
            .setContentTitle("Harita verisi indiriliyor")
            .setContentText(metin)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, yuzde, belirsiz)
            .setContentIntent(ac)
            .build()
    }

    private fun kanalOlustur() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(
                    NotificationChannel(KANAL, "Veri indirme", NotificationManager.IMPORTANCE_LOW)
                )
        }
    }
}
