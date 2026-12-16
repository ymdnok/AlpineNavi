package com.simoneluconi.betterauto.projection

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.mirror.MirrorLinkCapture

private val AlpineBlack = Color(0xFF101214)
private val AlpinePanel = Color(0xFF202428)
private val AlpineLine = Color(0xFF687078)
private val AlpineBlue = Color(0xFF1688C8)
private val AlpineWhite = Color(0xFFF4F5F6)

private enum class AudioPage(val label: String) {
    SOURCE("SOURCE"), MIRROR("MIRROR LINK"), BLUETOOTH("Bluetooth AUDIO"),
    SD("SD"), PHONE("電話帳"), DEV1("DEVELOPMENT"), DEV2("DEVELOPMENT")
}

/** ALPICar-only AUDIO surface. It deliberately does not compose Better Auto's LauncherRoot/screens. */
@Composable
fun CarAudioHome(onNavi: () -> Unit) {
    val context = LocalContext.current
    var page by remember { mutableStateOf(AudioPage.SOURCE) }
    val track by NowPlaying.track.collectAsStateWithLifecycle()
    val mirrorFrame by MirrorLinkCapture.frame.collectAsStateWithLifecycle()
    val mirrorPhase by MirrorLinkCapture.phase.collectAsStateWithLifecycle()

    DisposableEffect(Unit) {
        NowPlaying.acquire(context)
        onDispose { NowPlaying.release() }
    }

    Row(Modifier.fillMaxSize().background(AlpineBlack).padding(12.dp)) {
        Column(
            Modifier.width(190.dp).fillMaxHeight().background(AlpinePanel, RoundedCornerShape(5.dp))
                .border(1.dp, AlpineLine, RoundedCornerShape(5.dp)).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("AUDIO", color = AlpineWhite, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().padding(10.dp))
            AudioPage.values().forEach { item ->
                val selected = page == item
                Row(
                    Modifier.fillMaxWidth().height(54.dp)
                        .background(if (selected) AlpineBlue else Color.Transparent, RoundedCornerShape(3.dp))
                        .border(1.dp, if (selected) AlpineWhite else AlpineLine, RoundedCornerShape(3.dp))
                        .clickable { page = item }.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(item.label, color = AlpineWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().height(50.dp).background(Color(0xFF30363B), RoundedCornerShape(3.dp))
                .clickable(onClick = onNavi), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                Text("NAVI", color = AlpineWhite, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(
            Modifier.weight(1f).fillMaxHeight().background(Color(0xFF171A1D), RoundedCornerShape(5.dp))
                .border(1.dp, AlpineLine, RoundedCornerShape(5.dp)).padding(20.dp)
        ) {
            Text(page.label, color = AlpineWhite, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            when (page) {
                AudioPage.SOURCE -> {
                    Text("音源を選択", color = AlpineWhite, fontSize = 20.sp)
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SourceTile("Bluetooth AUDIO") { page = AudioPage.BLUETOOTH }
                        SourceTile("SD") { page = AudioPage.SD }
                        SourceTile("電話") { page = AudioPage.PHONE }
                    }
                }
                AudioPage.BLUETOOTH -> {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (track?.art != null) {
                            Image(track!!.art!!, null, Modifier.size(190.dp))
                        } else {
                            Box(Modifier.size(190.dp).background(AlpinePanel), contentAlignment = Alignment.Center) {
                                Text("ALPINE", color = AlpineLine, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.width(24.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track?.title?.ifBlank { "再生中の曲はありません" } ?: "再生中の曲はありません",
                                color = AlpineWhite, fontSize = 25.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                            Text(track?.artist.orEmpty(), color = Color.LightGray, fontSize = 19.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track?.album.orEmpty(), color = Color.Gray, fontSize = 16.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        AudioControl("前へ") { NowPlaying.previous() }
                        AudioControl(if (track?.playing == true) "一時停止" else "再生") { NowPlaying.playPause() }
                        AudioControl("次へ") { NowPlaying.next() }
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(if (track == null) "スマートフォンで音楽アプリを再生すると、曲情報が表示されます。" else "接続中：${track?.appLabel}",
                        color = Color.LightGray, fontSize = 15.sp)
                }
                AudioPage.MIRROR -> {
                    if (mirrorFrame != null) {
                        Image(mirrorFrame!!.asImageBitmap(), "Mirror Link", Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                    } else {
                        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black), contentAlignment = Alignment.Center) {
                            Text(if (mirrorPhase == "stopped") "Mirror Link は停止中です" else "スマートフォンの画面接続を待っています",
                                color = AlpineWhite, fontSize = 20.sp)
                        }
                    }
                }
                AudioPage.SD -> {
                    Text("SDカードの音楽", color = AlpineWhite, fontSize = 22.sp)
                    Spacer(Modifier.height(12.dp))
                    Text("SD音源のライブラリ・選曲・再生機能をこのALPINE専用画面へ移行中です。",
                        color = Color.LightGray, fontSize = 17.sp)
                }
                AudioPage.PHONE -> {
                    Text("電話帳", color = AlpineWhite, fontSize = 22.sp)
                    Spacer(Modifier.height(12.dp))
                    Text("連絡先・発着信機能を利用する画面です。", color = Color.LightGray, fontSize = 17.sp)
                }
                AudioPage.DEV1, AudioPage.DEV2 -> {
                    Text("開発機能", color = Color.LightGray, fontSize = 18.sp)
                }
            }
        }
    }
}

@Composable
private fun SourceTile(label: String, onClick: () -> Unit) {
    Box(Modifier.width(190.dp).height(110.dp).background(AlpinePanel, RoundedCornerShape(4.dp))
        .border(1.dp, AlpineLine, RoundedCornerShape(4.dp)).clickable(onClick = onClick).padding(12.dp),
        contentAlignment = Alignment.Center) {
        Text(label, color = AlpineWhite, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun AudioControl(label: String, onClick: () -> Unit) {
    Box(Modifier.width(145.dp).height(58.dp).background(AlpinePanel, RoundedCornerShape(4.dp))
        .border(1.dp, AlpineLine, RoundedCornerShape(4.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center) {
        Text(label, color = AlpineWhite, fontSize = 19.sp, fontWeight = FontWeight.Bold)
    }
}


@Composable
private fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = AlpineWhite,
    fontSize: androidx.compose.ui.unit.TextUnit = 16.sp,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    BasicText(
        text = text,
        modifier = modifier,
        maxLines = maxLines,
        overflow = overflow,
        style = TextStyle(color = color, fontSize = fontSize, fontWeight = fontWeight),
    )
}
