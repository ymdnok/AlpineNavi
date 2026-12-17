package com.example.alpinenavi

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * State bridge for the ALPICar feature surface on the projected display.
 * A monotonically increasing return request is observed only by the projected
 * NaviScreen instance; the companion-phone NaviScreen must not own this action.
 */
object CarAudioPanelBridge {
    var section: String? by mutableStateOf(null)
        private set

    var audioMenuReturnRequest: Int by mutableIntStateOf(0)
        private set

    fun returnToAudioMenu() {
        section = null
        audioMenuReturnRequest += 1
    }

    fun open(section: String) {
        this.section = section
    }

    fun close() {
        section = null
    }
}
