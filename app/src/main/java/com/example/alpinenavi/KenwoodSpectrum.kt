package com.example.alpinenavi

import android.media.audiofx.Visualizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Android's output-mix Visualizer FFT, so every band follows the current sound output.
 * This is live audio data, not an animated or synthetic equalizer.
 */
object KenwoodSpectrum {
    private val _levels = MutableStateFlow(List(48) { 0f })
    val levels: StateFlow<List<Float>> = _levels

    @Volatile private var visualizer: Visualizer? = null

    @Synchronized
    fun start() {
        if (visualizer != null) return
        runCatching {
            val capture = Visualizer(0)
            val range = Visualizer.getCaptureSizeRange()
            capture.captureSize = range[1].coerceIn(256, 1024)
            capture.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(
                        visualizer: Visualizer?,
                        waveform: ByteArray?,
                        samplingRate: Int,
                        captureSize: Int
                    ) = Unit

                    override fun onFftDataCapture(
                        visualizer: Visualizer?,
                        fft: ByteArray?,
                        samplingRate: Int,
                        captureSize: Int
                    ) {
                        if (fft == null || fft.size < 8) return
                        _levels.value = buildBands(fft, 48)
                    }
                },
                (Visualizer.getMaxCaptureRate() / 2).coerceAtLeast(1),
                false,
                true
            )
            if (capture.setEnabled(true) != Visualizer.SUCCESS) {
                capture.release()
                _levels.value = List(48) { 0f }
            } else {
                visualizer = capture
            }
        }.onFailure {
            stop()
        }
    }

    @Synchronized
    fun stop() {
        runCatching { visualizer?.enabled = false }
        runCatching { visualizer?.release() }
        visualizer = null
        _levels.value = List(48) { 0f }
    }

    private fun buildBands(fft: ByteArray, count: Int): List<Float> {
        val bins = fft.size / 2
        val usable = (bins - 2).coerceAtLeast(1)
        return List(count) { band ->
            val startFraction = band.toDouble() / count
            val endFraction = (band + 1).toDouble() / count
            val start = (1.0 + 2.0.pow(startFraction * kotlin.math.ln(usable.toDouble()))).toInt()
                .coerceIn(1, bins - 1)
            val end = (1.0 + 2.0.pow(endFraction * kotlin.math.ln(usable.toDouble()))).toInt()
                .coerceIn(start, bins - 1)
            var sum = 0.0
            var samples = 0
            for (bin in start..end) {
                val real = fft.getOrNull(bin * 2)?.toInt() ?: 0
                val imaginary = fft.getOrNull(bin * 2 + 1)?.toInt() ?: 0
                sum += sqrt((real * real + imaginary * imaginary).toDouble())
                samples++
            }
            val average = if (samples > 0) sum / samples else 0.0
            ((average / 96.0).toFloat()).coerceIn(0f, 1f).pow(0.72f)
        }
    }
}