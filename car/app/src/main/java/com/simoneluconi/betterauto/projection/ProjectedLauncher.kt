package com.simoneluconi.betterauto.projection

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.simoneluconi.betterauto.ui.launcher.LauncherFocus
import com.simoneluconi.betterauto.ui.launcher.LauncherRoot

/** The car display uses BetterAuto's standard launcher. */
@Composable
fun ProjectedLauncher(focus: LauncherFocus, phonePreview: Boolean = false, initialAudioSection: String? = null, headUnitSession: Boolean = false) {
    LauncherRoot(modifier = Modifier.fillMaxSize(), focus = focus)
}
