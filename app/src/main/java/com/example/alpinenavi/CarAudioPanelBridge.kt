package com.example.alpinenavi

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Requests the car-only AUDIO launcher on the head unit's existing projected display.
 * The phone ALPINAVI never sets this state, so its legacy menu remains unchanged.
 */
object CarAudioPanelBridge {
    var section: String? by mutableStateOf(null)
        private set

    fun open(section: String) {
        this.section = section
    }

    fun close() {
        section = null
    }
}
