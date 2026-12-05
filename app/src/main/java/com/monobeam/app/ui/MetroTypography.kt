package com.monobeam.app.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.monobeam.app.R

val MetroFontFamily = FontFamily(
    Font(R.font.selawik_light, FontWeight.Light),
    Font(R.font.selawik_regular, FontWeight.Normal),
    Font(R.font.selawik_semibold, FontWeight.Medium),
    Font(R.font.selawik_semibold, FontWeight.SemiBold),
    Font(R.font.selawik_bold, FontWeight.Bold)
)

private val BaseTypo = Typography()

val MetroTypography = Typography(
    displayLarge = BaseTypo.displayLarge.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    displayMedium = BaseTypo.displayMedium.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    displaySmall = BaseTypo.displaySmall.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    headlineLarge = BaseTypo.headlineLarge.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light),
    headlineMedium = BaseTypo.headlineMedium.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Normal),
    headlineSmall = BaseTypo.headlineSmall.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Normal),
    titleLarge = BaseTypo.titleLarge.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.SemiBold),
    titleMedium = BaseTypo.titleMedium.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.SemiBold),
    titleSmall = BaseTypo.titleSmall.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.Medium),
    bodyLarge = BaseTypo.bodyLarge.copy(fontFamily = MetroFontFamily),
    bodyMedium = BaseTypo.bodyMedium.copy(fontFamily = MetroFontFamily),
    bodySmall = BaseTypo.bodySmall.copy(fontFamily = MetroFontFamily),
    labelLarge = BaseTypo.labelLarge.copy(fontFamily = MetroFontFamily, fontWeight = FontWeight.SemiBold),
    labelMedium = BaseTypo.labelMedium.copy(fontFamily = MetroFontFamily),
    labelSmall = BaseTypo.labelSmall.copy(fontFamily = MetroFontFamily)
)
