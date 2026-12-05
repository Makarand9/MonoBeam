package com.monobeam.wear

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

val WearMetroFontFamily = FontFamily(
    Font(R.font.selawik_light, FontWeight.Light),
    Font(R.font.selawik_regular, FontWeight.Normal),
    Font(R.font.selawik_semibold, FontWeight.Medium),
    Font(R.font.selawik_semibold, FontWeight.SemiBold),
    Font(R.font.selawik_bold, FontWeight.Bold)
)

private val WearBaseTypo = Typography()

val WearMetroTypography = Typography(
    displayLarge = WearBaseTypo.displayLarge.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Light),
    displayMedium = WearBaseTypo.displayMedium.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Light),
    headlineLarge = WearBaseTypo.headlineLarge.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Light),
    headlineMedium = WearBaseTypo.headlineMedium.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.Normal),
    titleLarge = WearBaseTypo.titleLarge.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.SemiBold),
    titleMedium = WearBaseTypo.titleMedium.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.SemiBold),
    bodyLarge = WearBaseTypo.bodyLarge.copy(fontFamily = WearMetroFontFamily),
    bodyMedium = WearBaseTypo.bodyMedium.copy(fontFamily = WearMetroFontFamily),
    bodySmall = WearBaseTypo.bodySmall.copy(fontFamily = WearMetroFontFamily),
    labelLarge = WearBaseTypo.labelLarge.copy(fontFamily = WearMetroFontFamily, fontWeight = FontWeight.SemiBold),
    labelMedium = WearBaseTypo.labelMedium.copy(fontFamily = WearMetroFontFamily),
    labelSmall = WearBaseTypo.labelSmall.copy(fontFamily = WearMetroFontFamily)
)
