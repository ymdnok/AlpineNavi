package com.example.alpinenavi

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KenwoodSpectrumSignalTest {
    @Test
    fun silentAndLowLevelVisualizerNoiseDoNotCountAsPlayback() {
        assertFalse(hasMeaningfulVisualizerSignal(ByteArray(128)))
        val lowNoise = ByteArray(128) { 3 }
        assertFalse(hasMeaningfulVisualizerSignal(lowNoise))
    }

    @Test
    fun meaningfulFftSignalIsDetectedForOutputMixCapture() {
        val fft = ByteArray(128)
        fft[20] = 40
        assertTrue(hasMeaningfulVisualizerSignal(fft))
    }

    @Test
    fun malformedFftBuffersAreRejected() {
        assertFalse(hasMeaningfulVisualizerSignal(ByteArray(7)))
    }

    @Test
    fun bufferingGapKeepsSpectrumAliveOnlyBrieflyAfterPlaying() {
        assertTrue(isWithinKenwoodPlaybackGracePeriod(10_000L, 14_999L))
        assertTrue(isWithinKenwoodPlaybackGracePeriod(10_000L, 15_000L))
        assertFalse(isWithinKenwoodPlaybackGracePeriod(10_000L, 15_001L))
        assertFalse(isWithinKenwoodPlaybackGracePeriod(0L, 1_000L))
        assertFalse(isWithinKenwoodPlaybackGracePeriod(10_000L, 9_999L))
    }
}
