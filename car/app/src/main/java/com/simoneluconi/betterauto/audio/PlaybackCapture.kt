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
 * Copies eligible phone playback using an audio-only MediaProjection. No VirtualDisplay or
 * screen surface is created. Short AudioRecord failures are recovered in-place before the
 * caller is told that the complete capture session has failed.
 */
class PlaybackCapture(
    private val projection: MediaProjection,
    private val sink: AudioSink,
    private val usages: IntArray,
    private val onStarted: () -> Unit,
    private val onFailed: () -> Unit,
) {
    @Volatile private var running = false
    @Volatile private var worker: Thread? = null
    @Volatile private var recorder: AudioRecord? = null

    @Synchronized
    fun start() {
        if (running) return
        if (Build.VERSION.SDK_INT < 29) {
            onFailed()
            return
        }
        running = true
        worker = thread(name = "car-audio-playback-capture") { captureLoop() }
    }

    private fun captureLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val channels = if (sink.format.channels == 1) AudioFormat.CHANNEL_IN_MONO else AudioFormat.CHANNEL_IN_STEREO
        val audioFormat = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setSampleRate(sink.format.sampleRate)
            .setChannelMask(channels)
            .build()
        val minBuffer = AudioRecord.getMinBufferSize(
            sink.format.sampleRate,
            channels,
            AudioFormat.ENCODING_PCM_FLOAT
        )
        val samples = FloatArray(
            maxOf(1, sink.format.sampleRate / AUDIO_CHUNKS_PER_SECOND) * sink.format.channels
        )
        val quantizer = PcmQuantizer(sink.format)
        var consecutiveFailures = 0
        var samplesSinceStable = 0L

        try {
            check(minBuffer > 0) { "unsupported playback capture format: $minBuffer" }
            while (running) {
                var current: AudioRecord? = null
                try {
                    val configBuilder = AudioPlaybackCaptureConfiguration.Builder(projection)
                    (usages + AudioAttributes.USAGE_GAME).distinct().forEach(configBuilder::addMatchingUsage)
                    val config = configBuilder.build()
                    current = AudioRecord.Builder()
                        .setAudioFormat(audioFormat)
                        .setBufferSizeInBytes(
                            maxOf(minBuffer * 2, sink.format.sampleRate * sink.format.channels * 4 / 5)
                        )
                        .setAudioPlaybackCaptureConfig(config)
                        .build()
                    check(current.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord did not initialize" }
                    recorder = current
                    if (!running) break
                    current.startRecording()
                    onStarted()
                    EventLog.log("Car audio: playback capture running (" + sink.format + ")")

                    while (running) {
                        val count = current.read(samples, 0, samples.size, AudioRecord.READ_BLOCKING)
                        when {
                            count > 0 -> {
                                quantizer.deliver(
                                    sink,
                                    samples,
                                    count,
                                    SystemClock.elapsedRealtimeNanos() / 1000
                                )
                                samplesSinceStable += count
                                if (samplesSinceStable >= sink.format.sampleRate * 3L * sink.format.channels) {
                                    consecutiveFailures = 0
                                    samplesSinceStable = 0L
                                }
                            }
                            count == 0 -> Thread.sleep(4)
                            else -> throw IllegalStateException("AudioRecord read failed: $count")
                        }
                    }
                    break
                } catch (error: Exception) {
                    if (!running) break
                    consecutiveFailures++
                    if (consecutiveFailures > MAX_RECORDER_RETRIES) throw error
                    EventLog.log(
                        "Car audio: AudioRecord interrupted; rebuilding capture " +
                            "($consecutiveFailures/$MAX_RECORDER_RETRIES): $error"
                    )
                    Thread.sleep(RETRY_BASE_DELAY_MS * consecutiveFailures)
                } finally {
                    if (current != null) {
                        if (recorder === current) recorder = null
                        runCatching { current.stop() }
                        runCatching { current.release() }
                    }
                }
            }
        } catch (error: Exception) {
            if (running) {
                EventLog.log("Car audio: playback capture stopped after retries: $error")
                running = false
                onFailed()
            }
        } finally {
            running = false
            recorder?.let {
                runCatching { it.stop() }
                runCatching { it.release() }
            }
            recorder = null
            if (Thread.currentThread() === worker) worker = null
        }
    }

    fun stop() {
        running = false
        runCatching { recorder?.stop() }
        worker?.interrupt()
        if (Thread.currentThread() !== worker) worker?.join(1_000)
    }

    private companion object {
        const val MAX_RECORDER_RETRIES = 2
        const val RETRY_BASE_DELAY_MS = 300L
    }
}
