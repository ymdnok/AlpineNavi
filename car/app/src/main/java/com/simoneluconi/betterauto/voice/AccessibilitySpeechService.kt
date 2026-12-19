package com.simoneluconi.betterauto.voice

import android.accessibilityservice.AccessibilityService
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.accessibility.AccessibilityEvent
import android.util.Log
import java.util.Locale

/**
 * Experimental route only. It deliberately does not replace Speech or navigation guidance
 * until the user has verified that this usage is routed to the car's speakers.
 */
class AccessibilitySpeechService : AccessibilityService() {
    private var engine: TextToSpeech? = null
    private var ready = false
    private var pendingText: String? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeService = this
        engine = TextToSpeech(applicationContext) { status ->
            val tts = engine ?: return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) {
                Log.e(TAG, "TTS initialization failed: $status")
                return@TextToSpeech
            }
            tts.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            tts.language = Locale.JAPAN
            ready = true
            pendingText?.let { speakNow(tts, it) }
            pendingText = null
        }
    }

    private fun say(text: String) {
        val tts = engine
        if (!ready || tts == null) {
            pendingText = text
            return
        }
        speakNow(tts, text)
    }

    private fun speakNow(tts: TextToSpeech, text: String) {
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), "alpic ar-accessibility-test")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        engine?.stop()
    }

    override fun onDestroy() {
        if (activeService === this) activeService = null
        engine?.stop()
        engine?.shutdown()
        engine = null
        ready = false
        pendingText = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "AlpiAccessibilityVoice"

        @Volatile
        private var activeService: AccessibilitySpeechService? = null

        fun isConnected(): Boolean = activeService != null

        fun playTest(): Boolean {
            val service = activeService ?: return false
            service.say("ALPICarの音声出力テストです。車載スピーカーから聞こえますか。")
            return true
        }
    }
}
