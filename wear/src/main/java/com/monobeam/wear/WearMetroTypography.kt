package com.monobeam.wear

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

// Airy Segoe UI Light aesthetic across the entire Wear OS app (matching 'offline')
val WearMetroFontFamily = FontFamily(
    Font(R.font.selawik_light, FontWeight.Light),
    Font(R.font.selawik_light, FontWeight.Normal),
    Font(R.font.selawik_light, FontWeight.Medium),
    Font(R.font.selawik_regular, FontWeight.SemiBold),
    Font(R.font.selawik_regular, FontWeight.Bold)
)

private val WearBaseTypo = Typography()

val WearMetroTypography = Typography(
    displayLarge = WearBaseTypo.displayLarge.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Light),
    displayMedium = WearBaseTypo.displayMedium.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Light),
    headlineLarge = WearBaseTypo.headlineLarge.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Light),
    headlineMedium = WearBaseTypo.headlineMedium.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Light),
    titleLarge = WearBaseTypo.titleLarge.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Light),
    titleMedium = WearBaseTypo.titleMedium.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Light),
    bodyLarge = WearBaseTypo.bodyLarge.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Light),
    bodyMedium = WearBaseTypo.bodyMedium.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Light),
    bodySmall = WearBaseTypo.bodySmall.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Light),
    labelLarge = WearBaseTypo.labelLarge.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Light),
    labelMedium = WearBaseTypo.labelMedium.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Light),
    labelSmall = WearBaseTypo.labelSmall.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Light)
)
