package com.example.alpinenavi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private val HighwayWhite = Color(0xFFFFFFFF)
private val HighwayNight = Color(0xFF080D14)
private val HighwayCharcoal = Color(0xFF171C22)
private val HighwayDeepGreen = Color(0xFF06451B)
private val HighwayGreen = Color(0xFF087A19)
private val HighwayGreenName = Color(0xFF00A82A)
private val HighwayRedName = Color(0xFFE01818)
private val HighwayIcPurple = Color(0xFFB000E8)
private val HighwayJctOrange = Color(0xFFFF8A00)
private val HighwayRestCyan = Color(0xFF00DCEB)
private val HighwayDistancePink = Color(0xFFFF00D8)
private val HighwayTimeBlue = Color(0xFF164BFF)

/**
 * 進行方向を画面下から上へ見せ、3施設ずつページ送りするハイウェイ表示。
 * selectedIndex は元の施設一覧に対する選択施設のindex。
 */
@Composable
fun HighwayFacilityPanel(
    facilities: List<HighwayFacility>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    lookupStatus: FacilityLookupStatus? = null,
    currentProgressMeters: Double? = null,
    currentSpeedMetersPerSecond: Double? = null,
    plannedSecondsPerMeter: Double? = null,
    lookupMessage: String? = null,
    junctionStep: Step? = null,
    junctionDistanceMeters: Int? = null
) {
    val effectiveProgressMeters = normalizeHighwayPanelProgress(currentProgressMeters)
    val ordered = orderFacilitiesAlongRoute(facilities)
        .filter(::isSelectableHighwayPanelFacility)
        .filter { effectiveProgressMeters == null || (it.routeProgressMeters ?: Double.MAX_VALUE) >= effectiveProgressMeters - 30.0 }
    // selectedIndexは元のlookup配列に対するindex。表示時の除外・並べ替え後のindexへ変換する。
    val selectedFacility = facilities.getOrNull(selectedIndex)
    val selectedPosition = selectedFacility?.let { selected ->
        ordered.indexOfFirst { it.sourceName == selected.sourceName && it.facilityId == selected.facilityId }
    } ?: -1
    val pageStart = if (selectedPosition < 0) 0 else (selectedPosition / 3) * 3
    val page = ordered.drop(pageStart).take(3)

    // Keep the current manual selection while it remains ahead. Once it is passed,
    // automatically select the next confirmed facility so the map and panel advance together.
    LaunchedEffect(facilities, effectiveProgressMeters?.toInt(), selectedIndex) {
        val progress = effectiveProgressMeters ?: return@LaunchedEffect
        val selected = facilities.getOrNull(selectedIndex)
        val selectedIsUpcoming = selected != null &&
            isSelectableHighwayPanelFacility(selected) &&
            selected.routeProgressMeters?.let { it.isFinite() && it >= progress - 30.0 } == true
        if (!selectedIsUpcoming) {
            val nextIndex = facilities.withIndex()
                .filter { (_, facility) ->
                    isSelectableHighwayPanelFacility(facility) &&
                        facility.routeProgressMeters?.let { it.isFinite() && it >= progress - 30.0 } == true
                }
                .minByOrNull { it.value.routeProgressMeters ?: Double.MAX_VALUE }
                ?.index
            // -1 clears the map highlight after the final facility has been passed.
            val nextSelection = nextIndex ?: -1
            if (nextSelection != selectedIndex) {
                onSelectedIndexChange(nextSelection)
            }
        }
    }

    var infoFacility by remember { mutableStateOf<HighwayFacility?>(null) }
    val uriHandler = LocalUriHandler.current
    val sourceAttributions = buildList {
        if (lookupMessage?.contains("Mapbox Directions") == true) {
            add("Mapbox Directions" to "https://docs.mapbox.com/api/navigation/directions/")
        }
        if (lookupMessage?.contains("© OpenStreetMap contributors") == true) {
            add("© OpenStreetMap contributors" to "https://www.openstreetmap.org/copyright")
        }
        if (lookupMessage?.contains("© HighwayOrderedDS") == true) {
            add("© HighwayOrderedDS (CC BY-SA 3.0)" to "https://github.com/yH3PO4/HighwayOrderedDS")
        }
        if (lookupMessage?.contains("国土交通省 国土数値情報 N06") == true) {
            add("国土交通省 国土数値情報 N06" to "https://nlftp.mlit.go.jp/ksj/gml/datalist/KsjTmplt-N06-2025.html")
        }
    }

    androidx.compose.foundation.layout.BoxWithConstraints(modifier = modifier) {
        val ultraCompactLayout = maxHeight < 320.dp
        val compactLayout = maxHeight < 520.dp
        val arrowWidth = when {
            ultraCompactLayout -> 52.dp
            compactLayout -> 62.dp
            else -> 84.dp
        }
        val arrowHeight = when {
            ultraCompactLayout -> 22.dp
            compactLayout -> 30.dp
            else -> 42.dp
        }
        val rowSpacing = when {
            ultraCompactLayout -> 2.dp
            compactLayout -> 4.dp
            else -> 10.dp
        }
        val connectorHeight = when {
            ultraCompactLayout -> 7.dp
            compactLayout -> 14.dp
            else -> 22.dp
        }
        val junctionDiagramHeight = when {
            ultraCompactLayout -> 52.dp
            compactLayout -> 70.dp
            else -> 92.dp
        }

        Column(
        modifier = Modifier.fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF080D14), Color(0xFF101B27), Color(0xFF05080D))
                )
            )
            .drawBehind {
                // 風切りラインは縦方向。左右それぞれ3本、静止した背景として描画する。
                val lineColor = Color(0xFF8DAFC7).copy(alpha = 0.16f)
                for (side in 0..1) {
                    for (i in 0..2) {
                        val x = size.width * (if (side == 0) (0.10f + i * 0.075f) else (0.90f - i * 0.075f))
                        val path = Path().apply {
                            moveTo(x, -8.dp.toPx())
                            cubicTo(
                                x + if (side == 0) 5.dp.toPx() else -5.dp.toPx(),
                                size.height * 0.30f,
                                x + if (side == 0) -4.dp.toPx() else 4.dp.toPx(),
                                size.height * 0.68f,
                                x, size.height + 8.dp.toPx()
                            )
                        }
                        drawPath(path, lineColor, style = Stroke(width = if (i == 1) 2.dp.toPx() else 1.2.dp.toPx()))
                    }
                }
            }
            .padding(horizontal = 7.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compactLayout) 3.dp else 5.dp)
        ) {
        if (junctionStep != null && junctionStep.junctionArms.size >= 3) {
            HighwayJunctionDiagram(
                step = junctionStep,
                distanceMeters = junctionDistanceMeters,
                modifier = Modifier.fillMaxWidth().height(junctionDiagramHeight)
            )
        }
        // 白枠の上向き矢印。押すたび次の3施設へ進み、最後のページから先頭へ戻る。
        Box(
            modifier = Modifier
                .size(width = arrowWidth, height = arrowHeight)
                .background(Color(0xFF1B2233), RoundedCornerShape(5.dp))
                .border(1.2.dp, HighwayWhite, RoundedCornerShape(5.dp))
                .clickable(enabled = ordered.size > 3) {
                    val next = pageStart + 3
                    val target = ordered.getOrNull(if (next >= ordered.size) 0 else next)
                    target?.let { facility ->
                        val rawIndex = facilities.indexOfFirst {
                            it.sourceName == facility.sourceName && it.facilityId == facility.facilityId
                        }
                        if (rawIndex >= 0) onSelectedIndexChange(rawIndex)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Text("▲", color = HighwayWhite, fontSize = if (ultraCompactLayout) 19.sp else if (compactLayout) 25.sp else 34.sp, fontWeight = FontWeight.Black)
        }

        if (page.isEmpty()) {
            val statusText = when {
                loading -> "施設情報を取得しています…"
                lookupStatus == FacilityLookupStatus.FAILED -> "施設情報を取得できませんでした"
                lookupStatus == FacilityLookupStatus.NOT_CONFIGURED -> "施設情報が設定されていません"
                lookupStatus == FacilityLookupStatus.AVAILABLE -> "この先の施設情報はありません"
                else -> "施設情報を取得しています…"
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(statusText, color = HighwayWhite, fontSize = 13.sp)
            }
        } else {
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Top
            ) {
                // 施設名リストと距離・所要時間を分離。右列は各施設の行に対応する。
                Box(modifier = Modifier.weight(0.78f).fillMaxHeight()) {
                    // 施設カードの裏側を縦に通すルート線。種別と名称の間に見せる。
                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                        val x = 66.dp.toPx()
                        drawLine(
                            color = Color(0xFF1688FF),
                            start = Offset(x, 8.dp.toPx()),
                            end = Offset(x, size.height - 38.dp.toPx()),
                            strokeWidth = 4.dp.toPx(),
                            cap = androidx.compose.ui.graphics.StrokeCap.Round
                        )
                    }
                    Column(
                        modifier = Modifier.fillMaxSize().padding(bottom = when {
                            ultraCompactLayout -> 10.dp
                            compactLayout -> 16.dp
                            else -> 22.dp
                        }),
                        verticalArrangement = Arrangement.spacedBy(rowSpacing)
                    ) {
                        page.asReversed().forEachIndexed { index, facility ->
                            HighwayFacilityRow(
                                facility = facility,
                                currentProgressMeters = effectiveProgressMeters,
                                onInfoClick = { infoFacility = facility },
                                compactLayout = compactLayout,
                                ultraCompactLayout = ultraCompactLayout
                            )
                            if (index < page.lastIndex) {
                                Spacer(Modifier.height(connectorHeight))
                            }
                        }
                    }
                    // リスト最下部に地図の現在地パックと同じ赤い進行方向マークを表示。外周リングは描かない。
                    Row(
                        modifier = Modifier.align(Alignment.BottomStart)
                            .padding(start = if (ultraCompactLayout) 20.dp else if (compactLayout) 30.dp else 42.dp, bottom = 1.dp)
                            .offset(y = if (ultraCompactLayout) 6.dp else if (compactLayout) 10.dp else 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        androidx.compose.foundation.Canvas(
                            Modifier.size(
                                width = if (ultraCompactLayout) 26.dp else if (compactLayout) 34.dp else 48.dp,
                                height = if (ultraCompactLayout) 36.dp else if (compactLayout) 48.dp else 66.dp
                            )
                        ) {
                            val left = Path().apply {
                                moveTo(size.width * 0.5f, size.height * 0.16f)
                                lineTo(size.width * 0.30f, size.height * 0.73f)
                                lineTo(size.width * 0.5f, size.height * 0.62f)
                                close()
                            }
                            val right = Path().apply {
                                moveTo(size.width * 0.5f, size.height * 0.16f)
                                lineTo(size.width * 0.70f, size.height * 0.73f)
                                lineTo(size.width * 0.5f, size.height * 0.62f)
                                close()
                            }
                            drawPath(left, Color(0xFFA8111A))
                            drawPath(right, Color(0xFFE8262F))
                            drawLine(Color(0xFFFFB3B6), Offset(size.width * 0.5f, size.height * 0.16f),
                                Offset(size.width * 0.5f, size.height * 0.62f), strokeWidth = 1.dp.toPx())
                        }
                    }

                }
                Column(
                    modifier = Modifier.weight(0.22f),
                    verticalArrangement = Arrangement.spacedBy(rowSpacing)
                ) {
                    page.asReversed().forEachIndexed { index, facility ->
                        HighwayFacilityMetrics(
                            facility,
                            effectiveProgressMeters,
                            currentSpeedMetersPerSecond,
                            plannedSecondsPerMeter,
                            compactLayout = compactLayout,
                            ultraCompactLayout = ultraCompactLayout
                        )
                        if (index < page.lastIndex) {
                            Spacer(Modifier.height(connectorHeight))
                        }
                    }
                }
            }
        }
        // 下矢印の有無でリスト領域の高さを変えない。1ページ目も同じ高さを確保しておく。
        // そのため2ページ目以降に下矢印が現れても、現在地マークとルート線は移動しない。
        if (pageStart > 0) {
            Box(
                modifier = Modifier.align(Alignment.CenterHorizontally)
                    .size(width = arrowWidth, height = arrowHeight)
                    .background(Color(0xFF1B2233), RoundedCornerShape(5.dp))
                    .border(1.2.dp, HighwayWhite, RoundedCornerShape(5.dp))
                    .clickable {
                        val previous = (pageStart - 3).coerceAtLeast(0)
                        ordered.getOrNull(previous)?.let { facility ->
                            val rawIndex = facilities.indexOfFirst {
                                it.sourceName == facility.sourceName && it.facilityId == facility.facilityId
                            }
                            if (rawIndex >= 0) onSelectedIndexChange(rawIndex)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("▼", color = HighwayWhite, fontSize = if (ultraCompactLayout) 19.sp else if (compactLayout) 25.sp else 34.sp, fontWeight = FontWeight.Black)
            }
        } else {
            Spacer(Modifier.size(width = arrowWidth, height = arrowHeight))
        }
        if (sourceAttributions.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().height(if (ultraCompactLayout) 8.dp else if (compactLayout) 10.dp else 14.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                sourceAttributions.forEachIndexed { index, (label, url) ->
                    if (index > 0) {
                        Text(" · ", color = Color(0xFFB7C4D0), fontSize = 8.sp)
                    }
                    Text(
                        label,
                        modifier = Modifier.clickable {
                            runCatching { uriHandler.openUri(url) }
                        },
                        color = Color(0xFFB7C4D0),
                        fontSize = if (ultraCompactLayout) 6.sp else if (compactLayout) 7.sp else 8.sp,
                        maxLines = 1
                    )
                }
            }
        }
        }
    }

    infoFacility?.let { facility ->
        val amenities = facility.visibleAmenities()
        AlertDialog(
            onDismissRequest = { infoFacility = null },
            title = { Text(facility.name, color = HighwayWhite) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("施設情報", color = HighwayWhite, fontWeight = FontWeight.Bold)
                    if (amenities.isEmpty()) {
                        Text("確認済みの施設設備情報はありません。", color = HighwayWhite)
                    } else {
                        amenities.forEach { amenity ->
                            Text(amenity.detailLabel(), color = HighwayWhite)
                        }
                    }
                    Text("情報提供元: ${facility.sourceName}", color = Color.LightGray, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { infoFacility = null }) {
                    Text("閉じる")
                }
            },
            containerColor = Color(0xFF17232E)
        )
    }
}

private fun isSelectableHighwayPanelFacility(facility: HighwayFacility): Boolean =
    facility.isHighwayMapLabelFacility()

private fun restAreaTypeLabel(name: String): String? =
    when (highwayRestAreaTypeFromName(name)) {
        HighwayFacilityType.SA -> "SA"
        HighwayFacilityType.PA -> "PA"
        else -> null
    }

@Composable
private fun HighwayFacilityRow(
    facility: HighwayFacility,
    currentProgressMeters: Double?,
    onInfoClick: () -> Unit,
    compactLayout: Boolean = false,
    ultraCompactLayout: Boolean = false
) {
    val isJct = facility.type == HighwayFacilityType.JCT
    val isRest = facility.type in setOf(HighwayFacilityType.SA, HighwayFacilityType.PA, HighwayFacilityType.REST_AREA)
    val displayName = displayHighwayFacilityLabelName(facility.name, facility.type, facility.direction)
    val typeLabel = when (facility.type) {
        HighwayFacilityType.IC -> "IC"
        HighwayFacilityType.SMART_IC -> "SIC"
        HighwayFacilityType.JCT -> "JCT"
        HighwayFacilityType.SA -> "SA"
        HighwayFacilityType.PA -> "PA"
        HighwayFacilityType.REST_AREA -> restAreaTypeLabel(facility.name) ?: return
    }
    // 種別・名称は色付きの帯を敷かず、施設リストの緑背景に白文字で直接表示する。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (ultraCompactLayout) 38.dp else if (compactLayout) 50.dp else 70.dp)
            .background(
                Brush.verticalGradient(listOf(HighwayDeepGreen, HighwayGreen)),
                RoundedCornerShape(7.dp)
            )
            .padding(
                horizontal = if (ultraCompactLayout) 4.dp else if (compactLayout) 6.dp else 10.dp,
                vertical = if (ultraCompactLayout) 2.dp else if (compactLayout) 3.dp else 5.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(if (ultraCompactLayout) 32.dp else if (compactLayout) 42.dp else 54.dp)
                .height(if (ultraCompactLayout) 28.dp else if (compactLayout) 36.dp else 48.dp)
                .background(Color(0xFF0B5B2A), RoundedCornerShape(4.dp))
                .border(0.8.dp, Color.White, RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                typeLabel,
                color = HighwayWhite,
                fontSize = if (ultraCompactLayout) 14.sp else if (compactLayout) 18.sp else 24.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1
            )
        }
        Spacer(Modifier.width(if (ultraCompactLayout) 5.dp else if (compactLayout) 8.dp else 16.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .height(if (ultraCompactLayout) 30.dp else if (compactLayout) 40.dp else 54.dp)
                .padding(horizontal = if (ultraCompactLayout) 1.dp else if (compactLayout) 2.dp else 4.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                displayName,
                color = HighwayWhite,
                fontSize = if (ultraCompactLayout) 12.sp else if (compactLayout) 15.sp else 20.sp,
                fontWeight = if (isJct || !isRest) FontWeight.Bold else FontWeight.Black,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val amenities = if (isRest) facility.visibleAmenities() else emptyList()
            if (amenities.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(if (ultraCompactLayout) 5.dp else 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    amenities.forEach { amenity ->
                        Text(
                            amenity.icon(),
                            color = HighwayWhite,
                            fontSize = if (ultraCompactLayout) 9.sp else if (compactLayout) 11.sp else 14.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        if (isRest) {
            Spacer(Modifier.width(3.dp))
            Box(
                modifier = Modifier
                    .size(if (ultraCompactLayout) 28.dp else if (compactLayout) 36.dp else 46.dp)
                    .background(Color(0xFF536477), RoundedCornerShape(6.dp))
                    .clickable(onClick = onInfoClick),
                contentAlignment = Alignment.Center
            ) {
                Text("i", color = HighwayWhite, fontSize = if (ultraCompactLayout) 18.sp else if (compactLayout) 24.sp else 30.sp, fontWeight = FontWeight.Black)
            }
        } else {
            Spacer(Modifier.width(3.dp))
        }
    }
}

@Composable
private fun HighwayFacilityMetrics(
    facility: HighwayFacility,
    currentProgressMeters: Double?,
    currentSpeedMetersPerSecond: Double?,
    plannedSecondsPerMeter: Double?,
    compactLayout: Boolean = false,
    ultraCompactLayout: Boolean = false
) {
    val currentProgress = normalizeHighwayPanelProgress(currentProgressMeters)
    val facilityProgress = normalizeHighwayPanelProgress(facility.routeProgressMeters)
    val rawRemaining = if (currentProgress != null && facilityProgress != null) {
        facilityProgress - currentProgress
    } else null
    val hasPassed = rawRemaining?.let { it < 0.0 } == true
    val remaining = rawRemaining?.coerceAtLeast(0.0)
    val distanceText = when {
        hasPassed -> "通過"
        remaining == null -> "—"
        remaining <= 0.0 -> "0m"
        remaining < 25.0 -> "<50m"
        remaining >= 1000.0 -> "%.1f".format(remaining / 1000.0) + "km"
        else -> "${(remaining / 50.0).roundToInt().coerceAtLeast(1) * 50}m"
    }

    // Blend the smoothed live GPS/demo speed with Mapbox's route-average pace.
    // When the vehicle is stationary, show that state instead of a misleading ETA.
    val routePace = plannedSecondsPerMeter
        ?.takeIf { it.isFinite() && it in 0.001..10.0 }
        ?: (1.0 / (80.0 / 3.6))
    val liveSpeed = currentSpeedMetersPerSecond
        ?.takeIf { it.isFinite() && it >= 0.8 }
    val secondsPerMeter = liveSpeed?.let { (0.8 / it) + (0.2 * routePace) } ?: routePace
    val stopped = currentSpeedMetersPerSecond?.let { it.isFinite() && it < 0.8 } == true
    val etaText = when {
        hasPassed -> "通過"
        remaining == null -> "—"
        remaining <= 0.0 -> "到着"
        stopped -> "停車中"
        remaining * secondsPerMeter < 60.0 -> "1分未満"
        else -> "${(remaining * secondsPerMeter / 60.0).roundToInt()}分"
    }
    Column(
        modifier = Modifier.fillMaxWidth().height(if (ultraCompactLayout) 38.dp else if (compactLayout) 50.dp else 70.dp)
            .background(HighwayCharcoal, RoundedCornerShape(5.dp))
            .border(0.8.dp, Color.White, RoundedCornerShape(5.dp))
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(etaText, color = HighwayWhite, fontSize = if (ultraCompactLayout) 10.sp else if (compactLayout) 12.sp else 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(distanceText, color = HighwayWhite, fontSize = if (ultraCompactLayout) 9.sp else if (compactLayout) 11.sp else 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

private fun HighwayAmenity.detailLabel(): String = when (this) {
    HighwayAmenity.GAS_STATION -> "⛽ ガソリンスタンド"
    HighwayAmenity.RESTAURANT -> "🍴 レストラン"
    HighwayAmenity.SHOP -> "🛍 ショップ"
    HighwayAmenity.CONVENIENCE_STORE -> "🏪 コンビニ"
    HighwayAmenity.PARK_AND_REST -> "🌳 休憩スペース"
    HighwayAmenity.RESTROOM -> "🚻 トイレ"
    HighwayAmenity.SHOWER -> "🚿 シャワー"
    HighwayAmenity.DRINKING_WATER -> "💧 給水"
    HighwayAmenity.ATM -> "ATM"
    HighwayAmenity.VENDING_MACHINE -> "🥤 自動販売機"
}

private fun HighwayAmenity.icon(): String = when (this) {
    HighwayAmenity.GAS_STATION -> "⛽"
    HighwayAmenity.RESTAURANT -> "🍴"
    HighwayAmenity.SHOP -> "🛍"
    HighwayAmenity.CONVENIENCE_STORE -> "🏪"
    HighwayAmenity.PARK_AND_REST -> "🌳"
    HighwayAmenity.RESTROOM -> "🚻"
    HighwayAmenity.SHOWER -> "🚿"
    HighwayAmenity.DRINKING_WATER -> "💧"
    HighwayAmenity.ATM -> "ATM"
    HighwayAmenity.VENDING_MACHINE -> "🥤"
}
