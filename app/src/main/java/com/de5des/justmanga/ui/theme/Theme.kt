package com.de5des.justmanga.ui.theme

import androidx.compose.animation.core.SpringSpec
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Scheme A: "Ink & Paper · Editorial Panel"
 * Directly echoes the Eye-3 icon: deep ink black, warm paper white, razor cut corners, single crimson blade.
 */
object JustMangaTokens {
    val InkBg = Color(0xFF08080A)
    val PitchBlack = Color(0xFF000000)
    val InkSurface = Color(0xFF111114)
    val InkElevated = Color(0xFF18181D)
    val HeroBandTop = Color(0xFF131317)

    val PaperWhite = Color(0xFFF4F2EE)
    val InkSub = Color(0xFFA8A6A1)
    val InkMuted = Color(0xFF6D6B67)

    val Crimson = Color(0xFFE11D2E)
    val CrimsonTint = Color(0xFF1E0B0E)

    val Hairline = Color(0x1AFFFFFF)
    val HairlineStrong = Color(0x2EFFFFFF)

    // Strictly 2 corner radius steps: sharp cut paper feel
    val RadiusSharp = 3.dp
    val RadiusControl = 4.dp

    // Consistent 4dp / 8dp rhythm
    val PagePaddingH = 18.dp

    // Crisp manga-like springs (~160-190ms, zero overshoot)
    val SpringCrispFloat = SpringSpec<Float>(dampingRatio = 0.88f, stiffness = 520f)
    val SpringPanelFloat = SpringSpec<Float>(dampingRatio = 0.90f, stiffness = 420f)

    val MonoTabular = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
    )
}

private val JustMangaColorScheme = darkColorScheme(
    primary = JustMangaTokens.Crimson,
    onPrimary = JustMangaTokens.PaperWhite,
    background = JustMangaTokens.InkBg,
    onBackground = JustMangaTokens.PaperWhite,
    surface = JustMangaTokens.InkSurface,
    onSurface = JustMangaTokens.PaperWhite,
    surfaceVariant = JustMangaTokens.InkElevated,
    onSurfaceVariant = JustMangaTokens.InkSub,
    outline = JustMangaTokens.HairlineStrong,
    outlineVariant = JustMangaTokens.Hairline,
)

private val JustMangaTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 21.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.3).sp,
        color = JustMangaTokens.PaperWhite,
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Bold,
        color = JustMangaTokens.PaperWhite,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
        color = JustMangaTokens.PaperWhite,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        color = JustMangaTokens.InkSub,
    ),
)

@Composable
fun JustMangaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JustMangaColorScheme,
        typography = JustMangaTypography,
        content = content,
    )
}
