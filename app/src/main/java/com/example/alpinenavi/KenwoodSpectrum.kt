package com.example.alpinenavi

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Real-time spectrum from ALPICar's internal playback PCM route.
 * It receives the already-captured system playback stream (Shizuku or Android playback capture),
 * not sound from the phone's physical microphone.
 */
object KenwoodSpectrum {
    private const val BAND_COUNT = 48
    private const val FFT_SIZE = 2048
    private val _levels = MutableStateFlow(List(BAND_COUNT) { 0f })
    val levels: StateFlow<List<Float>> = _levels

    @Volatile
    private var active = false
    val isActive: Boolean get() = active

    private val ring = FloatArray(FFT_SIZE)
    private val smoothed = FloatArray(BAND_COUNT)
    private var writeIndex = 0
    private var filledSamples = 0
    private var samplesSinceAnalysis = 0
    private var activeSampleRate = 0

    @Synchronized
    fun start() {
        if (active) return
        active = true
        reset()
    }

    @Synchronized
    fun stop() {
        active = false
        reset()
        _levels.value = List(BAND_COUNT) { 0f }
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
        if (!active || sampleRate <= 0 || channels <= 0 || bits != 16 && bits != 24 && bits != 32) return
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
            _levels.value = calculateBands()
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

    private fun calculateBands(): List<Float> {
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
            val previous = smoothed[band]
            val next = if (raw > previous) previous * 0.28f + raw * 0.72f
                else previous * 0.78f + raw * 0.22f
            smoothed[band] = next
            next
        }
    }

    private fun reset() {
        ring.fill(0f)
        smoothed.fill(0f)
        writeIndex = 0
        filledSamples = 0
        samplesSinceAnalysis = 0
        activeSampleRate = 0
    }
}