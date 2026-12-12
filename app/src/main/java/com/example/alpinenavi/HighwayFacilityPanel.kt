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

private val HighwayPanelGreen = Color(0xFF087A35)
private val HighwayPanelText = Color(0xFFF4F6F4)
private val HighwayMuted = Color(0xFFB8C4BC)

/** Route-ordered highway facility list. Unknown SA/PA distinctions are never guessed. */
@Composable
fun HighwayFacilityPanel(
    facilities: List<HighwayFacility>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    lookupStatus: FacilityLookupStatus? = null
) {
    val ordered = orderFacilitiesAlongRoute(facilities)
    val selected = selectedIndex.coerceIn(0, (ordered.size - 1).coerceAtLeast(0))

    Column(
        modifier = modifier
            .background(Color(0xFF101820), RoundedCornerShape(6.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "高速道路 施設一覧",
                color = HighwayPanelText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Text(
                "${ordered.size}施設",
                color = HighwayMuted,
                fontSize = 12.sp
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "‹",
                color = if (selected > 0) Color.White else HighwayMuted.copy(alpha = 0.35f),
                fontSize = 24.sp,
                modifier = Modifier
                    .clickable(enabled = selected > 0) { onSelectedIndexChange(selected - 1) }
                    .padding(horizontal = 5.dp)
            )
            Text(
                "›",
                color = if (selected < ordered.lastIndex) Color.White else HighwayMuted.copy(alpha = 0.35f),
                fontSize = 24.sp,
                modifier = Modifier
                    .clickable(enabled = selected < ordered.lastIndex) { onSelectedIndexChange(selected + 1) }
                    .padding(horizontal = 5.dp)
            )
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
                    .background(Color(0xFF26323B), RoundedCornerShape(4.dp))
                    .padding(12.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                itemsIndexed(ordered) { index, facility ->
                    val isSelected = index == selected
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (isSelected) HighwayPanelGreen else Color(0xFF202C35),
                                RoundedCornerShape(4.dp)
                            )
                            .then(
                                if (isSelected) Modifier.border(
                                    1.dp, Color(0xFF8ED6A5), RoundedCornerShape(4.dp)
                                ) else Modifier
                            )
                            .clickable { onSelectedIndexChange(index) }
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                facility.type.label(),
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .background(Color(0xFF14552F), RoundedCornerShape(3.dp))
                                    .padding(horizontal = 5.dp, vertical = 3.dp)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                facility.name,
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                facility.routeProgressMeters?.let { "${(it / 1000.0).toInt()}km地点" } ?: "",
                                color = Color(0xFFD5E2D9),
                                fontSize = 10.sp
                            )
                        }
                        val details = listOfNotNull(
                            facility.roadName?.takeIf { it.isNotBlank() },
                            facility.direction?.takeIf { it.isNotBlank() } ?: "上下線未確認"
                        ).joinToString(" ・ ")
                        Text(details, color = Color(0xFFD5E2D9), fontSize = 10.sp)
                        val visible = facility.visibleAmenities()
                        if (visible.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                visible.forEach { amenity ->
                                    Text(
                                        amenity.label(),
                                        color = Color(0xFFE5EAE6),
                                        fontSize = 10.sp,
                                        modifier = Modifier
                                            .background(Color(0xFF315B43), RoundedCornerShape(3.dp))
                                            .padding(horizontal = 5.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                        if (facility.amenities.any { it.presence == FacilityPresence.UNKNOWN }) {
                            Text(
                                "表示のない設備は未確認です",
                                color = HighwayMuted,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }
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
