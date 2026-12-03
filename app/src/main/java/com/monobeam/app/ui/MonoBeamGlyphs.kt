package com.monobeam.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Straight
import androidx.compose.material.icons.filled.TurnLeft
import androidx.compose.material.icons.filled.TurnRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SplitContrastIcon(color: Color, modifier: Modifier = Modifier.size(20.dp)) {
    Canvas(modifier) {
        drawCircle(color = color, style = Stroke(width = 1.6.dp.toPx()))
        drawArc(color = color, startAngle = -90f, sweepAngle = 180f, useCenter = true)
    }
}

@Composable
fun MonoCompassBadge(headingDegrees: Float, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val fg = MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.18f)),
        modifier = modifier.size(48.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(30.dp).rotate(-headingDegrees)) {
                val cx = size.width / 2f
                drawLine(Color(0xFFFFB000), Offset(cx, 3.dp.toPx()), Offset(cx, size.height / 2f), strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round)
                drawLine(fg.copy(alpha = 0.45f), Offset(cx, size.height / 2f), Offset(cx, size.height - 3.dp.toPx()), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
            Text("N", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = fg, modifier = Modifier.align(Alignment.TopCenter).padding(top = 2.dp))
        }
    }
}

@Composable
fun LaneGuidanceBar(modifierName: String, modifier: Modifier = Modifier) {
    val leftActive = modifierName.contains("left")
    val rightActive = modifierName.contains("right")
    val straightActive = !leftActive && !rightActive
    val activeColor = MaterialTheme.colorScheme.onSurface
    val dimColor = activeColor.copy(alpha = 0.25f)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, activeColor.copy(alpha = 0.14f)),
        modifier = modifier
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.TurnLeft, "Left lane", tint = if (leftActive) activeColor else dimColor, modifier = Modifier.size(20.dp))
            Icon(Icons.Default.Straight, "Center lane", tint = if (straightActive) activeColor else dimColor, modifier = Modifier.size(20.dp))
            Icon(Icons.Default.TurnRight, "Right lane", tint = if (rightActive) activeColor else dimColor, modifier = Modifier.size(20.dp))
        }
    }
}
