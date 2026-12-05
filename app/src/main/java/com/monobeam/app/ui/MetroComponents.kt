package com.monobeam.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Authentic 1:1 Windows Phone / Codename Metro Pivot Header:
 * Small uppercase eyebrow + massive 52.sp Light lowercase active title
 * with the dimmed next pivot bleeding off the right edge as a motion cue.
 */
@Composable
fun MetroPivotHeader(
    activeTitle: String,
    nextTitle: String,
    onNextClick: () -> Unit,
    eyebrow: String = "MONOBEAM"
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = eyebrow,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.8.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.52f)
        )
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                text = activeTitle.lowercase(),
                fontSize = 52.sp,
                fontWeight = FontWeight.Light,
                lineHeight = 56.sp,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                softWrap = false
            )
            Spacer(Modifier.width(22.dp))
            Text(
                text = nextTitle.lowercase(),
                fontSize = 52.sp,
                fontWeight = FontWeight.Light,
                lineHeight = 56.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.28f),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.clickable(onClick = onNextClick)
            )
        }
    }
}

@Composable
fun MetroSectionLabel(title: String) {
    Text(
        text = title.uppercase(),
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.5.sp,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.50f),
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

/**
 * Authentic Windows Phone flat rectangular Metro toggle switch (zero bubbly ovals, zero purple).
 */
@Composable
fun MetroSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 30.dp else 2.dp,
        animationSpec = tween(180),
        label = "MetroSwitchOffset"
    )
    val trackColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.16f),
        animationSpec = tween(180),
        label = "MetroSwitchTrack"
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground,
        animationSpec = tween(180),
        label = "MetroSwitchThumb"
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null
        ) { onCheckedChange(!checked) }
    ) {
        Text(
            text = if (checked) "on" else "off",
            fontSize = 13.sp,
            fontWeight = FontWeight.Light,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (checked) 0.9f else 0.45f)
        )
        Box(
            modifier = Modifier
                .width(50.dp)
                .height(22.dp)
                .background(trackColor, RoundedCornerShape(0.dp)),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .width(18.dp)
                    .height(18.dp)
                    .background(thumbColor, RoundedCornerShape(0.dp))
            )
        }
    }
}

@Composable
fun MetroSegmentedOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        animationSpec = tween(180),
        label = "MetroSegBg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f),
        animationSpec = tween(180),
        label = "MetroSegFg"
    )
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(0.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label.lowercase(),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Light,
            color = fg,
            maxLines = 1
        )
    }
}

@Composable
fun MetroFlatButton(
    label: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    modifier: Modifier = Modifier
) {
    val bg = if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
    val fg = if (primary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground
    Box(
        modifier = modifier
            .height(40.dp)
            .background(bg, RoundedCornerShape(0.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label.lowercase(),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg
        )
    }
}
