package com.simoneluconi.betterauto.ui.apps

import android.graphics.Bitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simoneluconi.betterauto.mirror.MirrorLinkCapture
import com.simoneluconi.betterauto.projection.PhoneAppChoices
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors

private data class CarLaunchApp(val packageName: String, val label: String, val icon: Bitmap)

@Composable
fun AppsScreen(settings: LauncherSettings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val apps = remember(context) {
        PhoneAppChoices.installed(context).mapNotNull { packageName ->
            runCatching {
                val info = context.packageManager.getApplicationInfo(packageName, 0)
                CarLaunchApp(
                    packageName,
                    context.packageManager.getApplicationLabel(info).toString(),
                    context.packageManager.getApplicationIcon(info).toBitmap(128, 128)
                )
            }.getOrNull()
        }.sortedWith(compareBy<CarLaunchApp> { it.packageName != MirrorLinkCapture.MOVILINK_PACKAGE }.thenBy { it.label.lowercase() })
    }

    Column(
        modifier.fillMaxSize().background(colors.bg).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CarLabel("スマートフォンのアプリ", 24.sp, colors.text, weight = FontWeight.Bold)
        CarLabel("選んだアプリの画面だけを車載ディスプレイへ表示します。スマホ全体は共有しません。", 14.sp, colors.text2)
        if (apps.none { it.packageName == MirrorLinkCapture.MOVILINK_PACKAGE }) {
            Column(
                Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(colors.surface).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                CarLabel("moviLinkが未インストールです", 20.sp, colors.text, weight = FontWeight.Bold)
                CarLabel(
                    "添付のmoviLink XAPKをスマートフォンにインストールしてから、この一覧を開き直してください。",
                    15.sp, colors.text2, textAlign = TextAlign.Center
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 150.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(apps, key = { it.packageName }) { app ->
                    val isMoviLink = app.packageName == MirrorLinkCapture.MOVILINK_PACKAGE
                    Column(
                        Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(colors.surface)
                            .carClickable(
                                shape = RoundedCornerShape(12.dp),
                                label = if (isMoviLink) "moviLinkを車載画面に表示" else "${app.label}を車載画面に表示",
                                onClick = {
                                    settings.setSection(Section.MIRROR)
                                    MirrorLinkCapture.request(context, app.packageName, app.label)
                                }
                            )
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Image(app.icon.asImageBitmap(), contentDescription = app.label,
                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)))
                        CarLabel(app.label, 17.sp, colors.text,
                            weight = if (isMoviLink) FontWeight.Bold else FontWeight.Medium,
                            textAlign = TextAlign.Center)
                        if (isMoviLink) CarLabel("おすすめ", 12.sp, colors.accent, weight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
