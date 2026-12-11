package com.aether.hifi.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Palette: obsidian, graphite and titanium surfaces; champagne for emphasis; cyan only for verified data. */
object AetherColors {
    val Obsidian = Color(0xFF07080A)
    val Midnight = Color(0xFF0C0E11)
    val Graphite = Color(0xFF14171B)
    val GraphiteRaised = Color(0xFF1C2025)
    val Hairline = Color(0xFF2A2F36)
    val Titanium = Color(0xFF8B929C)
    val Silver = Color(0xFFC8CCD2)
    val Platinum = Color(0xFFEDEEF0)
    val Champagne = Color(0xFFCBAE74)
    val ChampagneDim = Color(0xFF8F7A50)
    val Cyan = Color(0xFF6FB7C2)
    val Danger = Color(0xFFC96A5E)
}

private val AetherDarkColorScheme = darkColorScheme(
    primary = AetherColors.Champagne,
    onPrimary = AetherColors.Obsidian,
    secondary = AetherColors.Silver,
    onSecondary = AetherColors.Obsidian,
    tertiary = AetherColors.Cyan,
    onTertiary = AetherColors.Obsidian,
    background = AetherColors.Obsidian,
    onBackground = AetherColors.Platinum,
    surface = AetherColors.Graphite,
    onSurface = AetherColors.Platinum,
    surfaceVariant = AetherColors.GraphiteRaised,
    onSurfaceVariant = AetherColors.Silver,
    outline = AetherColors.Titanium,
    outlineVariant = AetherColors.Hairline,
    error = AetherColors.Danger,
    onError = AetherColors.Obsidian,
)

// System families on purpose: no font files are bundled yet. Serif carries editorial titles,
// sans carries reading text, monospace carries measured data.
private val Display = FontFamily.Serif
private val Body = FontFamily.SansSerif

private val AetherTypography = Typography(
    displayMedium = TextStyle(fontFamily = Display, fontWeight = FontWeight.Light, fontSize = 38.sp, lineHeight = 44.sp, letterSpacing = (-0.4).sp),
    headlineLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.Light, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.3).sp),
    headlineMedium = TextStyle(fontFamily = Display, fontWeight = FontWeight.Normal, fontSize = 28.sp, lineHeight = 34.sp),
    titleLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.Normal, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontFamily = Body, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontFamily = Body, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = Body, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.2.sp),
)

/** Text styles for measured values. */
object AetherText {
    val Data = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp)
    val DataSmall = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Normal, fontSize = 11.sp, lineHeight = 14.sp)
}

private val AetherShapes = Shapes(
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(18.dp),
)

@Composable
fun AetherTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AetherDarkColorScheme,
        typography = AetherTypography,
        shapes = AetherShapes,
        content = content,
    )
}
