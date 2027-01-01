package com.de5des.justmanga.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.de5des.justmanga.data.MangaModelHelpers
import com.de5des.justmanga.data.ReadMode
import com.de5des.justmanga.data.Screen
import com.de5des.justmanga.engine.MangaReaderListener
import com.de5des.justmanga.engine.MangaReaderView
import com.de5des.justmanga.ui.components.IconBack
import com.de5des.justmanga.ui.components.IconNextVol
import com.de5des.justmanga.ui.components.IconPrevVol
import com.de5des.justmanga.ui.components.ReadingModeRail
import com.de5des.justmanga.ui.components.pressScaleClickable
import com.de5des.justmanga.ui.state.AppUiState
import com.de5des.justmanga.ui.theme.JustMangaTokens
import kotlin.math.roundToInt

@Composable
fun ReaderScreen(
    state: AppUiState,
    onCenterTap: (page: Int, total: Int, autoReadChapterId: String) -> Unit,
    onPageChange: (page: Int, total: Int, autoReadChapterId: String) -> Unit,
    onChapterLoaded: (pageCount: Int, page: Int) -> Unit,
    onBoundaryStep: (delta: Int) -> Unit,
    onExitReader: () -> Unit,
    onSetReaderMode: (ReadMode) -> Unit,
    onJumpToPage: (Int) -> Unit,
    onStepChapter: (Int) -> Unit,
) {
    val haptics = LocalHapticFeedback.current

    val latestCenterTap by rememberUpdatedState(onCenterTap)
    val latestPageChange by rememberUpdatedState(onPageChange)
    val latestChapterLoaded by rememberUpdatedState(onChapterLoaded)
    val latestBoundaryStep by rememberUpdatedState(onBoundaryStep)

    val ser = state.readerSeries()
    val seriesTitle = ser?.let { MangaModelHelpers.effectiveTitle(it, state.scrapedById) }.orEmpty()
    val chapterId = ser?.chapters?.getOrNull(state.readerChapterIndex)?.id.orEmpty()
    val hasPrev = state.readerChapterIndex > 0
    val nextChapter = ser?.chapters?.getOrNull(state.readerChapterIndex + 1)
    val hasNext = nextChapter != null
    val nextTitle = nextChapter?.title.orEmpty()
    val nextPath = nextChapter?.path.orEmpty()

    var scrubActive by remember { mutableStateOf(false) }
    var scrubPage by remember { mutableIntStateOf(state.readerPage) }

    LaunchedEffect(state.readerPage, state.readerHud, state.readerChapterPath) {
        if (!scrubActive) {
            scrubPage = state.readerPage
        }
        if (!state.readerHud) {
            scrubActive = false
        }
    }

    val isRtl = state.readerMode == ReadMode.Rtl
    val shownPage = if (scrubActive) scrubPage else state.readerPage
    val pageDisplay = if (state.readerTotal > 0) {
        "${MangaModelHelpers.pad2(shownPage + 1)} / ${MangaModelHelpers.pad2(state.readerTotal)}"
    } else {
        "..."
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(JustMangaTokens.PitchBlack),
    ) {
        // Battle-tested native AndroidView reader canvas (120Hz zero-relayout hot path)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                MangaReaderView(ctx).apply {
                    listener = object : MangaReaderListener {
                        override fun onCenterTap(page: Int, total: Int, mode: String, autoReadChapterId: String) {
                            latestCenterTap(page, total, autoReadChapterId)
                        }

                        override fun onPageChange(
                            page: Int,
                            total: Int,
                            cacheHit: Boolean,
                            decodeMs: Long,
                            autoReadChapterId: String,
                        ) {
                            latestPageChange(page, total, autoReadChapterId)
                        }

                        override fun onChapterLoaded(pageCount: Int, page: Int, openMs: Long) {
                            latestChapterLoaded(pageCount, page)
                        }

                        override fun onBoundaryStep(delta: Int) {
                            latestBoundaryStep(delta)
                        }
                    }
                }
            },
            update = { view ->
                if (state.screen != Screen.Reader) return@AndroidView
                view.applyState(
                    chapterPath = state.readerChapterPath,
                    readingMode = state.readerMode.engineCode,
                    initialPage = state.readerInitialPage,
                    jumpPage = state.readerJumpPage,
                    jumpNonce = state.readerJumpNonce,
                    volumeKeys = state.volumeKeys,
                    hasNextChapter = hasNext,
                    nextChapterTitle = nextTitle,
                    hasPrevChapter = hasPrev,
                    hudVisible = state.readerHud,
                    seriesId = state.readerSeriesId,
                    seriesTitle = seriesTitle,
                    chapterId = chapterId,
                    chapterTitle = state.readerChapterTitle,
                    chapterIndex = state.readerChapterIndex,
                    nextChapterPath = nextPath,
                )
            },
            onRelease = { view ->
                view.listener = null
                view.dispose()
            },
        )

        // Top HUD bar with crisp vertical gradient veil
        AnimatedVisibility(
            visible = state.readerHud,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.96f),
                            0.68f to Color.Black.copy(alpha = 0.82f),
                            1.0f to Color.Transparent,
                        )
                    )
                    .statusBarsPadding()
                    .padding(start = 12.dp, end = 14.dp, top = 8.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .semantics { contentDescription = "退出阅读" }
                        .pressScaleClickable(pressedScale = 0.88f) { onExitReader() },
                    contentAlignment = Alignment.Center,
                ) {
                    IconBack(color = JustMangaTokens.PaperWhite)
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = state.readerChapterTitle,
                        color = JustMangaTokens.PaperWhite,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = pageDisplay,
                        style = JustMangaTokens.MonoTabular,
                        color = JustMangaTokens.InkSub,
                        fontSize = 11.5.sp,
                    )
                }

                val badgeShape = RoundedCornerShape(JustMangaTokens.RadiusSharp)
                Box(
                    modifier = Modifier
                        .height(26.dp)
                        .clip(badgeShape)
                        .background(JustMangaTokens.InkBg.copy(alpha = 0.78f))
                        .border(1.dp, JustMangaTokens.HairlineStrong, badgeShape)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = state.readerMode.displayName,
                        color = JustMangaTokens.PaperWhite,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Floating page preview pill while dragging scrubber
        AnimatedVisibility(
            visible = state.readerHud && scrubActive && state.readerTotal > 0,
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut() + slideOutVertically { it / 3 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 144.dp),
        ) {
            val pillShape = RoundedCornerShape(JustMangaTokens.RadiusControl)
            Row(
                modifier = Modifier
                    .clip(pillShape)
                    .background(JustMangaTokens.InkBg.copy(alpha = 0.95f))
                    .border(1.dp, JustMangaTokens.Crimson, pillShape)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "P.${MangaModelHelpers.pad2(shownPage + 1)}",
                    style = JustMangaTokens.MonoTabular,
                    color = JustMangaTokens.PaperWhite,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "/ ${MangaModelHelpers.pad2(state.readerTotal)}",
                    style = JustMangaTokens.MonoTabular,
                    color = JustMangaTokens.InkMuted,
                    fontSize = 13.sp,
                )
            }
        }

        // Bottom HUD control deck: interactive RTL-aware scrubber + volume step + 3-mode rail
        AnimatedVisibility(
            visible = state.readerHud,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val leftStep = if (isRtl) 1 else -1
            val rightStep = if (isRtl) -1 else 1
            val stepBtnShape = RoundedCornerShape(JustMangaTokens.RadiusControl)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.20f to Color.Black.copy(alpha = 0.84f),
                            1.0f to Color.Black.copy(alpha = 0.96f),
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = JustMangaTokens.PagePaddingH)
                    .padding(top = 22.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(stepBtnShape)
                            .background(JustMangaTokens.InkSurface.copy(alpha = 0.9f))
                            .border(1.dp, JustMangaTokens.Hairline, stepBtnShape)
                            .semantics { contentDescription = if (isRtl) "下一卷" else "上一卷" }
                            .pressScaleClickable(pressedScale = 0.90f, haptic = HapticFeedbackType.TextHandleMove) {
                                onStepChapter(leftStep)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        IconPrevVol(color = JustMangaTokens.PaperWhite)
                    }

                    ReaderScrubberTrack(
                        shownPage = shownPage,
                        totalPages = state.readerTotal,
                        isRtl = isRtl,
                        scrubActive = scrubActive,
                        onScrubStart = { target ->
                            scrubActive = true
                            scrubPage = target
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        },
                        onScrubMove = { target ->
                            if (target != scrubPage) {
                                scrubPage = target
                            }
                        },
                        onScrubEnd = { target ->
                            scrubActive = false
                            scrubPage = target
                            if (target != state.readerPage) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onJumpToPage(target)
                            }
                        },
                        onScrubCancel = {
                            scrubActive = false
                            scrubPage = state.readerPage
                        },
                        modifier = Modifier.weight(1f).height(48.dp),
                    )

                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(stepBtnShape)
                            .background(JustMangaTokens.InkSurface.copy(alpha = 0.9f))
                            .border(1.dp, JustMangaTokens.Hairline, stepBtnShape)
                            .semantics { contentDescription = if (isRtl) "上一卷" else "下一卷" }
                            .pressScaleClickable(pressedScale = 0.90f, haptic = HapticFeedbackType.TextHandleMove) {
                                onStepChapter(rightStep)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        IconNextVol(color = JustMangaTokens.PaperWhite)
                    }
                }

                ReadingModeRail(
                    active = state.readerMode,
                    onSelect = onSetReaderMode,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun ReaderScrubberTrack(
    shownPage: Int,
    totalPages: Int,
    isRtl: Boolean,
    scrubActive: Boolean,
    onScrubStart: (Int) -> Unit,
    onScrubMove: (Int) -> Unit,
    onScrubEnd: (Int) -> Unit,
    onScrubCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ratio = when {
        totalPages > 1 -> (shownPage.toFloat() / (totalPages - 1).toFloat()).coerceIn(0f, 1f)
        totalPages == 1 -> 1f
        else -> 0f
    }
    val leftEndLbl = if (totalPages > 0) {
        if (isRtl) MangaModelHelpers.pad2(totalPages) else "01"
    } else ""
    val rightEndLbl = if (totalPages > 0) {
        if (isRtl) "01" else MangaModelHelpers.pad2(totalPages)
    } else ""

    val latestTotal by rememberUpdatedState(totalPages)
    val latestRtl by rememberUpdatedState(isRtl)
    val latestShown by rememberUpdatedState(shownPage)

    BoxWithConstraints(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val tot = latestTotal
                    if (tot <= 1 || size.width <= 1) return@detectTapGestures
                    val target = MangaModelHelpers.fractionToPage(
                        fraction = offset.x / size.width.toFloat(),
                        total = tot,
                        rtl = latestRtl,
                    )
                    onScrubEnd(target)
                }
            }
            .pointerInput(Unit) {
                var currentTarget = latestShown
                detectHorizontalDragGestures(
                    onDragStart = { startOffset ->
                        val tot = latestTotal
                        if (tot <= 1 || size.width <= 1) return@detectHorizontalDragGestures
                        currentTarget = MangaModelHelpers.fractionToPage(
                            fraction = startOffset.x / size.width.toFloat(),
                            total = tot,
                            rtl = latestRtl,
                        )
                        onScrubStart(currentTarget)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val tot = latestTotal
                        if (tot <= 1 || size.width <= 1) return@detectHorizontalDragGestures
                        currentTarget = MangaModelHelpers.fractionToPage(
                            fraction = change.position.x / size.width.toFloat(),
                            total = tot,
                            rtl = latestRtl,
                        )
                        onScrubMove(currentTarget)
                    },
                    onDragEnd = {
                        onScrubEnd(currentTarget)
                    },
                    onDragCancel = {
                        onScrubCancel()
                    },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val density = LocalDensity.current
        val trackWidthPx = with(density) { maxWidth.toPx() }
        val thumbSizeDp = 12.dp
        val thumbSizePx = with(density) { thumbSizeDp.toPx() }
        val maxThumbPx = (trackWidthPx - thumbSizePx).coerceAtLeast(0f)
        val thumbOffsetPx = if (isRtl) (1f - ratio) * maxThumbPx else ratio * maxThumbPx

        // 3dp progress rail
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(JustMangaTokens.PaperWhite.copy(alpha = 0.22f)),
        ) {
            Box(
                modifier = Modifier
                    .align(if (isRtl) Alignment.CenterEnd else Alignment.CenterStart)
                    .fillMaxWidth(ratio.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(JustMangaTokens.Crimson),
            )
        }

        // Thumb indicator
        Box(
            modifier = Modifier
                .offset { IntOffset(thumbOffsetPx.roundToInt(), 0) }
                .size(thumbSizeDp)
                .graphicsLayer {
                    val s = if (scrubActive) 1.35f else 1f
                    scaleX = s
                    scaleY = s
                }
                .clip(CircleShape)
                .background(JustMangaTokens.PaperWhite)
                .border(2.5.dp, JustMangaTokens.Crimson, CircleShape),
        )

        // End labels
        if (totalPages > 0) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = 1.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = leftEndLbl,
                    style = JustMangaTokens.MonoTabular,
                    color = JustMangaTokens.InkSub,
                    fontSize = 9.5.sp,
                )
                Text(
                    text = rightEndLbl,
                    style = JustMangaTokens.MonoTabular,
                    color = JustMangaTokens.InkSub,
                    fontSize = 9.5.sp,
                )
            }
        }
    }
}
