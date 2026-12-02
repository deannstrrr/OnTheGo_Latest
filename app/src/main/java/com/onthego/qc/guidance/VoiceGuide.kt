package com.onthego.qc.guidance

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Spoken guidance. Uses the navigation-guidance audio stream and briefly lowers other audio
 * (music, podcasts) while speaking. Runs inside the foreground service, so it keeps talking
 * with the screen off or another app open.
 */
internal class VoiceGuide(context: Context) : TextToSpeech.OnInitListener {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val tts = TextToSpeech(context.applicationContext, this)
    private var ready = false
    private val pending = mutableListOf<Pair<String, Boolean>>()
    private var lastText = ""
    private var lastAt = 0L
    private var counter = 0
    var enabled = true

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus: AudioFocusRequest? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attributes).build() else null

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        val philippine = tts.setLanguage(Locale("en", "PH"))
        if (philippine == TextToSpeech.LANG_MISSING_DATA || philippine == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(Locale.US)
        tts.setAudioAttributes(attributes)
        tts.setSpeechRate(0.95f)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { if (!tts.isSpeaking) releaseFocus() }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { releaseFocus() }
        })
        ready = true
        pending.forEach { (text, urgent) -> speakNow(text, urgent) }
        pending.clear()
    }

    fun say(text: String, urgent: Boolean = false) {
        if (!enabled || text.isBlank()) return
        val now = System.currentTimeMillis()
        // Don't repeat the same sentence within 8 seconds (e.g. after a quick step change).
        if (text == lastText && now - lastAt < 8_000) return
        lastText = text
        lastAt = now
        if (ready) speakNow(text, urgent) else pending += text to urgent
    }

    private fun speakNow(text: String, urgent: Boolean) {
        if (focus != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) audio.requestAudioFocus(focus)
        tts.speak(text, if (urgent) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "otg-${counter++}")
    }

    private fun releaseFocus() {
        if (focus != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) audio.abandonAudioFocusRequest(focus)
    }

    fun stop() { tts.stop(); releaseFocus() }

    fun shutdown() {
        stop()
        tts.shutdown()
    }
}
