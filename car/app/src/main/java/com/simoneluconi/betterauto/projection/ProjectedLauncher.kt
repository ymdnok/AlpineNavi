package com.simoneluconi.betterauto.projection

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.simoneluconi.betterauto.ui.launcher.LauncherFocus
import com.simoneluconi.betterauto.ui.launcher.LauncherRoot

/**
 * BetterAuto's original car launcher, shown on its Android Auto virtual display.
 * AlpineNavi navigation screens and the ALPINE/KENWOOD themed dashboard are intentionally
 * not composed here. The phone preview uses the same neutral BetterAuto launcher without
 * registering itself as the active head-unit session.
 */
@Composable
fun ProjectedLauncher(
    focus: LauncherFocus,
    phonePreview: Boolean = false,
    initialAudioSection: String? = null,
    headUnitSession: Boolean = false,
) {
    LauncherRoot(
        modifier = Modifier.fillMaxSize(),
        focus = if (phonePreview) null else focus,
    )
}
