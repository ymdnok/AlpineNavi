package com.example.alpinenavi

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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

/**
 * ALPINE-inspired facility panel. This is a reusable screen component and is
 * intentionally not wired into NaviScreen until a verified data provider exists.
 */
@Composable
fun HighwayFacilityPanel(
    facilities: List<HighwayFacility>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val ordered = orderFacilitiesAlongRoute(facilities)
    val index = selectedIndex.coerceIn(0, (ordered.size - 1).coerceAtLeast(0))
    val selected = ordered.getOrNull(index)

    Column(
        modifier = modifier
            .background(Color(0xFF101820), RoundedCornerShape(6.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "高速道路 施設情報",
                color = HighwayPanelText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Text(
                if (ordered.isEmpty()) "— / —" else "${index + 1} / ${ordered.size}",
                color = HighwayMuted,
                fontSize = 12.sp
            )
        }

        if (selected == null) {
            Text(
                "ルート上の施設情報は未取得です",
                color = HighwayMuted,
                fontSize = 13.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HighwayPanelGreen, RoundedCornerShape(4.dp))
                    .padding(12.dp)
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HighwayPanelGreen, RoundedCornerShape(4.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (selected.type) {\n                            HighwayFacilityType.IC -> "IC"\n                            HighwayFacilityType.JCT -> "JCT"\n                            HighwayFacilityType.SA -> "SA"\n                            HighwayFacilityType.PA -> "PA"\n                            HighwayFacilityType.REST_AREA -> "休憩施設"\n                        },
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(Color(0xFF14552F), RoundedCornerShape(3.dp))
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        selected.name,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
                val visible = selected.visibleAmenities()
                if (visible.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        visible.forEach { amenity ->
                            Text(
                                amenity.label(),
                                color = Color(0xFFE5EAE6),
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .background(Color(0xFF315B43), RoundedCornerShape(3.dp))
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "◀ 前の施設",
                color = if (index > 0) HighwayPanelText else HighwayMuted,
                modifier = Modifier
                    .background(Color(0xFF26323B), RoundedCornerShape(4.dp))
                    .clickable(enabled = index > 0) { onSelectedIndexChange(index - 1) }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
            Text(
                "次の施設 ▶",
                color = if (index < ordered.lastIndex) HighwayPanelText else HighwayMuted,
                modifier = Modifier
                    .background(Color(0xFF26323B), RoundedCornerShape(4.dp))
                    .clickable(enabled = index < ordered.lastIndex) { onSelectedIndexChange(index + 1) }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    }
}

private fun HighwayAmenity.label(): String = when (this) {
    HighwayAmenity.GAS_STATION -> "給油"
    HighwayAmenity.RESTAURANT -> "飲食"
    HighwayAmenity.SHOP -> "売店"
    HighwayAmenity.CONVENIENCE_STORE -> "コンビニ"
    HighwayAmenity.PARK_AND_REST -> "休憩・公園"
}
