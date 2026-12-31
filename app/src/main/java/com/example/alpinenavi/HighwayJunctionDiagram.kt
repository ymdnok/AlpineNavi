package com.example.alpinenavi

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * A compact top-down branch schematic from Mapbox Directions intersection bearings.
 * It is displayed only when both incoming and selected outgoing bearings are known.
 */
@Composable
fun HighwayJunctionDiagram(
    step: Step,
    distanceMeters: Int?,
    modifier: Modifier = Modifier
) {
    val incoming = step.junctionArms.firstOrNull { it.isApproach }
    val chosen = step.junctionArms.firstOrNull { it.isRoute }
    if (incoming == null || chosen == null) return

    val title = when (step.type) {
        "off ramp" -> "IC 出口分岐"
        "on ramp" -> "高速道路 合流"
        "fork" -> "JCT 分岐"
        else -> "高速道路 分岐"
    }
    val destination = step.label.ifBlank { step.exits }.ifBlank { step.text }
    val distanceLabel = distanceMeters?.let {
        if (it >= 1000) "%.1fkm".format(it / 1000.0) else "${it}m"
    }.orEmpty()

    Box(
        modifier = modifier
            .background(Color(0xFF07131C), RoundedCornerShape(7.dp))
            .border(1.dp, Color(0xFF4E718A), RoundedCornerShape(7.dp))
    ) {
        Canvas(Modifier.fillMaxSize().padding(top = 13.dp, bottom = 2.dp)) {
            val center = Offset(size.width * 0.5f, size.height * 0.59f)
            val radius = min(size.width * 0.37f, size.height * 0.43f)
            val incomingBearing = incoming.bearingDegrees
            step.junctionArms.forEach { arm ->
                val relative = (arm.bearingDegrees - incomingBearing + 360) % 360
                // Incoming bearing points back toward the vehicle, so it is placed at screen bottom.
                val screenAngle = Math.toRadians((180 + relative).toDouble())
                val direction = Offset(sin(screenAngle).toFloat(), -cos(screenAngle).toFloat())
                val end = Offset(
                    center.x + direction.x * radius,
                    center.y + direction.y * radius
                )
                val color = when {
                    arm.isRoute -> Color(0xFF18D8E5)
                    arm.entryAllowed == false -> Color(0xFF39454E)
                    arm.isApproach -> Color(0xFFB7C5CF)
                    else -> Color(0xFF718493)
                }
                drawLine(
                    color = Color(0xFF263846),
                    start = center,
                    end = end,
                    strokeWidth = 13.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = color,
                    start = center,
                    end = end,
                    strokeWidth = if (arm.isRoute) 7.dp.toPx() else 5.dp.toPx(),
                    cap = StrokeCap.Round
                )
                if (arm.isRoute) {
                    drawCircle(color, radius = 4.dp.toPx(), center = end)
                }
            }
            drawCircle(Color.White, radius = 4.dp.toPx(), center = center)
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                title,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1
            )
            Text(
                destination,
                modifier = Modifier.weight(1f).padding(start = 7.dp),
                color = Color(0xFFD8E6EF),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (distanceLabel.isNotBlank()) {
                Text(
                    distanceLabel,
                    color = Color(0xFF55E4F0),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}
