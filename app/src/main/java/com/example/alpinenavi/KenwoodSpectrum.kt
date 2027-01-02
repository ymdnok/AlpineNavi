package com.example.alpinenavi

import android.media.audiofx.Visualizer
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/** Keep spectrum capture alive through short MediaSession buffering/disconnect gaps. */
internal fun isWithinKenwoodPlaybackGracePeriod(
    lastConfirmedPlayingAtMs: Long,
    nowMs: Long,
    gracePeriodMs: Long = 5_000L
): Boolean =
    lastConfirmedPlayingAtMs > 0L && nowMs >= lastConfirmedPlayingAtMs &&
        gracePeriodMs >= 0L && nowMs - lastConfirmedPlayingAtMs <= gracePeriodMs

/** Rejects low-level output-mix noise so it cannot falsely block the captured-PCM fallback. */
internal fun hasMeaningfulVisualizerSignal(fft: ByteArray): Boolean {
    if (fft.size < 8) return false
    val bins = fft.size / 2
    var peak = 0.0
    var squareSum = 0.0
    var count = 0
    for (bin in 1 until bins) {
        val offset = bin * 2
        val real = fft[offset].toInt().toDouble()
        val imaginary = fft[offset + 1].toInt().toDouble()
        val magnitudeSquared = real * real + imaginary * imaginary
        squareSum += magnitudeSquared
        peak = maxOf(peak, kotlin.math.sqrt(magnitudeSquared))
        count++
    }
    val rms = if (count > 0) kotlin.math.sqrt(squareSum / count) else 0.0
    return peak >= 12.0 && rms >= 2.5
}

/**
 * Real-time spectrum of system playback, never the phone's physical microphone input.
 * Preferred source: Android's output-mix Visualizer. Fallback: PCM already captured by ALPICar
 * through Shizuku or Android playback capture.
 */
object KenwoodSpectrum {
    private const val BAND_COUNT = 48
    private const val FFT_SIZE = 2048
    private val _levels = MutableStateFlow(List(BAND_COUNT) { 0f })
    val levels: StateFlow<List<Float>> = _levels

    @Volatile
    private var active = false
    @Volatile
    private var visualizer: Visualizer? = null
    @Volatile
    private var lastVisualizerSignalMs = 0L
    @Volatile
    private var lastVisualizerCallbackMs = 0L
    @Volatile
    private var lastPcmDataMs = 0L
    @Volatile
    private var pcmFeedActive = false
    private var outputMixCaptureAllowed = false
    private var nextVisualizerRetryMs = 0L
    private val watchdogHandler = Handler(Looper.getMainLooper())

    /**
     * A Visualizer(0) can initialize successfully on some devices while returning only silence.
     * In that case let ALPICar's already-captured system-playback PCM drive the spectrum instead.
     */
    private fun hasFreshVisualizerSignal(): Boolean =
        visualizer != null && lastVisualizerSignalMs != 0L &&
            SystemClock.elapsedRealtime() - lastVisualizerSignalMs < 800L

    /** CarAudio must tap its PCM stream whenever it is active; otherwise the output-mix Visualizer is the fallback. */
    val isActive: Boolean get() = active && !hasFreshVisualizerSignal()

    @Synchronized
    fun setPcmFeedActive(value: Boolean) {
        pcmFeedActive = value
    }

    private val visualizerWatchdog = object : Runnable {
        override fun run() {
            synchronized(this@KenwoodSpectrum) {
                if (!active) return
                val now = SystemClock.elapsedRealtime()
                val current = visualizer
                if (current != null && lastVisualizerCallbackMs != 0L &&
                    now - lastVisualizerCallbackMs > VISUALIZER_CALLBACK_TIMEOUT_MS
                ) {
                    visualizer = null
                    lastVisualizerSignalMs = 0L
                    lastVisualizerCallbackMs = 0L
                    runCatching { current.enabled = false }
                    runCatching { current.release() }
                    nextVisualizerRetryMs = now + VISUALIZER_RETRY_DELAY_MS
                }
                if (outputMixCaptureAllowed && visualizer == null && now >= nextVisualizerRetryMs) {
                    nextVisualizerRetryMs = now + VISUALIZER_RETRY_DELAY_MS
                    startOutputMixVisualizer()
                }
                watchdogHandler.postDelayed(this, VISUALIZER_WATCHDOG_INTERVAL_MS)
            }
        }
    }

    private val ring = FloatArray(FFT_SIZE)
    private val smoothed = FloatArray(BAND_COUNT)
    private var writeIndex = 0
    private var filledSamples = 0
    private var samplesSinceAnalysis = 0
    private var activeSampleRate = 0

