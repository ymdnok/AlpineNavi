package com.simoneluconi.betterauto.ui.apps

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import com.simoneluconi.betterauto.mirror.MirrorLinkPermissionActivity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.launcher.contentFocus
import com.simoneluconi.betterauto.ui.theme.LocalCarColors

/**
 * ALPICar's AUDIO hub. Keep this separate from the phone-app chooser: the six fixed source tiles
 * are the driver's entry points for Mirror Link, Bluetooth audio, SD and phone features.
 */
@Composable
fun AppsScreen(settings: LauncherSettings, modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    val context = LocalContext.current
    Column(
        modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.weight(1f).fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AudioHubTile("Mirror Link", CarIcons.Smartphone, 0xFF36DCCB, Modifier.weight(1f), true) {
                settings.setSection(Section.MIRROR)
                context.startActivity(Intent(context, MirrorLinkPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            AudioHubTile("Bluetooth AUDIO", CarIcons.Music, 0xFFCB65E8, Modifier.weight(1f)) {
                settings.setMusicPanel(false)
                settings.setSection(Section.MUSIC)
            }
            AudioHubTile("SD", CarIcons.Album, 0xFF2685FF, Modifier.weight(1f)) {
                settings.setSection(Section.SD)
            }
        }
        Row(Modifier.weight(1f).fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AudioHubTile("電話帳", CarIcons.Phone, 0xFF2CCB75, Modifier.weight(1f)) {
                settings.setSection(Section.PHONE)
            }
            AudioHubTile("開発中", null, 0xFFFF454B, Modifier.weight(1f), enabled = false) {}
            AudioHubTile("開発中", null, 0xFFE7EAF0, Modifier.weight(1f), enabled = false) {}
        }
    }
}

@Composable
private fun AudioHubTile(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    accent: Long,
    modifier: Modifier = Modifier,
    first: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .contentFocus(first)
            .clip(shape)
            .background(colors.surface)
            .then(if (enabled) Modifier.carClickable(shape, label, onClick = onClick) else Modifier)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(76.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.bg),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) CarIcon(icon, androidx.compose.ui.graphics.Color(accent), Modifier.size(48.dp))
        }
        CarLabel(
            label, 20.sp,
            if (enabled) colors.text else colors.text2,
            weight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}


/** Shared icon used by the remaining phone-app surfaces and the app rail. */
@Composable
fun AppIcon(icon: ImageBitmap, phone: Boolean, size: Int = 64) {
    val colors = LocalCarColors.current
    if (!phone) {
        Image(icon, contentDescription = null, modifier = Modifier.size(size.dp).clip(RoundedCornerShape((size / 2).dp)))
        return
    }
    Box(Modifier.size(size.dp)) {
        Image(icon, contentDescription = null, modifier = Modifier.size(size.dp).clip(RoundedCornerShape((size / 4).dp)))
        Box(
            Modifier.align(Alignment.BottomEnd).size((size * 0.42f).dp)
                .background(colors.surface2, RoundedCornerShape(50))
                .padding((size * 0.08f).dp),
            contentAlignment = Alignment.Center,
        ) {
            CarIcon(CarIcons.Smartphone, colors.text, Modifier.fillMaxSize())
        }
    }
}
