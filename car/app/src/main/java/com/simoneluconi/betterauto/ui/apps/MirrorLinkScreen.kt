package com.simoneluconi.betterauto.ui.apps

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.simoneluconi.betterauto.mirror.MirrorLinkCapture
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.Section

@Composable
fun MirrorLinkScreen(settings: LauncherSettings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    var showClock by remember { mutableStateOf(true) }
    var now by remember { mutableStateOf(SimpleDateFormat("H:mm", Locale.getDefault()).format(Date())) }
    LaunchedEffect(Unit) { while (true) { now = SimpleDateFormat("H:mm", Locale.getDefault()).format(Date()); delay(1000) } }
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
        CarLabel(
            if (showClock) now else "時計",
            18.sp,
            Color.White,
            modifier = Modifier.align(Alignment.TopStart).clickable { showClock = !showClock }.padding(18.dp),
            weight = FontWeight.Medium,
        )
    }
}
