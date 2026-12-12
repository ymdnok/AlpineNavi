package com.example.alpinenavi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
 * selectedIndex はページ先頭のインデックスとして扱う。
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
    lookupMessage: String? = null
) {
    val ordered = orderFacilitiesAlongRoute(facilities)
        .filter { it.type in setOf(HighwayFacilityType.IC, HighwayFacilityType.JCT, HighwayFacilityType.SA, HighwayFacilityType.PA) }
        .filter { currentProgressMeters == null || (it.routeProgressMeters ?: Double.MAX_VALUE) >= currentProgressMeters - 30.0 }
    val pageStart = if (ordered.isEmpty()) 0 else selectedIndex.coerceIn(0, ((ordered.lastIndex) / 3) * 3)
    val page = ordered.drop(pageStart).take(3)
    var infoFacility by remember { mutableStateOf<HighwayFacility?>(null) }

    Column(
        modifier = modifier
            .background(Color(0xFF11161C))
            .padding(horizontal = 7.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // 白枠の上向き矢印。押すたび次の3施設へ進み、最後のページから先頭へ戻る。
        Box(
            modifier = Modifier
                .size(width = 104.dp, height = 52.dp)
                .background(Color(0xFF26323E), RoundedCornerShape(5.dp))
                .border(2.dp, Color.White, RoundedCornerShape(5.dp))
                .clickable(enabled = ordered.size > 3) {
                    val next = pageStart + 3
                    onSelectedIndexChange(if (next >= ordered.size) 0 else next)
                },
            contentAlignment = Alignment.Center
        ) {
            Text("▲", color = HighwayWhite, fontSize = 29.sp, fontWeight = FontWeight.Black)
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
                Column(
                    modifier = Modifier.weight(0.78f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    page.asReversed().forEachIndexed { index, facility ->
                        HighwayFacilityRow(
                            facility = facility,
                            currentProgressMeters = currentProgressMeters,
                            onInfoClick = { infoFacility = facility }
                        )
                        if (index < page.lastIndex) {
                            Row(
                                modifier = Modifier.fillMaxWidth().height(22.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                facility.visibleAmenities().forEach { amenity ->
                                    Text(
                                        amenity.icon(),
                                        color = HighwayWhite,
                                        fontSize = 16.sp,
                                        modifier = Modifier.padding(horizontal = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                Column(
                    modifier = Modifier.weight(0.22f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    page.asReversed().forEach { facility ->
                        HighwayFacilityMetrics(facility, currentProgressMeters)
                        Spacer(Modifier.height(22.dp))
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

@Composable
private fun HighwayFacilityRow(
    facility: HighwayFacility,
    currentProgressMeters: Double?,
    onInfoClick: () -> Unit
) {
    val isJct = facility.type == HighwayFacilityType.JCT
    val isRest = facility.type == HighwayFacilityType.SA || facility.type == HighwayFacilityType.PA
    val typeLabel = when (facility.type) {
        HighwayFacilityType.IC -> "IC"
        HighwayFacilityType.JCT -> "JCT"
        HighwayFacilityType.SA -> "SA"
        HighwayFacilityType.PA -> "PA"
        HighwayFacilityType.REST_AREA -> ""
    }
    // 種別・名称は色付きの帯を敷かず、施設リストの緑背景に白文字で直接表示する。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(70.dp)
            .background(
                Brush.verticalGradient(listOf(HighwayDeepGreen, HighwayGreen)),
                RoundedCornerShape(7.dp)
            )
            .border(2.dp, Color.White, RoundedCornerShape(7.dp))
            .padding(horizontal = 5.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(43.dp)
                .height(54.dp)
                .background(Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            Text(
                typeLabel,
                color = HighwayWhite,
                fontSize = 27.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1
            )
        }
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(54.dp)
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(
                facility.name,
                color = HighwayWhite,
                fontSize = 18.sp,
                fontWeight = if (isJct || !isRest) FontWeight.Bold else FontWeight.Black,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (isRest) {
            Spacer(Modifier.width(3.dp))
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .background(Color(0xFF536477), RoundedCornerShape(6.dp))
                    .border(2.dp, Color.White, RoundedCornerShape(6.dp))
                    .clickable(onClick = onInfoClick),
                contentAlignment = Alignment.Center
            ) {
                Text("i", color = HighwayWhite, fontSize = 30.sp, fontWeight = FontWeight.Black)
            }
        } else {
            Spacer(Modifier.width(3.dp))
        }
    }
}

@Composable
private fun HighwayFacilityMetrics(facility: HighwayFacility, currentProgressMeters: Double?) {
    val remaining = if (currentProgressMeters != null && facility.routeProgressMeters != null) {
        (facility.routeProgressMeters!! - currentProgressMeters).coerceAtLeast(0.0)
    } else null
    val distanceText = remaining?.let {
        if (it >= 1000.0) "%.1f".format(it / 1000.0) + "km" else "${it.roundToInt()}m"
    } ?: "—"
    val etaText = remaining?.let { "${(it / 1000.0 / 80.0 * 60.0).roundToInt()}分" } ?: "—"
    Column(
        modifier = Modifier.fillMaxWidth().height(70.dp)
            .background(HighwayCharcoal, RoundedCornerShape(5.dp))
            .border(1.dp, Color.White, RoundedCornerShape(5.dp))
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(etaText, color = HighwayWhite, fontSize = 13.sp, maxLines = 1)
        Text(distanceText, color = HighwayWhite, fontSize = 12.sp, maxLines = 1)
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
