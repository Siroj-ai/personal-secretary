package com.personalsecretary.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Obsidian Aurora Glass — 2026 Digital Companion palette
val ObsidianBg = Color(0xFF070A10)
val CardSurface = Color(0xFF101521)
val CardSurfaceElevated = Color(0xFF171F30)
val CardBorder = Color(0xFF222D44)
val GlassHighlight = Color(0x22FFFFFF)
val GlassDockSurface = Color(0xEB0D1320)
val AccentGold = Color(0xFFE5BF68)
val AccentGoldSoft = Color(0xFF292112)
val AuroraSapphire = Color(0xFF3B82F6)
val EmeraldAccent = Color(0xFF34D399)
val SkyAccent = Color(0xFF38BDF8)
val CoralAccent = Color(0xFFF87171)
val VioletAccent = Color(0xFFA78BFA)
val TextPrimary = Color(0xFFF4F7FC)
val TextSecondary = Color(0xFFB5C1D6)
val TextMuted = Color(0xFF7B8BA6)

private val ExecutiveColorScheme = darkColorScheme(
    primary = AccentGold,
    onPrimary = Color(0xFF181207),
    primaryContainer = AccentGoldSoft,
    onPrimaryContainer = AccentGold,
    secondary = EmeraldAccent,
    onSecondary = Color(0xFF062018),
    tertiary = SkyAccent,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = CardSurface,
    onSurface = TextPrimary,
    surfaceVariant = CardSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = CardBorder,
    error = CoralAccent,
    onError = Color(0xFF2A0808)
)

private val ExecutiveTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 23.sp,
        lineHeight = 29.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.4).sp,
        fontFeatureSettings = "tnum"
    ),
    titleLarge = TextStyle(
        fontSize = 19.sp,
        lineHeight = 25.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
        fontFeatureSettings = "tnum"
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum"
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum"
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal
    ),
    bodyMedium = TextStyle(
        fontSize = 13.5.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Normal
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = "tnum"
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.25.sp,
        fontFeatureSettings = "tnum"
    )
)

@Composable
fun PersonalSecretaryTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ExecutiveColorScheme,
        typography = ExecutiveTypography,
        content = content
    )
}
