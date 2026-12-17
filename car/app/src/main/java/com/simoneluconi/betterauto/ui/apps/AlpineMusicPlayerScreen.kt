package com.simoneluconi.betterauto.ui.apps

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val PlayerWhite = Color(0xFFF7FAFF)
private val PlayerBlue = Color(0xFF168DD8)
private val PlayerLine = Color(0xFF8AABC5)

@Composable
fun AlpineMusicPlayerScreen(
    sourceTitle: String,
    title: String,
    album: String,
    artist: String,
    genre: String,
    collection: String,
    cover: ImageBitmap?,
    positionMs: Long,
    durationMs: Long,
    playing: Boolean,
    repeatMode: String,
    shuffleMode: String,
    topRightLabel: String = "↩",
    onTopLeft: (() -> Unit)? = null,
    onTopRight: () -> Unit,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onCollectionPrevious: () -> Unit,
    onCollectionNext: () -> Unit,
    onRepeat: () -> Unit,
    onShuffle: () -> Unit,
    onSearch: () -> Unit,
) {
    var clock by remember { mutableStateOf(SimpleDateFormat("H:mm", Locale.JAPAN).format(Date())) }
    LaunchedEffect(Unit) {
        while (true) {
            clock = SimpleDateFormat("H:mm", Locale.JAPAN).format(Date())
            delay(1000)
        }
    }
    val elapsed = if (positionMs < 0) 0L else positionMs
    val total = if (durationMs < 0) 0L else durationMs
    val timeText = "%02d'%02d\"".format(elapsed / 60000, (elapsed / 1000) % 60)
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF071A32), Color(0xFF0C477A), Color(0xFF06172B)))
        )
    ) {
        // Deep blue Alpine-style gradient and thin illuminated horizon lines.
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(54.dp).background(
                    Brush.horizontalGradient(listOf(Color(0xFF18232F), Color(0xFF123D68), Color(0xFF17232F)))
                ).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onTopLeft != null) {
                    Box(
                        Modifier.width(88.dp).height(46.dp).background(Color(0xFF254D73), RoundedCornerShape(3.dp))
                            .border(1.dp, PlayerLine, RoundedCornerShape(3.dp)).clickable(onClick = onTopLeft),
                        contentAlignment = Alignment.Center
                    ) { PlayerText("↩", 30, PlayerWhite, FontWeight.Bold) }
                }
                PlayerText(clock, 30, PlayerWhite, FontWeight.Normal, Modifier.padding(start = if (onTopLeft != null) 10.dp else 0.dp))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    PlayerText(sourceTitle, 22, PlayerWhite, FontWeight.SemiBold)
                    Box(Modifier.padding(top = 3.dp).fillMaxWidth(.55f).height(2.dp).background(
                        Brush.horizontalGradient(listOf(Color.Transparent, PlayerBlue, Color.Transparent))
                    ))
                    PlayerText("▣ 1", 12, Color.LightGray)
                }
                if (onTopLeft == null) {
                    Box(
                        Modifier.width(88.dp).height(46.dp).background(Color(0xFF254D73), RoundedCornerShape(3.dp))
                            .border(1.dp, PlayerLine, RoundedCornerShape(3.dp)).clickable(onClick = onTopRight),
                        contentAlignment = Alignment.Center
                    ) { PlayerText(topRightLabel, 30, PlayerWhite, FontWeight.Bold) }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(54.dp).fillMaxHeight().clickable(onClick = onPrevious), contentAlignment = Alignment.Center) {
                        PlayerText("≪", 42, Color(0xFF55C9FF), FontWeight.Bold)
                    }
                    Box(Modifier.weight(1f).fillMaxHeight().padding(5.dp), contentAlignment = Alignment.Center) {
                        if (cover != null) Image(
                            cover, "アルバムジャケット", Modifier.fillMaxSize(),
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit
                        )
                    }
                    Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 6.dp), verticalArrangement = Arrangement.Center) {
                        PlayerMetaRow("♫", title.ifBlank { "再生中の曲はありません" })
                        PlayerMetaRow("▣", album)
                        PlayerMetaRow("♟", artist)
                        PlayerMetaRow("◆", genre)
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                            Box(Modifier.weight(.45f).height(1.dp).background(PlayerLine))
                            PlayerText(timeText, 34, PlayerWhite, FontWeight.Normal, Modifier.padding(horizontal = 12.dp))
                            Box(Modifier.weight(1f).height(1.dp).background(PlayerLine))
                        }
                    }
                    Box(Modifier.width(54.dp).fillMaxHeight().clickable(onClick = onNext), contentAlignment = Alignment.Center) {
                        PlayerText("≫", 42, Color(0xFF55C9FF), FontWeight.Bold)
                    }
                }
                if (collection.isNotBlank()) {
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp)) {
                        PlayerText(collection, 13, Color(0xFFD6E8F7))
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().height(58.dp).background(
                    Brush.horizontalGradient(listOf(Color(0xFF1D2B3B), Color(0xFF164D7A), Color(0xFF1B2B3C)))
                ).border(1.dp, Color(0xFF6386A6), RoundedCornerShape(2.dp)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlayerButton("▶/Ⅱ", Modifier.weight(1.05f), onPlayPause)
                PlayerButton("◀", Modifier.weight(.65f), onPrevious)
                PlayerButton("◀", Modifier.weight(.55f), onCollectionPrevious)
                PlayerButton("グループ", Modifier.weight(1.1f), {})
                PlayerButton("▶", Modifier.weight(.55f), onCollectionNext)
                PlayerButton("▶", Modifier.weight(.65f), onNext)
                PlayerButton("↻ $repeatMode", Modifier.weight(1.0f), onRepeat)
                PlayerButton("⤨ $shuffleMode", Modifier.weight(1.0f), onShuffle)
                PlayerButton("⌕ サーチ", Modifier.weight(1.25f), onSearch)
                PlayerButton("≫", Modifier.weight(.75f), {})
            }
        }
    }
}

@Composable
private fun PlayerMetaRow(icon: String, value: String) {
    Row(
        Modifier.fillMaxWidth().height(43.dp).border(width = .5.dp, color = Color(0x557D9CB8)).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlayerText(icon, 20, Color(0xFFDCEAF6), FontWeight.Bold, Modifier.padding(end = 12.dp))
        PlayerText(value.ifBlank { " " }, 21, PlayerWhite, FontWeight.Medium, Modifier.weight(1f), maxLines = 1)
    }
}

@Composable
private fun PlayerButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.fillMaxHeight().clickable(onClick = onClick).border(width = .5.dp, color = Color(0x558DAAC4)),
        contentAlignment = Alignment.Center
    ) { PlayerText(label, 17, PlayerWhite, FontWeight.SemiBold) }
}

@Composable
private fun PlayerText(
    value: String,
    size: Int,
    color: Color,
    weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    BasicText(value, modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = color, fontSize = size.sp, fontWeight = weight))
}
