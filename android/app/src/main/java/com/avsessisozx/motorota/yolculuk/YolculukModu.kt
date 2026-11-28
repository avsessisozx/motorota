package com.avsessisozx.motorota.yolculuk

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.provider.Settings
import com.avsessisozx.motorota.Gunluk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Yolculuk sırasında Rahatsız Etmeyin: sadece aramalar (ve medya/alarm, yönlendirme sesi
 * duyulsun diye) geçer. Eski ayar kaydedilir ve yolculuk bitince geri yüklenir.
 */
class YolculukModu(private val context: Context) {
    private val nm = context.getSystemService(NotificationManager::class.java)
    private val prefs = context.getSharedPreferences("yolculuk", Context.MODE_PRIVATE)

    private val _aktif = MutableStateFlow(false)
    val aktif: StateFlow<Boolean> = _aktif.asStateFlow()

    fun rahatsizEtmeyinIzniVar(): Boolean = nm.isNotificationPolicyAccessGranted

    fun bildirimOkumaIzniVar(): Boolean {
        val liste = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
        val bu = ComponentName(context, BildirimDinleyici::class.java).flattenToString()
        return liste.split(":").any { it == bu }
    }

    /** Uygulama çöküp yolculuk yarıda kaldıysa eski Rahatsız Etmeyin ayarını geri yükler. */
    fun kalintiTemizle() {
        if (prefs.getBoolean("dnd_bizde", false)) {
            Gunluk.w(ETIKET, "Önceki yolculuktan kalan Rahatsız Etmeyin geri alınıyor")
            rahatsizEtmeyiKapat()
        }
    }

    /** @return Rahatsız Etmeyin açılabildiyse true. */
    fun baslat(rahatsizEtmeyin: Boolean): Boolean {
        _aktif.value = true
        if (!rahatsizEtmeyin) return true
        if (!rahatsizEtmeyinIzniVar()) {
            Gunluk.w(ETIKET, "Rahatsız Etmeyin izni yok")
            return false
        }
        return try {
            if (!prefs.getBoolean("dnd_bizde", false)) {
                val p = nm.notificationPolicy
                prefs
                    .edit()
                    .putInt("filtre", nm.currentInterruptionFilter)
                    .putInt("kategori", p.priorityCategories)
                    .putInt("arayan", p.priorityCallSenders)
                    .putInt("mesaj", p.priorityMessageSenders)
                    .putInt("gorsel", p.suppressedVisualEffects)
                    .putBoolean("dnd_bizde", true)
                    .commit()
            }
            var kategori =
                NotificationManager.Policy.PRIORITY_CATEGORY_CALLS or
                    NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                kategori = kategori or NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS or
                    NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA
            }
            val gizle =
                NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_OFF or
                    NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_ON or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
                        NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK or
                            NotificationManager.Policy.SUPPRESSED_EFFECT_STATUS_BAR or
                            NotificationManager.Policy.SUPPRESSED_EFFECT_BADGE or
                            NotificationManager.Policy.SUPPRESSED_EFFECT_AMBIENT or
                            NotificationManager.Policy.SUPPRESSED_EFFECT_NOTIFICATION_LIST
                    else 0)
            nm.notificationPolicy =
                NotificationManager.Policy(
                    kategori,
                    NotificationManager.Policy.PRIORITY_SENDERS_ANY,
                    NotificationManager.Policy.PRIORITY_SENDERS_ANY,
                    gizle,
                )
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            Gunluk.i(ETIKET, "Rahatsız Etmeyin açıldı (sadece aramalar)")
            true
        } catch (e: Exception) {
            Gunluk.e(ETIKET, "Rahatsız Etmeyin açılamadı", e)
            false
        }
    }

    fun bitir() {
        _aktif.value = false
        rahatsizEtmeyiKapat()
    }

    private fun rahatsizEtmeyiKapat() {
        if (!prefs.getBoolean("dnd_bizde", false)) return
        try {
            if (rahatsizEtmeyinIzniVar()) {
                // Önce filtre (Rahatsız Etmeyin kapanır), sonra eski kural seti geri yüklenir.
                nm.setInterruptionFilter(prefs.getInt("filtre", NotificationManager.INTERRUPTION_FILTER_ALL))
                nm.notificationPolicy =
                    NotificationManager.Policy(
                        prefs.getInt("kategori", 0),
                        prefs.getInt("arayan", 0),
                        prefs.getInt("mesaj", 0),
                        prefs.getInt("gorsel", 0),
                    )
                Gunluk.i(ETIKET, "Rahatsız Etmeyin eski haline döndü")
            }
        } catch (e: Exception) {
            Gunluk.e(ETIKET, "Rahatsız Etmeyin geri alınamadı", e)
        } finally {
            prefs.edit().putBoolean("dnd_bizde", false).commit()
        }
    }

    companion object {
        private const val ETIKET = "Yolculuk"
    }
}
