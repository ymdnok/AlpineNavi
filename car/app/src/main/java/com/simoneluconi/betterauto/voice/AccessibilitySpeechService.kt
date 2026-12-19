package com.simoneluconi.betterauto.voice

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.simoneluconi.betterauto.audio.CarAudio
import java.io.File
import java.util.Locale
import com.simoneluconi.betterauto.map.nav.NavPcmOutput

/** Synthesizes the test speech without phone playback, then sends PCM directly to the car guidance sink. */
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
            tts.language = Locale.JAPAN
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    if (utteranceId != TEST_ID) return
                    val file = File(cacheDir, TEST_FILE)
                    try {
                        val target = CarAudio.guidanceFormat()
                        if (target == null) {
                            Log.e(TAG, "No negotiated car guidance audio channel")
                            return
                        }
                        // Use the same paced AAP output path as normal navigation TTS.
                        // It performs format conversion, chunk pacing and stream completion.
                        if (!NavPcmOutput.play(file, target)) {
                            Log.e(TAG, "Could not send test speech through the AAP guidance channel")
                        } else {
                            Log.i(TAG, "Test speech completed on the AAP guidance channel")
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Could not route synthesized test speech to car", e)
                    } finally {
                        file.delete()
                    }
                }

                override fun onError(utteranceId: String?) {
                    if (utteranceId == TEST_ID) File(cacheDir, TEST_FILE).delete()
                }
            })
            ready = true
            pendingText?.let { synthesizeNow(tts, it) }
            pendingText = null
        }
    }

    private fun say(text: String) {
        val tts = engine
        if (!ready || tts == null) pendingText = text else synthesizeNow(tts, text)
    }

    /** TTS writes a WAV file only; it never plays the test through the phone speaker. */
    private fun synthesizeNow(tts: TextToSpeech, text: String) {
        val file = File(cacheDir, TEST_FILE)
        file.delete()
        val result = tts.synthesizeToFile(text, Bundle(), file, TEST_ID)
        if (result != TextToSpeech.SUCCESS) {
            Log.e(TAG, "TTS synthesis request failed: $result")
            file.delete()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() { engine?.stop() }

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
        private const val TEST_ID = "alpic ar-accessibility-test"
        private const val TEST_FILE = "alpic-accessibility-test.wav"
        @Volatile private var activeService: AccessibilitySpeechService? = null

        fun isConnected(): Boolean = activeService != null

        fun playTest(): Boolean {
            val service = activeService ?: return false
            if (CarAudio.guidanceFormat() == null) {
                Log.e(TAG, "Test speech requested without an active car guidance channel")
                return false
            }
            service.say("ALPICarの音声出力テストです。車載スピーカーから聞こえますか。")
            return true
        }
    }
}
