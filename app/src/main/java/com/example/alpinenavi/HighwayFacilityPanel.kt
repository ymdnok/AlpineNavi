package com.example.alpinenavi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private val HighwayPanelGreen = Color(0xFF087A35)
private val HighwayPanelText = Color(0xFFF4F6F4)
private val HighwayMuted = Color(0xFFB8C4BC)
private val HighwayPanelBg = Color(0xFF101820)
private val HighwayCardBg = Color(0xFF202C35)

/** Route-ordered highway facility list. Unknown SA/PA distinctions are never guessed. */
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
    val selected = selectedIndex.coerceIn(0, (ordered.size - 1).coerceAtLeast(0))
    val selectedFacility = ordered.getOrNull(selected)

    Column(
        modifier = modifier
            .background(HighwayPanelBg, RoundedCornerShape(7.dp))
            .border(1.dp, Color(0xFF35434D), RoundedCornerShape(7.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("HIGHWAY INFORMATION", color = Color(0xFF8ED6A5), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("高速道路 施設案内", color = HighwayPanelText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Text(
                if (ordered.isEmpty()) "—" else "${ordered.size} 施設",
                color = HighwayMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .background(Color(0xFF263640), RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            )
        }

        lookupMessage?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = HighwayMuted, fontSize = 9.sp)
        }

        if (ordered.isEmpty()) {
            val statusText = when {
                loading -> "高速道路の施設情報を取得しています…"
                lookupStatus == FacilityLookupStatus.FAILED -> "施設情報を取得できませんでした"
                lookupStatus == FacilityLookupStatus.NOT_CONFIGURED -> "施設情報の提供元が設定されていません"
                lookupStatus == FacilityLookupStatus.AVAILABLE -> "このルートで確認できる施設情報はありません"
                else -> "ルート上の施設情報は未取得です"
            }
            Text(
                statusText,
                color = HighwayMuted,
                fontSize = 13.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HighwayCardBg, RoundedCornerShape(5.dp))
                    .padding(14.dp)
            )
        } else {
            selectedFacility?.let { facility ->
                val remaining = if (currentProgressMeters != null && facility.routeProgressMeters != null) {
                    (facility.routeProgressMeters!! - currentProgressMeters).coerceAtLeast(0.0)
                } else null
                Column(
                    Modifier.fillMaxWidth()
                        .background(Color(0xFF153B2A), RoundedCornerShape(6.dp))
                        .border(1.dp, Color(0xFF398B58), RoundedCornerShape(6.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            facility.type.label(),
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .background(HighwayPanelGreen, RoundedCornerShape(3.dp))
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            facility.name,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            remaining?.let { if (it >= 1000) "あと %.1f km".format(it / 1000.0) else "あと ${it.roundToInt()} m" }
                                ?: facility.routeProgressMeters?.let { "%.1f km地点".format(it / 1000.0) }
                                ?: "距離未確認",
                            color = Color(0xFFFFD27A),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            facility.direction?.takeIf { it.isNotBlank() } ?: "上下線未確認",
                            color = Color(0xFFD5E2D9),
                            fontSize = 11.sp
                        )
                    }
                    facility.roadName?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = Color(0xFFD5E2D9), fontSize = 10.sp)
                    }
                    val visible = facility.visibleAmenities()
                    if (visible.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            visible.forEach { amenity ->
                                Text(
                                    amenity.label(),
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .background(Color(0xFF315B43), RoundedCornerShape(3.dp))
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                )
                            }
                        }
                    } else {
                        Text("設備情報は未確認です", color = HighwayMuted, fontSize = 10.sp)
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("ルート上の施設", color = HighwayMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text(
                    "${selected + 1} / ${ordered.size}",
                    color = HighwayPanelText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "‹",
                    color = if (selected > 0) Color.White else HighwayMuted.copy(alpha = 0.35f),
                    fontSize = 22.sp,
                    modifier = Modifier
                        .clickable(enabled = selected > 0) { onSelectedIndexChange(selected - 1) }
                        .padding(start = 8.dp, end = 5.dp)
                )
                Text(
                    "›",
                    color = if (selected < ordered.lastIndex) Color.White else HighwayMuted.copy(alpha = 0.35f),
                    fontSize = 22.sp,
                    modifier = Modifier
                        .clickable(enabled = selected < ordered.lastIndex) { onSelectedIndexChange(selected + 1) }
                        .padding(horizontal = 5.dp)
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 220.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(ordered) { index, facility ->
                    val isSelected = index == selected
                    val remaining = if (currentProgressMeters != null && facility.routeProgressMeters != null) {
                        (facility.routeProgressMeters!! - currentProgressMeters).coerceAtLeast(0.0)
                    } else null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isSelected) Color(0xFF263F32) else HighwayCardBg, RoundedCornerShape(4.dp))
                            .then(
                                if (isSelected) Modifier.border(1.dp, Color(0xFF70B887), RoundedCornerShape(4.dp))
                                else Modifier
                            )
                            .clickable { onSelectedIndexChange(index) }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            facility.type.label(),
                            color = Color(0xFFBDE8C9),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(48.dp)
                        )
                        Text(
                            facility.name,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            remaining?.let { if (it >= 1000) "%.1fkm".format(it / 1000.0) else "${it.roundToInt()}m" }
                                ?: "",
                            color = Color(0xFFFFD27A),
                            fontSize = 10.sp
                        )
                    }
                }
            }
            Text("設備表示はデータで確認できた項目のみです", color = HighwayMuted, fontSize = 9.sp)
        }
    }
}

private fun HighwayFacilityType.label(): String = when (this) {
    HighwayFacilityType.IC -> "IC"
    HighwayFacilityType.JCT -> "JCT"
    HighwayFacilityType.SA -> "SA"
    HighwayFacilityType.PA -> "PA"
    HighwayFacilityType.REST_AREA -> "休憩施設"
}

private fun HighwayAmenity.label(): String = when (this) {
    HighwayAmenity.GAS_STATION -> "給油"
    HighwayAmenity.RESTAURANT -> "飲食"
    HighwayAmenity.SHOP -> "売店"
    HighwayAmenity.CONVENIENCE_STORE -> "コンビニ"
    HighwayAmenity.PARK_AND_REST -> "休憩・公園"
    HighwayAmenity.RESTROOM -> "トイレ"
    HighwayAmenity.SHOWER -> "シャワー"
    HighwayAmenity.DRINKING_WATER -> "飲料水"
    HighwayAmenity.ATM -> "ATM"
    HighwayAmenity.VENDING_MACHINE -> "自販機"
}
