package com.avsessisozx.motorota.yolculuk

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.avsessisozx.motorota.BildirimModu
import com.avsessisozx.motorota.Gunluk
import com.avsessisozx.motorota.MotoRota

/** "Sesli oku" ayarında yolculuk sırasında gelen bildirimleri TTS ile okur. */
class BildirimDinleyici : NotificationListenerService() {
    private val sonOkunan = ArrayDeque<String>()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try {
            val u = MotoRota.uygulama ?: return
            if (!u.yolculuk.aktif.value || u.ayarlar.bildirim.value != BildirimModu.SESLI_OKU) return
            if (sbn.packageName == packageName || sbn.isOngoing) return
            val n = sbn.notification
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
            val e = n.extras
            val baslik = e.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val metin = e.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
            if (baslik.isEmpty() && metin.isEmpty()) return
            val anahtar = "${sbn.packageName}|$baslik|$metin"
            if (anahtar in sonOkunan) return
            sonOkunan.addLast(anahtar)
            while (sonOkunan.size > 20) sonOkunan.removeFirst()
            val uygulamaAdi =
                runCatching {
                        packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0))
                            .toString()
                    }
                    .getOrDefault("Bildirim")
            u.ses.duyur("$uygulamaAdi bildirimi. $baslik. ${metin.take(200)}")
        } catch (t: Throwable) {
            Gunluk.e("Bildirim", "Bildirim okunamadı", t)
        }
    }
}
