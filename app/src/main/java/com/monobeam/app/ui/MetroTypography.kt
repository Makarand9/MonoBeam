package com.monobeam.app.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.monobeam.app.R

// Airy Segoe UI Light aesthetic across the entire app (matching the 'offline' header)
val MetroFontFamily = FontFamily(
    Font(R.font.selawik_light, FontWeight.Light),
    Font(R.font.selawik_light, FontWeight.Normal),
    Font(R.font.selawik_light, FontWeight.Medium),
    Font(R.font.selawik_regular, FontWeight.SemiBold),
    Font(R.font.selawik_regular, FontWeight.Bold)
)

private val BaseTypo = Typography()

val MetroTypography = Typography(
    displayLarge = BaseTypo.displayLarge.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    displayMedium = BaseTypo.displayMedium.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    displaySmall = BaseTypo.displaySmall.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    headlineLarge = BaseTypo.headlineLarge.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    headlineMedium = BaseTypo.headlineMedium.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    headlineSmall = BaseTypo.headlineSmall.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    titleLarge = BaseTypo.titleLarge.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    titleMedium = BaseTypo.titleMedium.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    titleSmall = BaseTypo.titleSmall.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    bodyLarge = BaseTypo.bodyLarge.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    bodyMedium = BaseTypo.bodyMedium.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    bodySmall = BaseTypo.bodySmall.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    labelLarge = BaseTypo.labelLarge.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    labelMedium = BaseTypo.labelMedium.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    labelSmall = BaseTypo.labelSmall.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light)
)
