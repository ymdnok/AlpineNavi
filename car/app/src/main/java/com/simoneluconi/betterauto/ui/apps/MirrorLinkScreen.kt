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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.simoneluconi.betterauto.mirror.MirrorLinkCapture
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.Section

@Composable
fun MirrorLinkScreen(settings: LauncherSettings, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val phase by MirrorLinkCapture.phase.collectAsState()
    val frame by MirrorLinkCapture.frame.collectAsState()
    val capturedVisible by MirrorLinkCapture.capturedVisible.collectAsState()

    LaunchedEffect(phase) {
        if (phase == "stopped") settings.setSection(Section.APPS)
    }
    BackHandler {
        if (onBack != null) onBack() else {
            MirrorLinkCapture.stop(context)
            settings.setSection(Section.APPS)
        }
    }

    Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        when {
            !capturedVisible -> CarLabel(
                "共有元のアプリがスマホ画面に表示されていません",
                20.sp,
                Color.White,
                weight = FontWeight.Medium,
            )
            frame != null -> Image(
                bitmap = frame!!.asImageBitmap(),
                contentDescription = "moviLink app window",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
            phase == "active" -> CarLabel(
                "moviLinkの画面を待っています",
                20.sp,
                Color.White,
                weight = FontWeight.Medium,
            )
            else -> CarLabel(
                "moviLinkのアプリ画面を共有します",
                20.sp,
                Color.White,
                weight = FontWeight.Medium,
            )
        }
    }
}