    @Synchronized
    fun start(allowOutputMixCapture: Boolean = true) {
        if (!active) {
            active = true
            reset()
            lastVisualizerSignalMs = 0L
            lastVisualizerCallbackMs = 0L
            lastPcmDataMs = 0L
        }
        outputMixCaptureAllowed = allowOutputMixCapture
        if (!allowOutputMixCapture) releaseOutputMixVisualizer()
        else if (visualizer == null) startOutputMixVisualizer()
        watchdogHandler.removeCallbacks(visualizerWatchdog)
        watchdogHandler.postDelayed(visualizerWatchdog, VISUALIZER_WATCHDOG_INTERVAL_MS)
    }

    @Synchronized
    fun stop() {
        active = false
        outputMixCaptureAllowed = false
        pcmFeedActive = false
        watchdogHandler.removeCallbacks(visualizerWatchdog)
        releaseOutputMixVisualizer()
        reset()
        _levels.value = List(BAND_COUNT) { 0f }
    }

    private fun releaseOutputMixVisualizer() {
        val current = visualizer
        visualizer = null
        lastVisualizerSignalMs = 0L
        lastVisualizerCallbackMs = 0L
        runCatching { current?.enabled = false }
        runCatching { current?.release() }
    }

    private fun startOutputMixVisualizer() {
        if (!active || !outputMixCaptureAllowed || visualizer != null) return
        nextVisualizerRetryMs = SystemClock.elapsedRealtime() + VISUALIZER_RETRY_DELAY_MS
        val capture = runCatching { Visualizer(0) }.getOrNull() ?: return
        try {
            val range = Visualizer.getCaptureSizeRange()
            capture.captureSize = range[1].coerceIn(256, 1024)
            visualizer = capture
            capture.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(
                        visualizer: Visualizer?,
                        waveform: ByteArray?,
                        samplingRate: Int
                    ) = Unit

                    override fun onFftDataCapture(
                        visualizer: Visualizer?,
                        fft: ByteArray?,
                        samplingRate: Int
                    ) {
                        if (!active || this@KenwoodSpectrum.visualizer !== capture || fft == null || fft.size < 8) return
                        val now = SystemClock.elapsedRealtime()
                        lastVisualizerCallbackMs = now
                        if (hasMeaningfulVisualizerSignal(fft)) lastVisualizerSignalMs = now
                        // If the car PCM tap is momentarily recovering, the output-mix source
                        // continues animating the bars instead of leaving the last frame frozen.
                        if (!pcmFeedActive || now - lastPcmDataMs > PCM_FEED_STALE_MS) {
                            _levels.value = calculateVisualizerBands(fft)
                        }
                    }
                },
                Visualizer.getMaxCaptureRate().coerceAtLeast(1),
                false,
                true
            )
            if (capture.setEnabled(true) != Visualizer.SUCCESS) {
                if (visualizer === capture) visualizer = null
                capture.release()
            }
        } catch (_: Exception) {
            if (visualizer === capture) visualizer = null
            runCatching { capture.release() }
        }
    }

    /** Called with little-endian signed PCM from the car-audio capture worker. */
    @Synchronized
    fun acceptPcm(
        pcm: ByteArray,
        sampleRate: Int,
        channels: Int,
        bits: Int,
        silent: Boolean
    ) {
        // Output-mix Visualizer is preferred whenever it has meaningful current signal.
        // PCM becomes the fallback only after output-mix capture is silent or unavailable.
        if (!active || hasFreshVisualizerSignal() ||
            sampleRate <= 0 || channels <= 0 ||
            (bits != 16 && bits != 24 && bits != 32)
        ) return
        lastPcmDataMs = SystemClock.elapsedRealtime()
        val bytesPerSample = bits / 8
        val frameBytes = bytesPerSample * channels
        if (frameBytes <= 0 || pcm.size < frameBytes) return
        if (activeSampleRate != sampleRate) {
            reset()
            activeSampleRate = sampleRate
        }

        val frames = pcm.size / frameBytes
        for (frame in 0 until frames) {
            var mixed = 0f
            val base = frame * frameBytes
            for (channel in 0 until channels) {
                mixed += decodeSample(pcm, base + channel * bytesPerSample, bytesPerSample, bits)
            }
            ring[writeIndex] = (mixed / channels).coerceIn(-1f, 1f)
            writeIndex = (writeIndex + 1) % FFT_SIZE
            if (filledSamples < FFT_SIZE) filledSamples++
            samplesSinceAnalysis++
        }

        if (filledSamples == FFT_SIZE &&
            samplesSinceAnalysis >= (sampleRate / 50).coerceAtLeast(1)
        ) {
            samplesSinceAnalysis = 0
            _levels.value = calculatePcmBands()
        }
    }

    private fun decodeSample(data: ByteArray, offset: Int, bytes: Int, bits: Int): Float {
        var value = 0L
        for (index in 0 until bytes) {
            value = value or ((data[offset + index].toLong() and 0xffL) shl (index * 8))
        }
        val signBit = 1L shl (bits - 1)
        if ((value and signBit) != 0L) value -= (1L shl bits)
        return (value.toDouble() / signBit.toDouble()).toFloat()
    }

    private fun calculateVisualizerBands(fft: ByteArray): List<Float> {
        val bins = fft.size / 2
        val usable = (bins - 2).coerceAtLeast(1)
        return List(BAND_COUNT) { band ->
            val startFraction = band.toDouble() / BAND_COUNT
            val endFraction = (band + 1).toDouble() / BAND_COUNT
            val start = (1.0 + exp(startFraction * ln(usable.toDouble()))).toInt()
                .coerceIn(1, bins - 1)
            val end = (1.0 + exp(endFraction * ln(usable.toDouble()))).toInt()
                .coerceIn(start, bins - 1)
            var peak = 0.0
            for (bin in start..end) {
                val real = fft.getOrNull(bin * 2)?.toInt() ?: 0
                val imaginary = fft.getOrNull(bin * 2 + 1)?.toInt() ?: 0
                val magnitude = sqrt((real * real + imaginary * imaginary).toDouble())
                if (magnitude > peak) peak = magnitude
            }
            smoothBand(band, ((peak / 96.0).toFloat()).coerceIn(0f, 1f).pow(0.72f))
        }
    }

    private fun calculatePcmBands(): List<Float> {
        val real = DoubleArray(FFT_SIZE)
        val imaginary = DoubleArray(FFT_SIZE)
        var windowSum = 0.0

        // Read the ring oldest-to-newest and apply a Hann window before the FFT.
        for (index in 0 until FFT_SIZE) {
            val sample = ring[(writeIndex + index) % FFT_SIZE].toDouble()
            val window = 0.5 - 0.5 * cos(2.0 * PI * index / (FFT_SIZE - 1))
            real[index] = sample * window
            windowSum += window
        }

        // In-place radix-2 Cooley-Tukey FFT.
        var j = 0
        for (i in 1 until FFT_SIZE) {
            var bit = FFT_SIZE shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val temp = real[i]
                real[i] = real[j]
                real[j] = temp
            }
        }

        var length = 2
        while (length <= FFT_SIZE) {
            val angle = -2.0 * PI / length
            val stepReal = cos(angle)
            val stepImaginary = kotlin.math.sin(angle)
            var offset = 0
            while (offset < FFT_SIZE) {
                var factorReal = 1.0
                var factorImaginary = 0.0
                for (index in 0 until length / 2) {
                    val even = offset + index
                    val odd = even + length / 2
                    val oddReal = real[odd] * factorReal - imaginary[odd] * factorImaginary
                    val oddImaginary = real[odd] * factorImaginary + imaginary[odd] * factorReal
                    real[odd] = real[even] - oddReal
                    imaginary[odd] = imaginary[even] - oddImaginary
                    real[even] += oddReal
                    imaginary[even] += oddImaginary
                    val nextReal = factorReal * stepReal - factorImaginary * stepImaginary
                    factorImaginary = factorReal * stepImaginary + factorImaginary * stepReal
                    factorReal = nextReal
                }
                offset += length
            }
            length = length shl 1
        }

        val minBin = 2
        val maxBin = FFT_SIZE / 2
        val logarithmicRange = maxBin.toDouble() / minBin
        return List(BAND_COUNT) { band ->
            val start = (minBin * logarithmicRange.pow(band.toDouble() / BAND_COUNT))
                .toInt().coerceIn(minBin, maxBin - 1)
            val end = (minBin * logarithmicRange.pow((band + 1.0) / BAND_COUNT))
                .toInt().coerceIn(start + 1, maxBin)
            var peak = 0.0
            for (bin in start..end) {
                val magnitude = 2.0 * sqrt(real[bin] * real[bin] + imaginary[bin] * imaginary[bin]) /
                    windowSum.coerceAtLeast(1.0)
                if (magnitude > peak) peak = magnitude
            }
            val decibels = 20.0 * log10(peak.coerceAtLeast(1.0e-7))
            val raw = (((decibels + 70.0) / 60.0).coerceIn(0.0, 1.0)).pow(0.78).toFloat()
            smoothBand(band, raw)
        }
    }

    private fun smoothBand(band: Int, raw: Float): Float {
        val previous = smoothed[band]
        val next = if (raw > previous) previous * 0.28f + raw * 0.72f
            else previous * 0.78f + raw * 0.22f
        smoothed[band] = next
        return next
    }

    private fun reset() {
        ring.fill(0f)
        smoothed.fill(0f)
        writeIndex = 0
        filledSamples = 0
        samplesSinceAnalysis = 0
        activeSampleRate = 0
    }

    private const val VISUALIZER_CALLBACK_TIMEOUT_MS = 2_500L
    private const val VISUALIZER_RETRY_DELAY_MS = 2_500L
    private const val VISUALIZER_WATCHDOG_INTERVAL_MS = 1_000L
    private const val PCM_FEED_STALE_MS = 1_000L
}