package com.de5des.justmanga.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.de5des.justmanga.data.ReadMode
import com.de5des.justmanga.ui.theme.JustMangaTokens
import kotlin.math.roundToInt

/**
 * Tactile spring press scale modifier without heavy Material ripple blur.
 */
fun Modifier.pressScaleClickable(
    pressedScale: Float = 0.965f,
    haptic: HapticFeedbackType? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = JustMangaTokens.SpringCrispFloat,
        label = "pressScale",
    )
    val haptics = LocalHapticFeedback.current
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            onClick = {
                haptic?.let { haptics.performHapticFeedback(it) }
                onClick()
            },
        )
}

/**
 * Physical tankobon book spine groove overlay on the left edge of any manga cover.
 */
@Composable
fun BookSpineOverlay(modifier: Modifier = Modifier) {
    Row(modifier = modifier.width(5.dp).fillMaxHeight()) {
        Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.16f)))
        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.45f)))
        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.08f)))
    }
}

/**
 * Editorial section header with mono index tag and 1dp hairline rule.
 */
@Composable
fun EditorialSectionHeader(
    indexLabel: String,
    title: String,
    rightHint: String = "",
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = indexLabel,
                    style = JustMangaTokens.MonoTabular,
                    color = JustMangaTokens.Crimson,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = title,
                    color = JustMangaTokens.InkSub,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                )
            }
            if (rightHint.isNotEmpty()) {
                Text(
                    text = rightHint,
                    fontFamily = FontFamily.Monospace,
                    color = JustMangaTokens.InkMuted,
                    fontSize = 11.sp,
                )
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(JustMangaTokens.Hairline))
    }
}

/**
 * Spring-animated 3-way reading mode segmented rail (Webtoon / RTL / LTR).
 */
@Composable
fun ReadingModeRail(
    active: ReadMode,
    onSelect: (ReadMode) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
    compact: Boolean = false,
) {
    val animatedIndex by animateFloatAsState(
        targetValue = active.indexFloat(),
        animationSpec = JustMangaTokens.SpringCrispFloat,
        label = "modeRailPos",
    )
    val haptics = LocalHapticFeedback.current
    val outerShape = RoundedCornerShape(if (compact) 4.dp else 5.dp)
    val pillShape = RoundedCornerShape(if (compact) 2.5.dp else 3.dp)

    BoxWithConstraints(
        modifier = modifier
            .height(height)
            .clip(outerShape)
            .background(JustMangaTokens.InkSurface)
            .border(1.dp, JustMangaTokens.Hairline, outerShape)
            .padding(3.dp),
    ) {
        val segWidth = maxWidth / 3f
        Box(
            modifier = Modifier
                .offset { IntOffset((animatedIndex * segWidth.toPx()).roundToInt(), 0) }
                .width(segWidth)
                .fillMaxHeight()
                .clip(pillShape)
                .background(JustMangaTokens.Crimson),
        )
        Row(modifier = Modifier.fillMaxSize()) {
            listOf(ReadMode.Webtoon, ReadMode.Rtl, ReadMode.Ltr).forEach { mode ->
                val isSelected = active == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(mode)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = mode.displayName,
                        color = if (isSelected) JustMangaTokens.PaperWhite else JustMangaTokens.InkSub,
                        fontSize = if (compact) 12.sp else 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        letterSpacing = if (compact) 0.sp else 0.6.sp,
                    )
                }
            }
        }
    }
}

/**
 * Editorial floating toast banner with left crimson blade accent.
 */
@Composable
fun EditorialToastOverlay(
    message: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 24.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = message.isNotEmpty(),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            val shape = RoundedCornerShape(JustMangaTokens.RadiusControl)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(JustMangaTokens.InkElevated)
                    .border(1.dp, JustMangaTokens.HairlineStrong, shape),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(44.dp)
                        .background(JustMangaTokens.Crimson),
                )
                Text(
                    text = message,
                    color = JustMangaTokens.PaperWhite,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                )
            }
        }
    }
}

/**
 * Minimal crisp binary toggle switch matching the dark crimson palette.
 */
@Composable
fun EditorialSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val thumbProgress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = JustMangaTokens.SpringCrispFloat,
        label = "switchThumb",
    )
    val haptics = LocalHapticFeedback.current
    val trackShape = RoundedCornerShape(14.dp)
    val thumbShape = RoundedCornerShape(10.dp)

    Box(
        modifier = modifier
            .width(46.dp)
            .height(26.dp)
            .clip(trackShape)
            .background(if (checked) JustMangaTokens.Crimson else JustMangaTokens.InkElevated)
            .border(
                width = 1.dp,
                color = if (checked) JustMangaTokens.Crimson else JustMangaTokens.HairlineStrong,
                shape = trackShape,
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            }
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset((thumbProgress * 20.dp.toPx()).roundToInt(), 0) }
                .width(20.dp)
                .height(20.dp)
                .clip(thumbShape)
                .background(if (checked) JustMangaTokens.PaperWhite else JustMangaTokens.InkSub),
        )
    }
}

/**
 * Standard 1dp hairline rule with optional horizontal inset.
 */
@Composable
fun HairlineDivider(
    modifier: Modifier = Modifier,
    color: Color = JustMangaTokens.Hairline,
) {
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(color),
    )
}
