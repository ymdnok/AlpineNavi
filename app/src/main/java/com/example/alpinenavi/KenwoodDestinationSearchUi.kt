package com.example.alpinenavi

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private data class KenwoodFlickKanaKey(
    val center: String, val top: String, val left: String, val right: String, val bottom: String
)

@Composable
private fun KenwoodFlickKanaCell(
    key: KenwoodFlickKanaKey, active: Boolean, activeKana: String, modifier: Modifier = Modifier
) {
    val scale by animateFloatAsState(if (active) 0.975f else 1f, tween(75), label = "kenwood-flick-scale")
    Box(
        modifier.graphicsLayer { scaleX = scale; scaleY = scale }
            .background(if (active) Color(0xFF00D68B) else Color(0xB82B4A9B))
            .border(1.dp, if (active) Color(0xFF9BFFE0) else Color(0xFF829DD4), RoundedCornerShape(1.dp))
    ) {
        if (key.top.isNotBlank()) Text(key.top, Modifier.align(Alignment.TopCenter).padding(top = 2.dp),
            color = if (active && activeKana == key.top) Color.White else Color(0xFFF0F4FF), fontSize = 13.sp)
        if (key.left.isNotBlank()) Text(key.left, Modifier.align(Alignment.CenterStart).padding(start = 3.dp),
            color = if (active && activeKana == key.left) Color.White else Color(0xFFF0F4FF), fontSize = 13.sp)
        if (key.right.isNotBlank()) Text(key.right, Modifier.align(Alignment.CenterEnd).padding(end = 3.dp),
            color = if (active && activeKana == key.right) Color.White else Color(0xFFF0F4FF), fontSize = 13.sp)
        if (key.bottom.isNotBlank()) Text(key.bottom, Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp),
            color = if (active && activeKana == key.bottom) Color.White else Color(0xFFF0F4FF), fontSize = 13.sp)
        Text(key.center, Modifier.align(Alignment.Center),
            color = if (active && activeKana == key.center) Color.White else Color(0xFF40E7E6),
            fontSize = 27.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun KenwoodNameSearchScreen(
    query: String, inputMode: String, freeWordMode: Boolean, searchReady: Boolean, matchCount: Int,
    onBack: () -> Unit, onToggleFreeWord: () -> Unit, onToggleInput: () -> Unit,
    onKanaInput: (String) -> Unit, onBackspace: () -> Unit, onModifier: (String) -> Unit,
    onSend: () -> Unit, onSearch: () -> Unit
) {
    val keys = remember {
        listOf(
            KenwoodFlickKanaKey("あ", "う", "い", "え", "お"),
            KenwoodFlickKanaKey("か", "く", "き", "け", "こ"),
            KenwoodFlickKanaKey("さ", "す", "し", "せ", "そ"),
            KenwoodFlickKanaKey("た", "つ", "ち", "て", "と"),
            KenwoodFlickKanaKey("な", "ぬ", "に", "ね", "の"),
            KenwoodFlickKanaKey("は", "ふ", "ひ", "へ", "ほ"),
            KenwoodFlickKanaKey("ま", "む", "み", "め", "も"),
            KenwoodFlickKanaKey("や", "ゆ", "（", "）", "よ"),
            KenwoodFlickKanaKey("ら", "る", "り", "れ", "ろ"),
            KenwoodFlickKanaKey("わ", "ん", "を", "ー", "")
        )
    }
    var activeIndex by remember { mutableIntStateOf(-1) }
    var activeKana by remember { mutableStateOf("") }
    val latestKanaInput by rememberUpdatedState(onKanaInput)
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Brush.horizontalGradient(
            listOf(Color(0xFF272B91), Color(0xFF263AA5), Color(0xFF1851C4))))
            .padding(horizontal = 5.dp, vertical = 4.dp)
    ) {
        val topHeight = maxHeight * 0.145f
        val inputHeight = maxHeight * 0.105f
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(topHeight)
                    .background(Brush.verticalGradient(listOf(Color(0xFF4C4AB5), Color(0xFF26318E))))
                    .border(1.dp, Color(0xFF8FA5E5)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("名称検索", Modifier.weight(1.12f).padding(start = 17.dp),
                    color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Box(
                    Modifier.weight(0.90f).fillMaxHeight(0.72f).padding(horizontal = 3.dp)
                        .background(Color(0xFF1A2D83), RoundedCornerShape(5.dp))
                        .border(1.4.dp, Color(0xFF8CB5EF), RoundedCornerShape(5.dp))
                        .clickable { onToggleFreeWord() }, contentAlignment = Alignment.Center
                ) {
                    Text("フリーワード ${if (freeWordMode) "☑" else "□"}", color = Color.White,
                        fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
                Box(
                    Modifier.weight(0.78f).fillMaxHeight(0.72f).padding(horizontal = 3.dp)
                        .background(Color(0xFF1A2D83), RoundedCornerShape(5.dp))
                        .border(1.4.dp, Color(0xFF8CB5EF), RoundedCornerShape(5.dp))
                        .clickable { onToggleInput() }, contentAlignment = Alignment.Center
                ) { Text("入力切替", color = Color.White, fontSize = 18.sp, maxLines = 1) }
                Box(
                    Modifier.weight(0.91f).fillMaxHeight(0.76f).padding(start = 3.dp)
                        .background(Brush.horizontalGradient(listOf(Color(0xFF04C9DA), Color(0xFF1252CA))),
                            RoundedCornerShape(22.dp))
                        .border(2.dp, Color(0xFF21E5E9), RoundedCornerShape(22.dp))
                        .clickable { onBack() }, contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("↶", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(5.dp))
                        Text("戻る", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().height(inputHeight).padding(top = 3.dp)
                    .background(Brush.horizontalGradient(listOf(Color(0xFF333D91), Color(0xFF243BA1))))
                    .border(1.dp, Color(0xFF8799CF)), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (query.isBlank()) "入力してください。" else query,
                    Modifier.weight(1f).padding(start = 20.dp),
                    color = if (query.isBlank()) Color(0xFFE1E8FC) else Color.White,
                    fontSize = 22.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(
                    Modifier.width(112.dp).fillMaxHeight().background(Color(0xFF303C89))
                        .border(1.dp, Color(0xFF8799CF)).clickable { onBackspace() },
                    contentAlignment = Alignment.Center
                ) { Text("⬅ BS", color = Color(0xFFE5EAFB), fontSize = 19.sp, fontWeight = FontWeight.Bold) }
            }
            Row(Modifier.fillMaxWidth().weight(1f).padding(top = 3.dp)) {
                BoxWithConstraints(Modifier.weight(0.69f).fillMaxHeight().padding(end = 2.dp)) {
                    val gridModifier = Modifier.fillMaxSize().pointerInput(inputMode, keys) {
                        fun resolve(position: Offset): Pair<Int, String>? {
                            val cellWidth = size.width / 3f
                            val cellHeight = size.height / 4f
                            if (cellWidth <= 0f || cellHeight <= 0f || position.x < 0f ||
                                position.y < 0f || position.x >= size.width || position.y >= size.height) return null
                            val column = (position.x / cellWidth).toInt().coerceIn(0, 2)
                            val row = (position.y / cellHeight).toInt().coerceIn(0, 3)
                            val index = when {
                                row < 3 -> row * 3 + column
                                row == 3 && column == 1 -> 9
                                else -> -1
                            }
                            val key = keys.getOrNull(index) ?: return null
                            val centerX = (column + 0.5f) * cellWidth
                            val centerY = (row + 0.5f) * cellHeight
                            val dx = (position.x - centerX) / cellWidth
                            val dy = (position.y - centerY) / cellHeight
                            val kana = when {
                                abs(dx) > abs(dy) && dx < -0.20f -> key.left
                                abs(dx) > abs(dy) && dx > 0.20f -> key.right
                                dy < -0.20f -> key.top
                                dy > 0.20f -> key.bottom
                                else -> key.center
                            }
                            return if (kana.isBlank()) null else index to kana
                        }
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var selection = resolve(down.position)
                            activeIndex = selection?.first ?: -1
                            activeKana = selection?.second.orEmpty()
                            down.consume()
                            do {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull() ?: break
                                selection = resolve(change.position)
                                activeIndex = selection?.first ?: -1
                                activeKana = selection?.second.orEmpty()
                                if (change.pressed) change.consume()
                            } while (event.changes.any { it.pressed })
                            selection?.second?.let { latestKanaInput(it); Sfx.play(Sfx.CLICK) }
                            activeIndex = -1
                            activeKana = ""
                        }
                    }
                    Column(gridModifier) {
                        for (row in 0..2) {
                            Row(Modifier.weight(1f).fillMaxWidth()) {
                                for (column in 0..2) {
                                    val index = row * 3 + column
                                    KenwoodFlickKanaCell(keys[index], activeIndex == index, activeKana,
                                        Modifier.weight(1f).fillMaxHeight().padding(1.dp))
                                }
                            }
                        }
                        Row(Modifier.weight(1f).fillMaxWidth()) {
                            Spacer(Modifier.weight(1f))
                            KenwoodFlickKanaCell(keys[9], activeIndex == 9, activeKana,
                                Modifier.weight(1f).fillMaxHeight().padding(1.dp))
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
                Column(Modifier.weight(0.18f).fillMaxHeight().padding(horizontal = 2.dp)) {
                    Box(
                        Modifier.weight(1f).fillMaxWidth().padding(bottom = 2.dp)
                            .background(Color(0xFF263A91)).border(1.dp, Color(0xFF8096D0))
                            .clickable { onModifier("小") }, contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("゛", color = Color(0xFFE7EDFF), fontSize = 14.sp,
                                    modifier = Modifier.clickable { onModifier("゛") })
                                Text("゜", color = Color(0xFFE7EDFF), fontSize = 14.sp,
                                    modifier = Modifier.clickable { onModifier("゜") })
                            }
                            Text("小", color = Color.White, fontSize = 27.sp)
                        }
                    }
                    Box(
                        Modifier.weight(1f).fillMaxWidth().padding(top = 2.dp)
                            .background(Color(0xFF172B80)).border(1.dp, Color(0xFF8096D0))
                            .clickable { onSend() }, contentAlignment = Alignment.Center
                    ) { Text("送り", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Medium) }
                }
                Spacer(Modifier.weight(0.02f))
                Column(Modifier.weight(0.15f).fillMaxHeight().padding(start = 2.dp)) {
                    if (searchReady) {
                        Text("部分一致 ${matchCount}件", Modifier.fillMaxWidth().padding(bottom = 5.dp),
                            color = Color(0xFFE9F5FF), fontSize = 14.sp, textAlign = TextAlign.Center,
                            maxLines = 1, overflow = TextOverflow.Clip)
                    } else Spacer(Modifier.weight(1f))
                    Box(
                        Modifier.fillMaxWidth().weight(if (searchReady) 1.3f else 1f).padding(bottom = 2.dp)
                            .background(
                                if (searchReady) Brush.verticalGradient(listOf(Color(0xFF1DE89A), Color(0xFF00A76D)))
                                else Brush.verticalGradient(listOf(Color(0xFF2C429B), Color(0xFF172A75))),
                                RoundedCornerShape(6.dp))
                            .border(1.5.dp, if (searchReady) Color(0xFFB8FFE4) else Color(0xFF88A7E5), RoundedCornerShape(6.dp))
                            .clickable(enabled = searchReady && query.isNotBlank()) { onSearch() },
                        contentAlignment = Alignment.Center
                    ) { Text("検索", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.weight(1f))
                }
            }
            Text(inputMode, Modifier.align(Alignment.End).padding(end = 8.dp, top = 1.dp),
                color = Color(0xFFBED4FF), fontSize = 9.sp)
        }
    }
}

@Composable
private fun KenwoodSearchActionButton(
    label: String, modifier: Modifier = Modifier, active: Boolean = false,
    enabled: Boolean = true, onClick: () -> Unit
) {
    Box(
        modifier.height(46.dp)
            .background(
                if (active) Brush.verticalGradient(listOf(Color(0xFF13E59A), Color(0xFF079B71)))
                else Brush.verticalGradient(listOf(Color(0xFF263C98), Color(0xFF151F58))),
                RoundedCornerShape(4.dp))
            .border(1.4.dp, if (active) Color(0xFFB8FFE6) else Color(0xFF718ED0), RoundedCornerShape(4.dp))
            .clickable(enabled = enabled) { if (enabled) onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (enabled) Color.White else Color(0xFF9AA7C4),
            fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun KenwoodNameResultsScreen(
    results: List<DestinationCandidate>, currentPosition: com.mapbox.geojson.Point?,
    onBack: () -> Unit, onSelect: (DestinationCandidate) -> Unit, onAreaSelect: () -> Unit
) {
    var sortByName by remember { mutableStateOf(false) }
    var showGenreFilter by remember { mutableStateOf(false) }
    var genreFilter by remember { mutableStateOf("すべて") }
    val filtered = remember(results, genreFilter, sortByName, currentPosition) {
        val base = when (genreFilter) {
            "駐車場" -> results.filter { it.featureType.contains("parking", true) }
            "交通・駅" -> results.filter { it.featureType.contains("transit", true) || it.featureType.contains("station", true) }
            "店舗・施設" -> results.filter { it.featureType.contains("poi", true) }
            else -> results
        }
        if (sortByName) base.sortedBy { it.name }
        else base.sortedBy { item -> currentPosition?.let { distanceMeters(it, item.point) } ?: 0.0 }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.horizontalGradient(
        listOf(Color(0xFF192C92), Color(0xFF1747B8), Color(0xFF172B87))
    ))) {
        Column(Modifier.fillMaxSize().padding(5.dp)) {
            Row(
                Modifier.fillMaxWidth().height(this@BoxWithConstraints.maxHeight * 0.13f)
                    .background(Brush.verticalGradient(listOf(Color(0xFF3A4AB6), Color(0xFF172B86))))
                    .border(1.dp, Color(0xFF879EE2)), verticalAlignment = Alignment.CenterVertically
            ) {
                Text("検索結果", Modifier.weight(1f).padding(start = 18.dp),
                    color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                KenwoodSearchActionButton("名称順", Modifier.weight(0.65f).fillMaxHeight().padding(4.dp),
                    active = sortByName) { sortByName = true }
                KenwoodSearchActionButton("距離順", Modifier.weight(0.65f).fillMaxHeight().padding(4.dp),
                    active = !sortByName) { sortByName = false }
                KenwoodSearchActionButton("↶ 戻る", Modifier.weight(0.78f).fillMaxHeight().padding(4.dp), onClick = onBack)
            }
            Row(Modifier.fillMaxSize().padding(top = 3.dp)) {
                Column(Modifier.weight(0.07f).fillMaxHeight().background(Color(0xFF15245E)),
                    verticalArrangement = Arrangement.SpaceEvenly) {
                    listOf("⇈", "▲", "▼", "⇊").forEachIndexed { index, glyph ->
                        KenwoodSearchActionButton(glyph, Modifier.fillMaxWidth().padding(2.dp)) {
                            scope.launch {
                                val target = when (index) {
                                    0 -> 0
                                    1 -> (listState.firstVisibleItemIndex - 2).coerceAtLeast(0)
                                    2 -> (listState.firstVisibleItemIndex + 2).coerceAtMost((filtered.size - 1).coerceAtLeast(0))
                                    else -> (filtered.size - 1).coerceAtLeast(0)
                                }
                                if (filtered.isNotEmpty()) listState.animateScrollToItem(target)
                            }
                        }
                    }
                }
                LazyColumn(state = listState,
                    modifier = Modifier.weight(0.75f).fillMaxHeight().padding(horizontal = 3.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    itemsIndexed(filtered, key = { _, item ->
                        "kenwood${item.name}:${item.point.longitude()}:${item.point.latitude()}"
                    }) { _, candidate ->
                        val distance = currentPosition?.let { distanceMeters(it, candidate.point) } ?: 0.0
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 63.dp).padding(vertical = 1.dp)
                                .background(Brush.horizontalGradient(listOf(Color(0xFF213C9D), Color(0xFF16296F))))
                                .border(0.7.dp, Color(0xFF5976BD)).clickable { onSelect(candidate) }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(42.dp, 36.dp).background(Color(0xFF08A5A6), RoundedCornerShape(3.dp)),
                                contentAlignment = Alignment.Center) {
                                Text("⌖", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f).padding(start = 9.dp)) {
                                Text(candidate.name, color = Color.White, fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(candidate.address.ifBlank { "住所情報なし" }, color = Color(0xFF70E7DE),
                                    fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("➜", color = Color(0xFF4FE7E3), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(if (distance >= 1000) "%.1fkm".format(distance / 1000.0)
                                else "${distance.roundToInt()}m",
                                color = Color(0xFF8EF5EE), fontSize = 16.sp, modifier = Modifier.padding(start = 7.dp))
                        }
                    }
                }
                Column(Modifier.weight(0.18f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    KenwoodSearchActionButton("エリア指定", Modifier.fillMaxWidth().weight(1f), onClick = onAreaSelect)
                    KenwoodSearchActionButton("ジャンルで\n絞り込む", Modifier.fillMaxWidth().weight(1f)) {
                        showGenreFilter = true
                    }
                }
            }
        }
    }
    if (showGenreFilter) {
        AlertDialog(
            onDismissRequest = { showGenreFilter = false }, containerColor = Color(0xFF1B2D82),
            title = { Text("ジャンルで絞り込む", color = Color.White) },
            text = {
                Column {
                    listOf("すべて", "店舗・施設", "駐車場", "交通・駅").forEach { label ->
                        Row(Modifier.fillMaxWidth().clickable { genreFilter = label; showGenreFilter = false }.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(if (genreFilter == label) "●" else "○", color = Color(0xFF5CE8DC))
                            Text(label, color = Color.White, modifier = Modifier.padding(start = 9.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showGenreFilter = false }) { Text("閉じる", color = Color.White) } }
        )
    }
}

@Composable
internal fun KenwoodCandidateMapOverlay(
    candidate: DestinationCandidate, currentPosition: com.mapbox.geojson.Point?,
    index: Int, count: Int, onBack: () -> Unit, onList: () -> Unit,
    onPrevious: () -> Unit, onNext: () -> Unit, onSelectPin: () -> Unit
) {
    val distance = currentPosition?.let { distanceMeters(it, candidate.point) } ?: 0.0
    Box(Modifier.fillMaxSize()) {
        KenwoodSearchActionButton("↶ 戻る",
            Modifier.align(Alignment.TopEnd).padding(12.dp).width(150.dp), active = true, onClick = onBack)
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            KenwoodSearchActionButton("リスト", Modifier.width(92.dp), onClick = onList)
            Spacer(Modifier.weight(1f))
            KenwoodSearchActionButton("◀ 前へ", Modifier.width(100.dp), onClick = onPrevious)
            KenwoodSearchActionButton("次へ ▶", Modifier.width(100.dp), onClick = onNext)
            KenwoodSearchActionButton("📍 このピンを選択", Modifier.width(190.dp), active = true, onClick = onSelectPin)
        }
        Row(Modifier.align(Alignment.BottomStart).padding(start = 15.dp, bottom = 66.dp)
            .background(Color(0xBB0D1A38), RoundedCornerShape(3.dp)).padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("↖", color = Color(0xFF48F5D3), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(if (distance >= 1000) " %.1fkm".format(distance / 1000.0)
                else " ${distance.roundToInt()}m",
                color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text("  📍 ${candidate.name}", color = Color(0xFF6EF1E8), fontSize = 16.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("  ${index + 1}/${count}", color = Color.White, fontSize = 12.sp)
        }
    }
}

@Composable
internal fun KenwoodPinActionsOverlay(
    candidate: DestinationCandidate, currentPosition: com.mapbox.geojson.Point?,
    onDestination: () -> Unit, onDetails: () -> Unit, onRegister: () -> Unit,
    onNearby: () -> Unit, onTraffic: () -> Unit, onClose: () -> Unit
) {
    val distance = currentPosition?.let { distanceMeters(it, candidate.point) } ?: 0.0
    Box(Modifier.fillMaxSize()) {
        KenwoodSearchActionButton("🏁 目的地",
            Modifier.align(Alignment.TopEnd).padding(12.dp).width(170.dp), active = true, onClick = onDestination)
        KenwoodSearchActionButton("切替",
            Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 10.dp).width(100.dp),
            onClick = onNearby)
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .padding(start = 125.dp, end = 12.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            KenwoodSearchActionButton("詳細", Modifier.weight(1f), onClick = onDetails)
            KenwoodSearchActionButton("登録", Modifier.weight(1f), onClick = onRegister)
            KenwoodSearchActionButton("周辺", Modifier.weight(1f), onClick = onNearby)
            KenwoodSearchActionButton("渋滞", Modifier.weight(1f), onClick = onTraffic)
            KenwoodSearchActionButton("閉じる", Modifier.weight(1f), onClick = onClose)
        }
        Row(Modifier.align(Alignment.BottomStart).padding(start = 136.dp, bottom = 62.dp)
            .background(Color(0xBB0D1A38), RoundedCornerShape(3.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(if (distance >= 1000) "↖  %.1fkm".format(distance / 1000.0)
                else "↖  ${distance.roundToInt()}m", color = Color.White, fontSize = 14.sp)
            Text("   📍 ${candidate.name}", color = Color(0xFF6EF1E8), fontSize = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun distanceMeters(a: com.mapbox.geojson.Point, b: com.mapbox.geojson.Point): Double {
    val earth = 6371000.0
    val lat1 = Math.toRadians(a.latitude())
    val lat2 = Math.toRadians(b.latitude())
    val dLat = lat2 - lat1
    val dLon = Math.toRadians(b.longitude() - a.longitude())
    val h = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
        kotlin.math.cos(lat1) * kotlin.math.cos(lat2) *
        kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
    return 2 * earth * kotlin.math.asin(kotlin.math.sqrt(h.coerceIn(0.0, 1.0)))
}
