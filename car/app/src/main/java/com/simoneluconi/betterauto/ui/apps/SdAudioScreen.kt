package com.simoneluconi.betterauto.ui.apps

import android.Manifest
import android.content.ContentUris
import android.media.MediaPlayer
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberUpdatedState
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors

private data class SdTrack(val id: Long, val title: String, val artist: String, val album: String, val albumId: Long)
private fun formatSdTime(ms: Int): String = "%d:%02d".format(ms / 60000, (ms / 1000) % 60)

@Composable
fun SdAudioScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) }
    var tracks by remember { mutableStateOf(emptyList<SdTrack>()) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var playingId by remember { mutableStateOf<Long?>(null) }
    var playingTitle by remember { mutableStateOf("SD") }
    var playingPosition by remember { mutableStateOf(0) }
    var duration by remember { mutableStateOf(0) }
    var cover by remember { mutableStateOf<Bitmap?>(null) }
    var showGroups by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showSearchResults by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var prepared by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    val currentPlayer by rememberUpdatedState(player)
    DisposableEffect(Unit) { onDispose { runCatching { currentPlayer?.release() }; player = null } }
    LaunchedEffect(granted) {
        if (!granted) return@LaunchedEffect
        loadError = null
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val found = mutableListOf<SdTrack>()
                val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID)
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                    null, "${MediaStore.Audio.Media.DATE_ADDED} DESC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                    while (cursor.moveToNext()) found += SdTrack(
                        cursor.getLong(idCol), cursor.getString(titleCol) ?: "",
                        cursor.getString(artistCol) ?: "", cursor.getString(albumCol) ?: "",
                        cursor.getLong(albumIdCol)
                    )
                }
                found
            }
        }
        result.onSuccess { tracks = it }
            .onFailure {
                Log.e("ALPICarSD", "MediaStore audio query failed", it)
                tracks = emptyList()
                loadError = "音楽一覧を読み込めませんでした。権限を確認してください。"
            }
    }
    LaunchedEffect(player, playingId) {
        while (player != null) {
            runCatching {
                duration = player?.duration ?: 0
                playingPosition = player?.currentPosition ?: 0
            }
            kotlinx.coroutines.delay(500)
        }
    }
    LaunchedEffect(playingId, tracks) {
        val current = tracks.firstOrNull { it.id == playingId }
        cover = if (current == null || current.albumId <= 0L) null else runCatching {
            context.contentResolver.openInputStream(Uri.parse("content://media/external/audio/albumart/${current.albumId}"))?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
    }
    fun playTrack(selected: SdTrack) {
        runCatching {
            runCatching { player?.reset(); player?.release() }
            player = null
            prepared = false
            playingId = selected.id
            playingTitle = selected.title
            playingPosition = 0
            duration = 0
            loadError = null
            val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, selected.id)
            val nextPlayer = MediaPlayer()
            player = nextPlayer
            nextPlayer.setOnPreparedListener { media ->
                if (player !== media) return@setOnPreparedListener
                prepared = true
                duration = runCatching { media.duration }.getOrDefault(0)
                runCatching { media.start() }.onFailure {
                    Log.e("ALPICarSD", "Unable to start audio: ${selected.id}", it)
                    loadError = "この音楽ファイルを再生できません。"
                }
            }
            nextPlayer.setOnCompletionListener { media ->
                if (player !== media) return@setOnCompletionListener
                val index = tracks.indexOfFirst { it.id == selected.id }
                tracks.getOrNull(index + 1)?.let { playTrack(it) } ?: run {
                    playingId = null
                    prepared = false
                }
            }
            nextPlayer.setOnErrorListener { media, what, extra ->
                Log.e("ALPICarSD", "MediaPlayer error for ${selected.id}: what=$what extra=$extra")
                runCatching { media.reset(); media.release() }
                if (player === media) player = null
                prepared = false
                playingId = null
                loadError = "この音楽ファイルを再生できません。"
                true
            }
            nextPlayer.setDataSource(context, uri)
            nextPlayer.prepareAsync()
        }.onFailure {
            Log.e("ALPICarSD", "Unable to prepare audio: ${selected.id}", it)
            runCatching { player?.release() }
            player = null
            prepared = false
            playingId = null
            playingTitle = "再生できません"
            loadError = "この音楽ファイルを再生できません。"
        }
    }
    val isPlaying = runCatching { player?.isPlaying == true }.getOrDefault(false)

    Box(modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(18.dp)).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            if (cover != null) Image(bitmap = cover!!.asImageBitmap(), contentDescription = "アルバムアート", modifier = Modifier.size(150.dp), contentScale = ContentScale.Crop)
            else Column(Modifier.size(150.dp).background(androidx.compose.ui.graphics.Color.White, RoundedCornerShape(8.dp)), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                CarIcon(CarIcons.Music, androidx.compose.ui.graphics.Color.DarkGray, Modifier.size(64.dp))
                CarLabel("SD", 19.sp, androidx.compose.ui.graphics.Color.DarkGray, weight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f).padding(start = 18.dp)) {
                CarLabel("SD", 16.sp, colors.text2, weight = FontWeight.Bold)
                CarLabel(playingTitle, 24.sp, colors.text, weight = FontWeight.ExtraBold, maxLines = 2)
                CarLabel(tracks.firstOrNull { it.id == playingId }?.artist ?: "", 17.sp, colors.text2, maxLines = 1)
                CarLabel(tracks.firstOrNull { it.id == playingId }?.album ?: "", 15.sp, colors.text2, maxLines = 1)
                val seekFraction = if (duration > 0) (playingPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp)
                        .background(colors.text2.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                        .pointerInput(duration) {
                            detectTapGestures { point ->
                                if (duration > 0 && size.width > 0) {
                                    playingPosition = (point.x / size.width * duration).toInt().coerceIn(0, duration)
                                    runCatching { player?.seekTo(playingPosition) }
                                }
                            }
                        }
                        .pointerInput(duration) {
                            detectDragGestures(onDragStart = { point ->
                                if (duration > 0 && size.width > 0) {
                                    playingPosition = (point.x / size.width * duration).toInt().coerceIn(0, duration)
                                    runCatching { player?.seekTo(playingPosition) }
                                }
                            }, onDrag = { change, _ ->
                                change.consume()
                                if (duration > 0 && size.width > 0) {
                                    playingPosition = (change.position.x / size.width * duration).toInt().coerceIn(0, duration)
                                    runCatching { player?.seekTo(playingPosition) }
                                }
                            })
                        }
                        .height(8.dp)
                ) {
                    Row(Modifier.fillMaxWidth(seekFraction).background(colors.focus, RoundedCornerShape(8.dp))) {}
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    CarLabel(formatSdTime(playingPosition), 14.sp, colors.text2)
                    CarLabel(formatSdTime(duration), 14.sp, colors.text2)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            CarIcon(CarIcons.Previous, colors.text, Modifier.size(48.dp).carClickable(RoundedCornerShape(50), "前の曲") {
                val index = tracks.indexOfFirst { it.id == playingId }
                tracks.getOrNull((index - 1).coerceAtLeast(0))?.let { playTrack(it) }
            })
            CarIcon(if (isPlaying) CarIcons.Pause else CarIcons.Play, colors.text, Modifier.padding(horizontal = 36.dp).size(58.dp).carClickable(RoundedCornerShape(50), "再生/停止") {
                val active = player
                if (active != null && prepared) runCatching { if (active.isPlaying) active.pause() else active.start() }
            })
            CarIcon(CarIcons.Next, colors.text, Modifier.size(48.dp).carClickable(RoundedCornerShape(50), "次の曲") {
                val index = tracks.indexOfFirst { it.id == playingId }
                tracks.getOrNull(index + 1)?.let { playTrack(it) }
            })
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.weight(1f).background(if (showGroups) colors.focus else colors.surface, RoundedCornerShape(12.dp))
                .carClickable(RoundedCornerShape(12.dp), "グループ表示") { showGroups = !showGroups }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                CarLabel(if (showGroups) "曲一覧に戻る" else "グループ", 17.sp, colors.text, weight = FontWeight.Bold)
            }
            Row(Modifier.weight(1f).background(colors.surface, RoundedCornerShape(12.dp))
                .carClickable(RoundedCornerShape(12.dp), "曲を検索") { showSearch = !showSearch; showGroups = false; if (!showSearch) searchQuery = "" }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                CarLabel(if (showSearch) "検索を閉じる" else "検索", 17.sp, colors.text, weight = FontWeight.Bold)
            }
        }
        if (!granted) {
            CarLabel("音楽ファイルへのアクセスを許可してください", 20.sp, colors.text)
            Row(Modifier.background(colors.surface, RoundedCornerShape(12.dp)).carClickable(RoundedCornerShape(12.dp), "許可する") { request.launch(permission) }.padding(horizontal = 24.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) { CarLabel("許可する", 18.sp, colors.text, weight = FontWeight.Bold) }
         } else if (tracks.isEmpty()) {
            CarLabel(loadError ?: "SDカード内に音楽ファイルがありません", 20.sp, colors.text2)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val groups = tracks.groupBy { it.album.ifBlank { it.artist.ifBlank { "不明" } } }
                if (showGroups) {
                    items(groups.keys.toList(), key = { it }) { group ->
                        val first = groups[group]?.firstOrNull()
                        Row(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(14.dp))
                            .carClickable(RoundedCornerShape(14.dp), group) { first?.let { selected ->
                                playTrack(selected)
                            } }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                CarLabel(group, 19.sp, colors.text, weight = FontWeight.Bold, maxLines = 1)
                                CarLabel("${first?.artist.orEmpty()} ・ ${groups[group]?.size ?: 0}曲", 15.sp, colors.text2, maxLines = 1)
                            }
                        }
                    }
                } else {
                val visibleTracks = if (showSearch) tracks.filter { t -> val q = searchQuery.trim(); q.isEmpty() || t.title.contains(q, true) || t.artist.contains(q, true) || t.album.contains(q, true) } else tracks
                items(visibleTracks, key = { it.id }) { track ->
                    Row(
                        Modifier.fillMaxWidth().background(if (playingId == track.id) colors.focus.copy(alpha = .2f) else colors.surface, RoundedCornerShape(14.dp))
                            .carClickable(RoundedCornerShape(14.dp), track.title) {
                                playTrack(track)
                            }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            CarLabel(track.title, 19.sp, colors.text, weight = FontWeight.Bold, maxLines = 1)
                            CarLabel(track.artist, 15.sp, colors.text2, maxLines = 1)
                        }
                        if (playingId == track.id) CarIcon(CarIcons.Pause, colors.focus, Modifier.padding(start = 8.dp))
                    }
                }
                }
            }
        }
    }
    if (showSearch) {
        val kanaRows = listOf(
            listOf("わ","ら","や","ま","は","な","た","さ","か","あ"),
            listOf("を","り","ゆ","み","ひ","に","ち","し","き","い"),
            listOf("ん","る","よ","む","ふ","ぬ","つ","す","く","う"),
            listOf("ー","れ","","め","へ","ね","て","せ","け","え"),
            listOf("゜","ろ","゛","も","ほ","の","と","そ","こ","小")
        )
        val filtered = tracks.filter { t ->
            val q = searchQuery.trim()
            q.isEmpty() || t.title.contains(q, true) || t.artist.contains(q, true) || t.album.contains(q, true)
        }
        Column(Modifier.fillMaxSize().background(colors.bg).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.background(colors.surface, RoundedCornerShape(10.dp)).carClickable(RoundedCornerShape(10.dp), "検索を閉じる") {
                    showSearch = false; showSearchResults = false; searchQuery = ""
                }.padding(horizontal = 18.dp, vertical = 12.dp)) { CarLabel("戻る", 18.sp, colors.text) }
                CarLabel(if (showSearchResults) "SD検索結果" else "SD曲検索", 24.sp, colors.text, weight = FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(10.dp)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                CarLabel(searchQuery.ifBlank { "曲名・アーティスト・アルバム" }, 22.sp, if (searchQuery.isBlank()) colors.text2 else colors.text, modifier = Modifier.weight(1f), maxLines = 1)
                Row(Modifier.carClickable(RoundedCornerShape(8.dp), "一文字削除") { searchQuery = searchQuery.dropLast(1) }.padding(8.dp)) { CarLabel("⌫", 22.sp, colors.text) }
                Row(Modifier.carClickable(RoundedCornerShape(8.dp), "入力消去") { searchQuery = "" }.padding(8.dp)) { CarLabel("消去", 16.sp, colors.text2) }
            }
            if (showSearchResults) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    CarLabel("検索結果 ${filtered.size}曲", 17.sp, colors.text2)
                    Row(Modifier.carClickable(RoundedCornerShape(8.dp), "キーボードに戻る") { showSearchResults = false }.padding(6.dp)) { CarLabel("キーボード", 16.sp, colors.focus) }
                }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filtered, key = { it.id }) { track ->
                        Row(Modifier.fillMaxWidth().background(if (playingId == track.id) colors.focus.copy(alpha = .2f) else colors.surface, RoundedCornerShape(12.dp))
                            .carClickable(RoundedCornerShape(12.dp), track.title) { playTrack(track); showSearch = false; showSearchResults = false }
                            .padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                CarLabel(track.title, 19.sp, colors.text, weight = FontWeight.Bold, maxLines = 1)
                                CarLabel("${track.artist} ・ ${track.album}", 15.sp, colors.text2, maxLines = 1)
                            }
                        }
                    }
                }
            } else {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    kanaRows.forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            row.forEach { key ->
                                Box(Modifier.weight(1f).height(48.dp)
                                    .background(colors.surface, RoundedCornerShape(8.dp))
                                    .carClickable(RoundedCornerShape(8.dp), key.ifBlank { "空白" }) {
                                        when (key) {
                                            "小", "゛", "゜" -> searchQuery = applySdKanaModifier(searchQuery, key)
                                            "" -> Unit
                                            else -> searchQuery += key
                                        }
                                    }, contentAlignment = Alignment.Center) {
                                    CarLabel(key, 18.sp, colors.text, weight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.weight(1f).background(colors.surface, RoundedCornerShape(10.dp)).carClickable(RoundedCornerShape(10.dp), "空白") { searchQuery += " " }.padding(14.dp), horizontalArrangement = Arrangement.Center) { CarLabel("空白", 17.sp, colors.text) }
                    Row(Modifier.weight(1f).background(colors.focus, RoundedCornerShape(10.dp)).carClickable(RoundedCornerShape(10.dp), "検索") { showSearchResults = true }.padding(14.dp), horizontalArrangement = Arrangement.Center) { CarLabel("検索", 18.sp, colors.bg, weight = FontWeight.Bold) }
                }
            }
        }
    }
    }
}

