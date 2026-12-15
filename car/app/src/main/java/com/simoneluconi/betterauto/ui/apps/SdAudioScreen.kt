package com.simoneluconi.betterauto.ui.apps

import android.Manifest
import android.content.ContentUris
import android.media.MediaPlayer
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors

private data class SdTrack(val id: Long, val title: String, val artist: String, val album: String)

@Composable
fun SdAudioScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) }
    var tracks by remember { mutableStateOf(emptyList<SdTrack>()) }
    var playingId by remember { mutableStateOf<Long?>(null) }
    var playingTitle by remember { mutableStateOf("SD") }
    var showGroups by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    DisposableEffect(Unit) { onDispose { player?.release(); player = null } }
    LaunchedEffect(granted) {
        if (!granted) return@LaunchedEffect
        val found = mutableListOf<SdTrack>()
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM)
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null, "${MediaStore.Audio.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            while (cursor.moveToNext()) found += SdTrack(cursor.getLong(idCol), cursor.getString(titleCol) ?: "", cursor.getString(artistCol) ?: "", cursor.getString(albumCol) ?: "")
        }
        tracks = found
    }

    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(18.dp)).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                CarLabel("SD", 17.sp, colors.text2, weight = FontWeight.Bold)
                CarLabel(playingTitle, 25.sp, colors.text, weight = FontWeight.ExtraBold, maxLines = 1)
                CarLabel(tracks.firstOrNull { it.id == playingId }?.artist ?: "", 17.sp, colors.text2, maxLines = 1)
            }
            CarIcon(if (player?.isPlaying == true) CarIcons.Pause else CarIcons.Play, colors.text, Modifier.size(48.dp).carClickable(RoundedCornerShape(50), "再生/停止") {
                player?.let { if (it.isPlaying) it.pause() else it.start() }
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
        if (showSearch && granted) {
            Row(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(value = searchQuery, onValueChange = { searchQuery = it }, modifier = Modifier.weight(1f), singleLine = true, textStyle = TextStyle(color = colors.text, fontSize = 19.sp), decorationBox = { inner ->
                    if (searchQuery.isEmpty()) CarLabel("曲名・アーティスト・アルバムを検索", 16.sp, colors.text2)
                    inner()
                })
                Row(Modifier.padding(start = 12.dp).carClickable(RoundedCornerShape(8.dp), "検索文字を消去") { searchQuery = "" }.padding(6.dp)) { CarLabel("消去", 15.sp, colors.text2) }
            }
        }
        if (!granted) {
            CarLabel("音楽ファイルへのアクセスを許可してください", 20.sp, colors.text)
            Row(Modifier.background(colors.surface, RoundedCornerShape(12.dp)).carClickable(RoundedCornerShape(12.dp), "許可する") { request.launch(permission) }.padding(horizontal = 24.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) { CarLabel("許可する", 18.sp, colors.text, weight = FontWeight.Bold) }
        } else if (tracks.isEmpty()) {
            CarLabel("SDカード内に音楽ファイルがありません", 20.sp, colors.text2)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val groups = tracks.groupBy { it.album.ifBlank { it.artist.ifBlank { "不明" } } }
                if (showGroups) {
                    items(groups.keys.toList(), key = { it }) { group ->
                        val first = groups[group]?.firstOrNull()
                        Row(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(14.dp))
                            .carClickable(RoundedCornerShape(14.dp), group) { first?.let { selected ->
                                runCatching {
                                    player?.release()
                                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, selected.id)
                                    player = MediaPlayer().apply { setDataSource(context, uri); prepare(); start() }
                                    playingId = selected.id
                                    playingTitle = selected.title
                                }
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
                                runCatching {
                                    player?.release()
                                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, track.id)
                                    player = MediaPlayer().apply {
                                        setDataSource(context, uri)
                                        setOnCompletionListener { playingId = null }
                                        prepare()
                                        start()
                                    }
                                    playingId = track.id
                                    playingTitle = track.title
                                }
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
}
