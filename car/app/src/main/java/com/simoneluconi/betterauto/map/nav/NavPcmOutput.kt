package com.simoneluconi.betterauto.map.nav

import android.os.SystemClock
import com.simoneluconi.betterauto.audio.CarAudio
import com.simoneluconi.betterauto.audio.PcmFormat
import com.simoneluconi.betterauto.audio.PcmQuantizer
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** Converts Android TTS WAV output to the negotiated AAP PCM format and streams it in real time. */
internal object NavPcmOutput {
    private data class Wave(
        val rate: Int, val channels: Int, val bits: Int, val encoding: Int,
        val dataOffset: Int, val dataLength: Int,
    )

    fun play(file: File, output: PcmFormat): Boolean {
        val bytes = file.readBytes()
        val wave = parse(bytes) ?: return false
        if (wave.rate <= 0 || wave.channels <= 0 || wave.bits !in listOf(8, 16, 24, 32)) return false
        if (output.sampleRate <= 0 || output.channels <= 0 || output.bits !in listOf(8, 16, 24, 32)) return false
        val inputBytes = wave.bits / 8
        val inputFrames = wave.dataLength / (inputBytes * wave.channels)
        if (inputFrames <= 0) return false
        val outputFrames = max(1, (inputFrames.toLong() * output.sampleRate / wave.rate).toInt())
        val chunkFrames = max(1, output.sampleRate / 50)
        val quantizer = PcmQuantizer(output)
        val startedNs = SystemClock.elapsedRealtimeNanos()
        var frame = 0
        while (frame < outputFrames) {
            val count = min(chunkFrames, outputFrames - frame)
            val samples = FloatArray(count * output.channels)
            for (i in 0 until count) {
                val position = (frame + i).toDouble() * wave.rate / output.sampleRate
                val sourceFrame = position.toInt().coerceIn(0, inputFrames - 1)
                val nextFrame = min(sourceFrame + 1, inputFrames - 1)
                val fraction = (position - sourceFrame).toFloat().coerceIn(0f, 1f)
                for (channel in 0 until output.channels) {
                    val a = sourceSample(bytes, wave, sourceFrame, channel, output.channels)
                    val b = sourceSample(bytes, wave, nextFrame, channel, output.channels)
                    samples[i * output.channels + channel] = a + (b - a) * fraction
                }
            }
            val pcm = quantizer.quantize(samples, samples.size)
            val timestampUs = startedNs / 1000 + frame.toLong() * 1_000_000L / output.sampleRate
            if (!CarAudio.sendGuidancePcm(pcm, timestampUs, PcmQuantizer.isSilent(samples, samples.size))) return false
            frame += count
            val dueNs = startedNs + frame.toLong() * 1_000_000_000L / output.sampleRate
            val waitMs = (dueNs - SystemClock.elapsedRealtimeNanos()) / 1_000_000L
            if (waitMs > 0) try {
                Thread.sleep(waitMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        CarAudio.finishGuidancePcm()
        return true
    }

    private fun sourceSample(bytes: ByteArray, wave: Wave, frame: Int, outChannel: Int, outChannels: Int): Float {
        if (outChannels == 1 && wave.channels > 1) {
            var sum = 0f
            for (channel in 0 until wave.channels) sum += sample(bytes, wave, frame, channel)
            return sum / wave.channels
        }
        val sourceChannel = if (wave.channels == 1) 0 else outChannel.coerceAtMost(wave.channels - 1)
        return sample(bytes, wave, frame, sourceChannel)
    }

    private fun sample(bytes: ByteArray, wave: Wave, frame: Int, channel: Int): Float {
        val size = wave.bits / 8
        val at = wave.dataOffset + (frame * wave.channels + channel) * size
        if (at < wave.dataOffset || at + size > wave.dataOffset + wave.dataLength) return 0f
        if (wave.encoding == 3 && wave.bits == 32) {
            val raw = (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or
                ((bytes[at + 2].toInt() and 0xff) shl 16) or (bytes[at + 3].toInt() shl 24)
            return Float.fromBits(raw).coerceIn(-1f, 1f)
        }
        return when (wave.bits) {
            8 -> ((bytes[at].toInt() and 0xff) - 128) / 128f
            16 -> {
                val raw = (bytes[at].toInt() and 0xff) or (bytes[at + 1].toInt() shl 8)
                raw.toShort().toInt() / 32768f
            }
            24 -> {
                var raw = (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or
                    ((bytes[at + 2].toInt() and 0xff) shl 16)
                if ((raw and 0x800000) != 0) raw = raw or -0x1000000
                raw / 8388608f
            }
            32 -> {
                val raw = (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or
                    ((bytes[at + 2].toInt() and 0xff) shl 16) or (bytes[at + 3].toInt() shl 24)
                raw / 2147483648f
            }
            else -> 0f
        }
    }

    private fun parse(bytes: ByteArray): Wave? {
        if (bytes.size < 44 || ascii(bytes, 0, 4) != "RIFF" || ascii(bytes, 8, 4) != "WAVE") return null
        var at = 12
        var encoding = 0
        var channels = 0
        var rate = 0
        var bits = 0
        var dataOffset = -1
        var dataLength = 0
        while (at + 8 <= bytes.size) {
            val id = ascii(bytes, at, 4)
            val length = u32(bytes, at + 4).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val body = at + 8
            if (body + length > bytes.size) break
            if (id == "fmt " && length >= 16) {
                encoding = u16(bytes, body)
                channels = u16(bytes, body + 2)
                rate = u32(bytes, body + 4).toInt()
                bits = u16(bytes, body + 14)
                if (encoding == 0xfffe && length >= 40) encoding = u16(bytes, body + 24)
            } else if (id == "data") {
                dataOffset = body
                dataLength = length
            }
            at = body + length + (length and 1)
        }
        if (dataOffset < 0 || encoding !in listOf(1, 3)) return null
        return Wave(rate, channels, bits, encoding, dataOffset, dataLength)
    }

    private fun ascii(bytes: ByteArray, at: Int, count: Int) = String(bytes, at, count, Charsets.US_ASCII)
    private fun u16(bytes: ByteArray, at: Int) =
        (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8)
    private fun u32(bytes: ByteArray, at: Int): Long =
        (bytes[at].toLong() and 0xff) or ((bytes[at + 1].toLong() and 0xff) shl 8) or
            ((bytes[at + 2].toLong() and 0xff) shl 16) or ((bytes[at + 3].toLong() and 0xff) shl 24)
}