private fun applySdKanaModifier(current: String, key: String): String {
    val last = current.lastOrNull() ?: return current
    val converted = when (key) {
        "小" -> when (last) {
            'あ' -> "ぁ"; 'い' -> "ぃ"; 'う' -> "ぅ"; 'え' -> "ぇ"; 'お' -> "ぉ"
            'や' -> "ゃ"; 'ゆ' -> "ゅ"; 'よ' -> "ょ"; 'つ' -> "っ"
            else -> null
        }
        "゛" -> when (last) {
            'か' -> "が"; 'き' -> "ぎ"; 'く' -> "ぐ"; 'け' -> "げ"; 'こ' -> "ご"
            'さ' -> "ざ"; 'し' -> "じ"; 'す' -> "ず"; 'せ' -> "ぜ"; 'そ' -> "ぞ"
            'た' -> "だ"; 'ち' -> "ぢ"; 'つ' -> "づ"; 'て' -> "で"; 'と' -> "ど"
            'は' -> "ば"; 'ひ' -> "び"; 'ふ' -> "ぶ"; 'へ' -> "べ"; 'ほ' -> "ぼ"
            else -> null
        }
        "゜" -> when (last) {
            'は' -> "ぱ"; 'ひ' -> "ぴ"; 'ふ' -> "ぷ"; 'へ' -> "ぺ"; 'ほ' -> "ぽ"
            else -> null
        }
        else -> null
    } ?: return current
    return current.dropLast(1) + converted
}
