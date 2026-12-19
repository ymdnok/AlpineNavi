package com.simoneluconi.betterauto.voice

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.simoneluconi.betterauto.audio.CarAudio
import com.simoneluconi.betterauto.audio.PcmFormat
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.roundToInt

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
                        val pcm = wavToPcm(file.readBytes(), target)
                        if (pcm.isEmpty()) {
                            Log.e(TAG, "TTS produced no usable PCM audio")
                            return
                        }
                        val bytesPerFrame = target.channels * (target.bits / 8)
                        val chunkBytes = ((target.sampleRate / 25) * bytesPerFrame).coerceAtLeast(bytesPerFrame)
                        val startUs = SystemClock.elapsedRealtimeNanos() / 1_000L
                        var offset = 0
                        while (offset < pcm.size) {
                            val length = minOf(chunkBytes, pcm.size - offset)
                            val aligned = length - length % bytesPerFrame
                            if (aligned <= 0) break
                            CarAudio.sendGuidancePcm(
                                pcm.copyOfRange(offset, offset + aligned),
                                startUs + (offset / bytesPerFrame) * 1_000_000L / target.sampleRate,
                                false,
                            )
                            offset += aligned
                        }
                        CarAudio.finishGuidancePcm()
                        Log.i(TAG, "Test speech sent directly to car guidance sink (${pcm.size} bytes)")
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

    private fun wavToPcm(wav: ByteArray, target: PcmFormat): ByteArray {
        if (wav.size < 44 || target.bits != 16) return ByteArray(0)
        val buffer = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        if (String(wav, 0, 4, Charsets.US_ASCII) != "RIFF" ||
            String(wav, 8, 4, Charsets.US_ASCII) != "WAVE") return ByteArray(0)
        var sourceRate = 0
        var sourceChannels = 0
        var sourceBits = 0
        var sourceEncoding = 0
        var dataOffset = -1
        var dataLength = 0
        var at = 12
        while (at + 8 <= wav.size) {
            val id = String(wav, at, 4, Charsets.US_ASCII)
            val size = buffer.getInt(at + 4).coerceAtLeast(0).coerceAtMost(wav.size - at - 8)
            val body = at + 8
            when (id) {
                "fmt " -> if (size >= 16) {
                    sourceEncoding = buffer.getShort(body).toInt() and 0xffff
                    sourceChannels = buffer.getShort(body + 2).toInt() and 0xffff
                    sourceRate = buffer.getInt(body + 4)
                    sourceBits = buffer.getShort(body + 14).toInt() and 0xffff
                }
                "data" -> { dataOffset = body; dataLength = size; break }
            }
            at = body + size + (size and 1)
        }
        if (sourceEncoding != 1 || sourceBits != 16 || sourceRate <= 0 ||
            sourceChannels !in 1..2 || dataOffset < 0) return ByteArray(0)
        val sourceFrames = dataLength / (sourceChannels * 2)
        if (sourceFrames <= 0) return ByteArray(0)
        val targetFrames = (sourceFrames.toLong() * target.sampleRate / sourceRate).toInt().coerceAtLeast(1)
        val output = ByteArray(targetFrames * target.channels * 2)
        fun sample(frame: Int, channel: Int): Float {
            val sourceChannel = if (sourceChannels == 1) 0 else channel.coerceAtMost(sourceChannels - 1)
            return buffer.getShort(dataOffset + (frame * sourceChannels + sourceChannel) * 2).toFloat()
        }
        var out = 0
        for (frame in 0 until targetFrames) {
            val position = frame.toDouble() * sourceRate / target.sampleRate
            val leftFrame = position.toInt().coerceIn(0, sourceFrames - 1)
            val rightFrame = (leftFrame + 1).coerceAtMost(sourceFrames - 1)
            val fraction = (position - leftFrame).toFloat()
            for (channel in 0 until target.channels) {
                val monoMix = target.channels == 1 && sourceChannels == 2
                val a = if (monoMix) (sample(leftFrame, 0) + sample(leftFrame, 1)) / 2f else sample(leftFrame, channel)
                val b = if (monoMix) (sample(rightFrame, 0) + sample(rightFrame, 1)) / 2f else sample(rightFrame, channel)
                val value = (a + (b - a) * fraction).roundToInt().coerceIn(-32768, 32767)
                output[out++] = value.toByte()
                output[out++] = (value shr 8).toByte()
            }
        }
        return output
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
