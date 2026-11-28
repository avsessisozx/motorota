package com.avsessisozx.motorota.yolculuk

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import com.avsessisozx.motorota.Gunluk
import com.stadiamaps.ferrostar.core.AndroidTtsObserver
import com.stadiamaps.ferrostar.core.AndroidTtsStatusListener
import com.stadiamaps.ferrostar.core.SpokenInstructionObserver
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import uniffi.ferrostar.SpokenInstruction

/** Ferrostar'ın Android TTS gözlemcisi + Türkçe ayarı + bildirimleri sesli okuma. */
class SesliYonlendirme(context: Context) : SpokenInstructionObserver, AndroidTtsStatusListener {
    val gozlemci = AndroidTtsObserver(context, statusObserver = this)

    private val _durum = MutableStateFlow("başlatılmadı")
    val durum: StateFlow<String> = _durum.asStateFlow()

    /** setLanguage(tr-TR) sonucu (TextToSpeech.LANG_*), null ise henüz başlamadı. */
    @Volatile var dilSonucu: Int? = null
        private set

    @Volatile var talimatSayisi = 0
        private set

    @Volatile var sonTalimat: String? = null
        private set

    fun baslat() {
        gozlemci.start()
    }

    override fun onTtsInitialized(tts: TextToSpeech?, status: Int) {
        if (tts == null) {
            _durum.value = "TTS başlatılamadı (kod $status)"
            Gunluk.e(ETIKET, _durum.value)
            return
        }
        val sonuc = tts.setLanguage(TURKCE)
        dilSonucu = sonuc
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        _durum.value =
            when (sonuc) {
                TextToSpeech.LANG_MISSING_DATA -> "Türkçe ses verisi eksik (ayarlardan indirin)"
                TextToSpeech.LANG_NOT_SUPPORTED -> "TTS motoru Türkçe desteklemiyor"
                else -> "hazır (tr-TR, ${tts.defaultEngine})"
            }
        Gunluk.i(ETIKET, "TTS: ${_durum.value}, setLanguage=$sonuc")
    }

    override fun onTtsSpeakError(utteranceId: String, status: Int) {
        Gunluk.w(ETIKET, "Konuşma hatası $status")
    }

    override fun onTtsShutdownAndRelease() {
        _durum.value = "kapalı"
    }

    override fun onSpokenInstructionTrigger(spokenInstruction: SpokenInstruction) {
        talimatSayisi++
        sonTalimat = spokenInstruction.text
        Gunluk.i(ETIKET, "Söyle: ${spokenInstruction.text}")
        gozlemci.onSpokenInstructionTrigger(spokenInstruction)
    }

    override fun stopAndClearQueue() = gozlemci.stopAndClearQueue()

    override fun setMuted(isMuted: Boolean) = gozlemci.setMuted(isMuted)

    override val muteState: StateFlow<Boolean>
        get() = gozlemci.muteState

    /** Bildirim gibi serbest metni sıraya ekleyerek okur. */
    fun duyur(metin: String) {
        if (gozlemci.isMuted) return
        val tts = gozlemci.tts ?: return
        tts.speak(metin, TextToSpeech.QUEUE_ADD, null, UUID.randomUUID().toString())
    }

    companion object {
        private const val ETIKET = "Ses"
        val TURKCE: Locale = Locale.forLanguageTag("tr-TR")
    }
}
