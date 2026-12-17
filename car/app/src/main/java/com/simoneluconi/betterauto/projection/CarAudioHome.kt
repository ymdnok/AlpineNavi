package com.simoneluconi.betterauto.projection

import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.focus.FocusRequester
import com.simoneluconi.betterauto.phone.Calls
import com.simoneluconi.betterauto.ui.phone.CallScreen
import com.simoneluconi.betterauto.ui.phone.CallPill
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.ui.apps.SdAudioScreen
import com.simoneluconi.betterauto.ui.apps.AlpineMusicPlayerScreen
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
fun CarAudioHome(onNavi: () -> Unit, initialSection: String? = null) {
    val context = LocalContext.current
    // Each projected AUDIO section is mounted with its own initial page.
    // Do not keep a previous PHONE/SD/MUSIC page alive across source changes.
    var page by remember(initialSection) {
        mutableStateOf(
            when (initialSection) {
                "MIRROR" -> AudioPage.MIRROR
                "MUSIC" -> AudioPage.BLUETOOTH
                "SD" -> AudioPage.SD
                "PHONE" -> AudioPage.PHONE
                "DEV1" -> AudioPage.DEV1
                "DEV2" -> AudioPage.DEV2
                else -> AudioPage.SOURCE
            }
        )
    }
    var showMediaSearch by remember { mutableStateOf(false) }
    var mediaSearchQuery by remember { mutableStateOf("") }
    var btShuffleMode by remember { mutableStateOf(0) }
    var btRepeatMode by remember { mutableStateOf(0) }
    val returnToAudioMenu = {
        showMediaSearch = false
        mediaSearchQuery = ""
        onNavi()
    }
    val track by NowPlaying.track.collectAsStateWithLifecycle()
    val mirrorFrame by MirrorLinkCapture.frame.collectAsStateWithLifecycle()
    val mirrorPhase by MirrorLinkCapture.phase.collectAsStateWithLifecycle()
    val currentCall by Calls.current.collectAsStateWithLifecycle()
    val callMinimized by Calls.minimized.collectAsStateWithLifecycle()
    val callFocus = remember { FocusRequester() }

    DisposableEffect(Unit) {
        NowPlaying.acquire(context)
        onDispose { NowPlaying.release() }
    }

    Box(Modifier.fillMaxSize().background(AlpineBlack)) {
    Column(Modifier.fillMaxSize().background(AlpineBlack)) {
        if (page != AudioPage.BLUETOOTH && page != AudioPage.SD && page != AudioPage.MIRROR) {
        Row(
            Modifier.fillMaxWidth().height(66.dp)
                .background(Color(0xFF252A2E))
                .border(width = 1.dp, color = AlpineLine),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (page == AudioPage.SOURCE) {
                Spacer(Modifier.width(20.dp))
            } else {
                Box(
                    Modifier.padding(start = 10.dp).size(width = 82.dp, height = 44.dp)
                        .background(Color(0xFF3A4147), RoundedCornerShape(3.dp))
                        .border(1.dp, Color(0xFF92999E), RoundedCornerShape(3.dp))
                        .clickable { returnToAudioMenu() },
                    contentAlignment = Alignment.Center
                ) { Text("↩", color = AlpineWhite, fontSize = 34.sp, fontWeight = FontWeight.Bold) }
            }
            if (page == AudioPage.MIRROR) {
                Spacer(Modifier.weight(1f))
            } else {
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("ALPINE", color = AlpineWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(if (page == AudioPage.SOURCE) "AUDIO SOURCE" else page.label,
                        color = Color(0xFFB5BBC0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (page == AudioPage.SOURCE) {
                Box(
                    Modifier.padding(end = 14.dp).size(width = 82.dp, height = 44.dp)
                        .background(Color(0xFF3A4147), RoundedCornerShape(3.dp))
                        .border(1.dp, Color(0xFF92999E), RoundedCornerShape(3.dp))
                        .clickable { returnToAudioMenu() },
                    contentAlignment = Alignment.Center
                ) { Text("↩", color = AlpineWhite, fontSize = 34.sp, fontWeight = FontWeight.Bold) }
            } else {
                Spacer(Modifier.width(14.dp))
            }
        }
        }
        Box(Modifier.weight(1f).fillMaxWidth().then(if (page == AudioPage.BLUETOOTH || page == AudioPage.SD || page == AudioPage.MIRROR) Modifier else Modifier.padding(12.dp))) {
            Column(
                Modifier.fillMaxSize().then(
                    if (page == AudioPage.BLUETOOTH || page == AudioPage.SD) Modifier
                    else Modifier.background(Color(0xFF171A1D), RoundedCornerShape(4.dp))
                        .border(1.dp, AlpineLine, RoundedCornerShape(4.dp)).padding(18.dp)
                )
            ) {
            when (page) {
                AudioPage.SOURCE -> {
                    Text("音源を選択", color = AlpineWhite, fontSize = 20.sp)
                    Spacer(Modifier.height(14.dp))
                    Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SourceTile("MIRROR LINK", "↗", Modifier.weight(1f)) { page = AudioPage.MIRROR }
                            SourceTile("Bluetooth AUDIO", "ᛒ", Modifier.weight(1f)) { page = AudioPage.BLUETOOTH }
                            SourceTile("SD", "SD", Modifier.weight(1f)) { page = AudioPage.SD }
                        }
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SourceTile("電話帳", "☎", Modifier.weight(1f)) { page = AudioPage.PHONE }
                            SourceTile("DEVELOPMENT", "⚙", Modifier.weight(1f)) { page = AudioPage.DEV1 }
                            SourceTile("DEVELOPMENT", "⚙", Modifier.weight(1f)) { page = AudioPage.DEV2 }
                        }
                    }
                }
                AudioPage.BLUETOOTH -> {
                    val activeTrack = track
                    val now = android.os.SystemClock.elapsedRealtime()
                    AlpineMusicPlayerScreen(
                        sourceTitle = "BT AUDIO",
                        title = activeTrack?.title.orEmpty(),
                        album = activeTrack?.album.orEmpty(),
                        artist = activeTrack?.artist.orEmpty(),
                        genre = "",
                        collection = activeTrack?.playlist.orEmpty(),
                        cover = activeTrack?.art,
                        positionMs = activeTrack?.positionAt(now) ?: 0L,
                        durationMs = activeTrack?.durationMs ?: 0L,
                        playing = activeTrack?.playing == true,
                        repeatMode = listOf("OFF", "GROUP", "ALL", "OFF")[btRepeatMode],
                        shuffleMode = listOf("OFF", "GROUP", "ALL")[btShuffleMode],
                        topRightLabel = "↩",
                        onTopLeft = returnToAudioMenu,
                        onTopRight = {},
                        onPlayPause = { NowPlaying.playPause() },
                        onPrevious = { NowPlaying.previous() },
                        onNext = { NowPlaying.next() },
                        onCollectionPrevious = {
                            val queue = activeTrack?.queue.orEmpty()
                            val groups = queue.map { it.subtitle }.distinct()
                            if (groups.isNotEmpty()) {
                                val currentSubtitle = queue.getOrNull(activeTrack?.activeQueueId?.toInt() ?: -1)?.subtitle
                                val current = groups.indexOf(currentSubtitle).coerceAtLeast(0)
                                val target = groups[(current - 1 + groups.size) % groups.size]
                                val id = queue.indexOfFirst { it.subtitle == target }
                                if (id >= 0) NowPlaying.skipToQueueItem(id.toLong())
                            }
                        },
                        onCollectionNext = {
                            val queue = activeTrack?.queue.orEmpty()
                            val groups = queue.map { it.subtitle }.distinct()
                            if (groups.isNotEmpty()) {
                                val currentSubtitle = queue.getOrNull(activeTrack?.activeQueueId?.toInt() ?: -1)?.subtitle
                                val current = groups.indexOf(currentSubtitle).coerceAtLeast(0)
                                val target = groups[(current + 1) % groups.size]
                                val id = queue.indexOfFirst { it.subtitle == target }
                                if (id >= 0) NowPlaying.skipToQueueItem(id.toLong())
                            }
                        },
                        onRepeat = {
                            btRepeatMode = (btRepeatMode + 1) % 4
                            NowPlaying.setRepeatMode(btRepeatMode)
                        },
                        onShuffle = {
                            btShuffleMode = (btShuffleMode + 1) % 3
                            NowPlaying.setShuffleEnabled(btShuffleMode != 0)
                        },
                        onSearch = { showMediaSearch = true },
                    )
                }
                AudioPage.MIRROR -> {
                    var mirrorControlsVisible by remember { mutableStateOf(true) }
                    var mirrorRevealToken by remember { mutableStateOf(0) }
                    LaunchedEffect(mirrorPhase, mirrorRevealToken) {
                        if (mirrorPhase == "active") {
                            mirrorControlsVisible = true
                            delay(3000)
                            mirrorControlsVisible = false
                        } else {
                            mirrorControlsVisible = true
                        }
                    }
                    Box(
                        Modifier.fillMaxSize().background(Color.Black)
                            .clickable {
                                if (mirrorPhase == "active") {
                                    mirrorControlsVisible = true
                                    mirrorRevealToken++
                                }
                            }
                    ) {
                        if (mirrorFrame != null) {
                            Image(
                                mirrorFrame!!.asImageBitmap(),
                                "Mirror Link",
                                Modifier.fillMaxSize(),
                                contentScale = androidx.compose.ui.layout.ContentScale.FillBounds
                            )
                        } else {
                            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                                Text(
                                    when (mirrorPhase) {
                                        "requesting" -> "画面共有の許可を確認しています"
                                        "active" -> "画面を取得しています"
                                        "stopped" -> "Mirror Link は停止中です"
                                        else -> "スマートフォンの画面を車載画面に表示します"
                                    },
                                    color = AlpineWhite,
                                    fontSize = 20.sp
                                )
                            }
                        }
                        if (mirrorControlsVisible) {
                            Box(Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 22.dp)) {
                                AudioControl(
                                    if (mirrorPhase == "active") "■" else if (mirrorPhase == "requesting") "…" else "◉"
                                ) {
                                    if (mirrorPhase == "active") MirrorLinkCapture.stop(context)
                                    else if (mirrorPhase != "requesting") MirrorLinkCapture.request(context)
                                    mirrorControlsVisible = true
                                    mirrorRevealToken++
                                }
                            }
                            Box(Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 12.dp)
                                .size(width = 82.dp, height = 44.dp)
                                .background(Color(0xFF3A4147), RoundedCornerShape(3.dp))
                                .border(1.dp, Color(0xFF92999E), RoundedCornerShape(3.dp))
                                .clickable { returnToAudioMenu() },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("↩", color = AlpineWhite, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                AudioPage.SD -> {
                    SdAudioScreen(Modifier.fillMaxSize(), onBack = returnToAudioMenu)
                }
                AudioPage.PHONE -> {
                    CarPhoneBookPanel(Modifier.fillMaxSize())
                }
                AudioPage.DEV1, AudioPage.DEV2 -> {
                    Text("開発機能", color = Color.LightGray, fontSize = 18.sp)
                }
            }
            }
        }
    }
    if (showMediaSearch && page == AudioPage.BLUETOOTH) {
        Box(Modifier.fillMaxSize().background(Color(0xE9000B18)), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxWidth(.78f).background(Color(0xFF152D43), RoundedCornerShape(8.dp))
                .border(1.dp, Color(0xFF62B9EA), RoundedCornerShape(8.dp)).padding(20.dp)) {
                Text("曲を検索", color = AlpineWhite, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(14.dp))
                Box(Modifier.fillMaxWidth().background(Color(0xFF071A2A), RoundedCornerShape(4.dp))
                    .border(1.dp, Color(0xFF7698B5), RoundedCornerShape(4.dp)).padding(14.dp)) {
                    if (mediaSearchQuery.isEmpty()) Text("曲名・アーティスト・プレイリスト", color = Color.LightGray, fontSize = 18.sp)
                    BasicTextField(
                        value = mediaSearchQuery,
                        onValueChange = { mediaSearchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(color = AlpineWhite, fontSize = 20.sp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f).height(48.dp).background(Color(0xFF39434B), RoundedCornerShape(4.dp))
                        .clickable { showMediaSearch = false; mediaSearchQuery = "" }, contentAlignment = Alignment.Center) {
                        Text("戻る", color = AlpineWhite, fontSize = 18.sp)
                    }
                    Box(Modifier.weight(1f).height(48.dp).background(Color(0xFF176FA8), RoundedCornerShape(4.dp))
                        .clickable {
                            if (mediaSearchQuery.isNotBlank()) NowPlaying.playFromSearch(mediaSearchQuery.trim())
                            showMediaSearch = false
                        }, contentAlignment = Alignment.Center) {
                        Text("検索", color = AlpineWhite, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
    if (currentCall != null && !callMinimized) {
        CallScreen(currentCall!!, callFocus, Modifier.fillMaxSize())
    } else if (currentCall != null) {
        Box(Modifier.align(Alignment.TopEnd).padding(top = 72.dp, end = 16.dp)) {
            CallPill(currentCall!!)
        }
    }
    }

}

@Composable
private fun SourceTile(label: String, logo: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.fillMaxHeight()
            .background(Color(0xFF252B30), RoundedCornerShape(4.dp))
            .border(1.5.dp, Color(0xFF92999E), RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier.size(74.dp)
                .background(Color(0xFF111518), RoundedCornerShape(3.dp))
                .border(1.dp, Color(0xFF596168), RoundedCornerShape(3.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(logo, color = if (label == "Bluetooth AUDIO") Color(0xFFFFB23F) else AlpineWhite,
                fontSize = if (logo == "SD") 27.sp else 38.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        Text(label, color = AlpineWhite, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AudioControl(symbol: String, onClick: () -> Unit) {
    Box(
        Modifier.size(88.dp)
            .background(Color(0xFF30373C), CircleShape)
            .border(1.5.dp, Color(0xFFB2B8BC), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(symbol, color = AlpineWhite, fontSize = 31.sp, fontWeight = FontWeight.Bold)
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
