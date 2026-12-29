package com.simoneluconi.betterauto.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Process
import android.os.SystemClock
import com.simoneluconi.betterauto.EventLog
import kotlin.concurrent.thread

/**
 * Copies eligible media playback using the MediaProjection granted by ALPICar's audio-only consent flow.
 * No VirtualDisplay or screen surface is created; only AudioRecord receives playback PCM.
 * Android playback-capture policy still applies: apps may opt out, and calls/voice-communication
 * audio are not capturable through this API.
 */
class PlaybackCapture(
    private val projection: MediaProjection,
    private val sink: AudioSink,
    private val usages: IntArray,
    private val onStarted: () -> Unit,
    private val onFailed: () -> Unit,
) {
    @Volatile private var running = false
    private var worker: Thread? = null
    private var recorder: AudioRecord? = null

    fun start() {
        if (Build.VERSION.SDK_INT < 29) { onFailed(); return }
        running = true
        worker = thread(name = "car-audio-playback-capture") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            try {
                val channels = if (sink.format.channels == 1) AudioFormat.CHANNEL_IN_MONO else AudioFormat.CHANNEL_IN_STEREO
                val audioFormat = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sink.format.sampleRate)
                    .setChannelMask(channels)
                    .build()
                val configBuilder = AudioPlaybackCaptureConfiguration.Builder(projection)
                (usages + AudioAttributes.USAGE_GAME).distinct().forEach(configBuilder::addMatchingUsage)
                val config = configBuilder.build()
                val minBuffer = AudioRecord.getMinBufferSize(sink.format.sampleRate, channels, AudioFormat.ENCODING_PCM_FLOAT)
                check(minBuffer > 0) { "unsupported playback capture format: $minBuffer" }
                val record = AudioRecord.Builder()
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(maxOf(minBuffer * 2, sink.format.sampleRate * sink.format.channels * 4 / 5))
                    .setAudioPlaybackCaptureConfig(config)
                    .build()
                check(record.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord did not initialize" }
                recorder = record
                if (!running) return@thread
                record.startRecording()
                val samples = FloatArray(maxOf(1, sink.format.sampleRate / AUDIO_CHUNKS_PER_SECOND) * sink.format.channels)
                val quantizer = PcmQuantizer(sink.format)
                onStarted()
                EventLog.log("Car audio: playback capture started (" + sink.format + ")")
                while (running) {
                    val count = record.read(samples, 0, samples.size, AudioRecord.READ_BLOCKING)
                    if (count > 0) quantizer.deliver(sink, samples, count, SystemClock.elapsedRealtimeNanos() / 1000)
                    else if (count < 0) throw IllegalStateException("AudioRecord read failed: $count")
                }
            } catch (e: Exception) {
                if (running) { EventLog.log("Car audio: playback capture error: $e"); onFailed() }
            } finally {
                running = false
                runCatching { recorder?.stop() }
                recorder?.release()
                recorder = null
            }
        }
    }

    fun stop() {
        running = false
        runCatching { recorder?.stop() }
        worker?.interrupt()
        if (Thread.currentThread() !== worker) worker?.join(500)
        recorder?.release()
        recorder = null
    }
}