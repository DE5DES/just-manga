package com.de5des.justmanga.ui.theme

import androidx.compose.animation.core.SpringSpec
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Extreme Pure Monochrome ("极端纯黑白 · 无框极简") Design Tokens.
 * 100% solid achromatic surfaces (#000000 / #FFFFFF + neutral gray steps), micro-rounded square
 * geometry (4dp / 5dp / 3dp), and phone default system font with elevated weights.
 * Zero color accents, zero warm tint, zero glass/translucency.
 */
object JmColors {
    val BgPure = Color(0xFF000000)
    val BgCta = Color(0xFF0A0A0A)
    val BgWell = Color(0xFF0D0D0D)
    val BgPanel = Color(0xFF171717)
    val BgControlActive = Color(0xFF171717)
    val BgActive = Color(0xFF242424)

    val LineHair = Color(0xFF1F1F1F)
    val LineStrong = Color(0xFF333333)

    val InkPrimary = Color(0xFFFFFFFF)
    val InkSecondary = Color(0xFFB3B3B3)
    val InkTertiary = Color(0xFF808080)
    val InkMuted = Color(0xFF525252)

    val Accent = Color(0xFFFFFFFF)
    val OnAccent = Color(0xFF000000)
}

object JmRadii {
    val Cover = 4.dp
    val Ctrl = 5.dp
    val Inner = 3.dp

    val CoverShape = RoundedCornerShape(Cover)
    val CtrlShape = RoundedCornerShape(Ctrl)
    val InnerShape = RoundedCornerShape(Inner)
}

object JmMotion {
    val SpringCrispFloat = SpringSpec<Float>(dampingRatio = 0.88f, stiffness = 520f)
}

object JmType {
    val H1 = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 24.sp,
        lineHeight = 31.sp,
        fontWeight = FontWeight.Black,
        color = JmColors.InkPrimary,
        letterSpacing = (-0.4).sp,
    )
    val H2 = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 17.5.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.Black,
        color = JmColors.InkPrimary,
        letterSpacing = (-0.2).sp,
    )
    val Title = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 15.5.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Bold,
        color = JmColors.InkPrimary,
        letterSpacing = (-0.1).sp,
    )
    val Body = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 14.5.sp,
        lineHeight = 24.5.sp,
        fontWeight = FontWeight.Medium,
        color = JmColors.InkSecondary,
    )
    val Sub = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 13.sp,
        lineHeight = 19.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = JmColors.InkSecondary,
    )
    val Label = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Bold,
        color = JmColors.InkTertiary,
        letterSpacing = 0.4.sp,
    )
    val Micro = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 12.sp,
        lineHeight = 16.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = JmColors.InkTertiary,
    )

    val Num = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Bold,
        color = JmColors.InkPrimary,
        fontFeatureSettings = "tnum",
    )
    val NumSub = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.SemiBold,
        color = JmColors.InkSecondary,
        fontFeatureSettings = "tnum",
    )
    val NumMicro = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = JmColors.InkTertiary,
        fontFeatureSettings = "tnum",
    )
}
