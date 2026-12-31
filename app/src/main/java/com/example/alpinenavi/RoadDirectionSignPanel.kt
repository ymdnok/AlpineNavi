package com.example.alpinenavi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A compact Japanese blue road-direction board backed by explicit OSM tags. */
@Composable
fun RoadDirectionSignPanel(sign: RoadDirectionSign, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .widthIn(min = 156.dp, max = 228.dp)
            .background(Color(0xFF0753A2), RoundedCornerShape(3.dp))
            .border(2.dp, Color.White, RoundedCornerShape(3.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (sign.arrows.isNotEmpty()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                sign.arrows.forEach { arrow ->
                    Text(
                        text = arrow,
                        color = Color.White,
                        fontSize = 22.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Black
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            sign.destinations.take(3).forEach { destination ->
                Text(
                    text = destination,
                    color = Color.White,
                    fontSize = 14.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (sign.roadReferences.isNotEmpty()) {
                Text(
                    text = sign.roadReferences.joinToString(" / "),
                    color = Color.White,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "© OpenStreetMap contributors",
                color = Color(0xFFD9E8F8),
                fontSize = 7.sp,
                lineHeight = 9.sp,
                maxLines = 1
            )
        }
    }
}
