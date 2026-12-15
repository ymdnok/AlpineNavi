package com.simoneluconi.betterauto.ui.apps

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.simoneluconi.betterauto.mirror.MirrorLinkCapture
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.Section

@Composable
fun MirrorLinkScreen(settings: LauncherSettings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val phase by MirrorLinkCapture.phase.collectAsState()
    val frame by MirrorLinkCapture.frame.collectAsState()
    LaunchedEffect(phase) {
        if (phase == "stopped") settings.setSection(Section.APPS)
    }
    BackHandler {
        MirrorLinkCapture.stop(context)
        settings.setSection(Section.APPS)
    }
    Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        frame?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = "Mirror Link",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }
    }
}
