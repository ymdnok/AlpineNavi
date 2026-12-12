package com.example.alpinenavi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import kotlin.math.roundToInt

private val HighwayPanelText = Color(0xFFF4F6F4)
private val HighwayMuted = Color(0xFFB8C4BC)
private val HighwayPanelBg = Color(0xFF101820)
private val HighwayCardBg = Color(0xFF202C35)

/** 次に通過するIC/JCT/SA/PAを最大3件、進行順に表示する簡潔なハイウェイパネル。 */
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
        .take(3)

    Column(
        modifier = modifier
            .background(HighwayPanelBg, RoundedCornerShape(7.dp))
            .border(1.dp, Color(0xFF35434D), RoundedCornerShape(7.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // ハイウェイモードの進行方向表示。ページ数や施設説明は表示しない。
        Text("↑", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black)

        if (ordered.isEmpty()) {
            val statusText = when {
                loading -> "施設情報を取得しています…"
                lookupStatus == FacilityLookupStatus.FAILED -> "施設情報を取得できませんでした"
                lookupStatus == FacilityLookupStatus.NOT_CONFIGURED -> "施設情報が設定されていません"
                lookupStatus == FacilityLookupStatus.AVAILABLE -> "この先の施設情報はありません"
                else -> "施設情報を取得しています…"
            }
            Text(statusText, color = HighwayMuted, fontSize = 12.sp)
        } else {
            ordered.forEachIndexed { index, facility ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF202C35), RoundedCornerShape(5.dp))
                            .border(1.dp, Color(0xFF43535E), RoundedCornerShape(5.dp))
                            .clickable { onSelectedIndexChange(index) }
                            .padding(horizontal = 9.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            facility.type.label(),
                            color = Color(0xFFBDE8C9),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier
                                .background(Color(0xFF245B3B), RoundedCornerShape(3.dp))
                                .padding(horizontal = 7.dp, vertical = 5.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            facility.name,
                            color = HighwayPanelText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        val remaining = if (currentProgressMeters != null && facility.routeProgressMeters != null) {
                            (facility.routeProgressMeters!! - currentProgressMeters).coerceAtLeast(0.0)
                        } else null
                        Text(
                            remaining?.let { if (it >= 1000) "%.1fkm".format(it / 1000.0) else "${it.roundToInt()}m" } ?: "",
                            color = Color(0xFFFFD27A),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // 各施設で確認済みの設備だけを、リスト項目の間に横並びで表示。
                    val amenities = facility.visibleAmenities()
                    if (amenities.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            amenities.forEach { amenity ->
                                Text(
                                    amenity.icon(),
                                    color = Color.White,
                                    fontSize = 19.sp,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                                )
                            }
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
