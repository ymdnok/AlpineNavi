package com.simoneluconi.betterauto.ui.apps

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.provider.Settings
import android.media.MediaPlayer
import android.media.MediaMetadataRetriever
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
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
import androidx.compose.ui.graphics.Color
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
import com.simoneluconi.betterauto.ui.apps.AlpineMusicPlayerScreen
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.media.Artwork

private const val MAX_SD_TRACKS = 3000
private data class SdTrack(val id: Long, val title: String, val artist: String, val album: String, val albumId: Long)
private fun formatSdTime(ms: Int): String = "%d:%02d".format(ms / 60000, (ms / 1000) % 60)

@Composable
fun SdAudioScreen(modifier: Modifier = Modifier, onBack: () -> Unit = {}) {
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
    var repeatModeIndex by remember { mutableStateOf(0) }
    var shuffleModeIndex by remember { mutableStateOf(0) }
    var showSearch by remember { mutableStateOf(false) }
    var showSearchResults by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var prepared by remember { mutableStateOf(false) }

    val currentPlayer by rememberUpdatedState(player)
    LaunchedEffect(context, permission) {
        var observed = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        while (true) {
            val current = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
            if (current != observed) { observed = current; granted = current }
            kotlinx.coroutines.delay(500)
        }
    }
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
                    while (cursor.moveToNext() && found.size < MAX_SD_TRACKS) found += SdTrack(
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
        cover = if (current == null) null else withContext(Dispatchers.IO) {
            val mediaUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, current.id)
            // Read the embedded artwork first, as a media player exposes through standard track metadata.
            val embedded = runCatching {
                MediaMetadataRetriever().use { retriever ->
                    retriever.setDataSource(context, mediaUri)
                    retriever.embeddedPicture
                }
            }.getOrNull()
            val decoded = embedded?.let { runCatching { Artwork.decode(it, 1024) }.getOrNull() }
            decoded ?: if (current.albumId > 0L) runCatching {
                context.contentResolver.openInputStream(Uri.parse("content://media/external/audio/albumart/${current.albumId}"))
                    ?.use { android.graphics.BitmapFactory.decodeStream(it) }
            }.getOrNull() else null
        }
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
                val group = tracks.filter { it.albumId == selected.albumId }
                val next = when {
                    repeatModeIndex == 1 -> selected
                    repeatModeIndex == 2 -> group.firstOrNull()
                    repeatModeIndex == 3 -> tracks.firstOrNull()
                    shuffleModeIndex == 1 && group.size > 1 -> group.filterNot { it.id == selected.id }.random()
                    shuffleModeIndex == 2 && tracks.size > 1 -> tracks.filterNot { it.id == selected.id }.random()
                    else -> tracks.getOrNull(index + 1)
                }
                next?.let { playTrack(it) } ?: run {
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
        AlpineMusicPlayerScreen(
            sourceTitle = "SD AUDIO",
            title = tracks.firstOrNull { it.id == playingId }?.title ?: playingTitle.takeIf { it != "SD" }.orEmpty(),
            album = tracks.firstOrNull { it.id == playingId }?.album.orEmpty(),
            artist = tracks.firstOrNull { it.id == playingId }?.artist.orEmpty(),
            genre = " ",
            collection = tracks.firstOrNull { it.id == playingId }?.album?.ifBlank { "SD CARD" } ?: "SD CARD",
            cover = cover?.asImageBitmap(),
            positionMs = playingPosition.toLong(),
            durationMs = duration.toLong(),
            playing = isPlaying,
            repeatMode = listOf("OFF", "1曲", "GROUP", "ALL")[repeatModeIndex],
            shuffleMode = listOf("OFF", "GROUP", "ALL")[shuffleModeIndex],
            topRightLabel = "↩",
            onTopRight = onBack,
            onPlayPause = {
                val active = player
                if (active != null && prepared) runCatching { if (active.isPlaying) active.pause() else active.start() }
                else if (playingId == null) tracks.firstOrNull()?.let { playTrack(it) }
            },
            onPrevious = {
                val index = tracks.indexOfFirst { it.id == playingId }
                tracks.getOrNull((index - 1).coerceAtLeast(0))?.let { playTrack(it) }
            },
            onNext = {
                val current = tracks.firstOrNull { it.id == playingId }
                val group = current?.let { selected -> tracks.filter { it.albumId == selected.albumId } }.orEmpty()
                val index = tracks.indexOfFirst { it.id == playingId }
                val next = when {
                    shuffleModeIndex == 1 && group.size > 1 -> group.filterNot { it.id == playingId }.random()
                    shuffleModeIndex == 2 && tracks.size > 1 -> tracks.filterNot { it.id == playingId }.random()
                    else -> tracks.getOrNull(index + 1)
                }
                next?.let { playTrack(it) }
            },
            onCollectionPrevious = {
                val groups = tracks.distinctBy { it.albumId }
                if (groups.isNotEmpty()) {
                    val current = groups.indexOfFirst { it.albumId == tracks.firstOrNull { t -> t.id == playingId }?.albumId }.coerceAtLeast(0)
                    groups[(current - 1 + groups.size) % groups.size].let { selected ->
                        tracks.firstOrNull { it.albumId == selected.albumId }?.let { playTrack(it) }
                    }
                }
            },
            onCollectionNext = {
                val groups = tracks.distinctBy { it.albumId }
                if (groups.isNotEmpty()) {
                    val current = groups.indexOfFirst { it.albumId == tracks.firstOrNull { t -> t.id == playingId }?.albumId }.coerceAtLeast(0)
                    groups[(current + 1) % groups.size].let { selected ->
                        tracks.firstOrNull { it.albumId == selected.albumId }?.let { playTrack(it) }
                    }
                }
            },
            onRepeat = { repeatModeIndex = (repeatModeIndex + 1) % 4 },
            onShuffle = { shuffleModeIndex = (shuffleModeIndex + 1) % 3 },
            onSearch = { showSearch = true; showGroups = false },
        )
        if (!granted || tracks.isEmpty() || loadError != null) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xCC071A32)).padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                CarLabel(
                    if (!granted) "音楽ファイルへのアクセスを許可してください"
                    else loadError ?: "SDカード内に音楽ファイルがありません",
                    14.sp, Color.White
                )
                if (!granted) Row(Modifier.carClickable(RoundedCornerShape(8.dp), "許可する") { openAppPermissionSettings(context) }
                    .background(Color(0xFF176EAA), RoundedCornerShape(8.dp)).padding(8.dp)) {
                    CarLabel("許可する", 15.sp, Color.White, weight = FontWeight.Bold)
                }
            }
        }
        if (showGroups && tracks.isNotEmpty()) {
            Column(Modifier.fillMaxSize().background(Color(0xEE071A32)).padding(18.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    CarLabel("フォルダ／アルバム", 22.sp, Color.White, weight = FontWeight.Bold)
                    Row(Modifier.carClickable(RoundedCornerShape(8.dp), "閉じる") { showGroups = false }
                        .background(Color(0xFF24547B), RoundedCornerShape(8.dp)).padding(10.dp)) {
                        CarLabel("閉じる", 16.sp, Color.White)
                    }
                }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val groups = tracks.groupBy { it.album.ifBlank { it.artist.ifBlank { "不明" } } }
                    items(groups.keys.toList(), key = { it }) { group ->
                        val first = groups[group]?.firstOrNull()
                        Row(Modifier.fillMaxWidth().background(Color(0xFF1B3852), RoundedCornerShape(8.dp))
                            .carClickable(RoundedCornerShape(8.dp), group) {
                                first?.let { playTrack(it) }
                                showGroups = false
                            }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                CarLabel(group, 18.sp, Color.White, weight = FontWeight.Bold)
                                CarLabel("${first?.artist.orEmpty()} ・ ${groups[group]?.size ?: 0}曲", 14.sp, Color.LightGray)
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


private fun openAppPermissionSettings(context: android.content.Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}
