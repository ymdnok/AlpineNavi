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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simoneluconi.betterauto.mirror.MirrorLinkCapture
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.ui.CarLabel
import kotlinx.coroutines.delay

@Composable
fun MirrorLinkScreen(settings: LauncherSettings, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    var controlsVisible by remember { mutableStateOf(true) }
    var revealToken by remember { mutableStateOf(0) }
    val phase by MirrorLinkCapture.phase.collectAsState()
    val frame by MirrorLinkCapture.frame.collectAsState()
    val contentVisible by MirrorLinkCapture.contentVisible.collectAsState()
    val targetLabel by MirrorLinkCapture.targetLabel.collectAsState()

    LaunchedEffect(phase, revealToken) {
        if (phase == "active") { controlsVisible = true; delay(2500); controlsVisible = false }
        else controlsVisible = true
    }
    LaunchedEffect(phase) {
        if (phase == "stopped" || phase == "not_installed" || phase == "unsupported") {
            delay(500)
            settings.setSection(Section.APPS)
        }
    }
    BackHandler {
        MirrorLinkCapture.stop(context)
        if (onBack != null) onBack() else settings.setSection(Section.APPS)
    }
    Box(modifier.fillMaxSize().background(Color.Black).clickable {
        controlsVisible = true
        revealToken++
    }) {
        if (frame != null && contentVisible) {
            Image(frame!!.asImageBitmap(), targetLabel, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CarLabel(
                    when {
                        phase == "requesting" -> "Androidの画面で $targetLabel のみを選択してください"
                        phase == "active" && !contentVisible -> "$targetLabel を前面に戻すと表示が再開します"
                        phase == "active" -> "$targetLabel の画面を取得しています"
                        else -> "$targetLabel のアプリ画面だけを車載画面に表示します"
                    },
                    20.sp, Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
        if (controlsVisible) {
            Box(Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 22.dp)
                .clickable {
                    if (phase == "active") MirrorLinkCapture.stop(context) else MirrorLinkCapture.request(context)
                    controlsVisible = true
                    revealToken++
                }) {
                CarLabel(if (phase == "active") "共有停止" else "アプリ共有", 18.sp, Color.White, weight = FontWeight.Bold)
            }
            Box(Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 14.dp).clickable {
                MirrorLinkCapture.stop(context)
                if (onBack != null) onBack() else settings.setSection(Section.APPS)
            }) {
                CarLabel("戻る", 18.sp, Color.White, weight = FontWeight.Bold)
            }
        }
    }
}
