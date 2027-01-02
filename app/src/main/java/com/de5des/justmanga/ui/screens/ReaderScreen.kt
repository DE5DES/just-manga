package com.de5des.justmanga.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.de5des.justmanga.data.MangaModelHelpers
import com.de5des.justmanga.data.ReadMode
import com.de5des.justmanga.data.Screen
import com.de5des.justmanga.engine.MangaReaderListener
import com.de5des.justmanga.engine.MangaReaderView
import com.de5des.justmanga.ui.components.BackIconButton
import com.de5des.justmanga.ui.components.IconNextVol
import com.de5des.justmanga.ui.components.IconPrevVol
import com.de5des.justmanga.ui.components.JmText
import com.de5des.justmanga.ui.components.ReadingModeRail
import com.de5des.justmanga.ui.state.AppUiState
import com.de5des.justmanga.ui.theme.JmColors
import com.de5des.justmanga.ui.theme.JmRadii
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
            .background(JmColors.BgPure),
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

        // 100% Solid Pure-Black Top HUD Bar (Zero Translucency, High Contrast over White Manga Pages)
        AnimatedVisibility(
            visible = state.readerHud,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(JmColors.BgPure)
                    .statusBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 14.dp, top = 8.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BackIconButton(onClick = onExitReader, description = "退出阅读")

                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        JmText(
                            text = state.readerChapterTitle,
                            style = TextStyle(
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Black,
                                color = JmColors.InkPrimary,
                            ),
                            maxLines = 1,
                        )
                        JmText(
                            text = pageDisplay,
                            style = TextStyle(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = JmColors.InkSecondary,
                                fontFeatureSettings = "tnum",
                            ),
                            maxLines = 1,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .height(26.dp)
                            .clip(JmRadii.InnerShape)
                            .background(JmColors.BgPanel)
                            .border(1.dp, JmColors.LineStrong, JmRadii.InnerShape)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        JmText(
                            text = state.readerMode.displayName,
                            style = TextStyle(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = JmColors.InkPrimary,
                            ),
                            maxLines = 1,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(JmColors.LineHair),
                )
            }
        }

        // Solid Pure-Black Floating Page Preview Badge while Scrubbing
        AnimatedVisibility(
            visible = state.readerHud && scrubActive && state.readerTotal > 0,
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut() + slideOutVertically { it / 3 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 142.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(JmRadii.CtrlShape)
                    .background(JmColors.BgWell)
                    .border(1.2.dp, JmColors.Accent, JmRadii.CtrlShape)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                JmText(
                    text = "P.${MangaModelHelpers.pad2(shownPage + 1)}",
                    style = TextStyle(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black,
                        color = JmColors.InkPrimary,
                        fontFeatureSettings = "tnum",
                    ),
                )
                JmText(
                    text = "/ ${MangaModelHelpers.pad2(state.readerTotal)}",
                    style = TextStyle(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = JmColors.InkTertiary,
                        fontFeatureSettings = "tnum",
                    ),
                )
            }
        }

        // 100% Solid Pure-Black Bottom HUD Control Deck
        AnimatedVisibility(
            visible = state.readerHud,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val leftStep = if (isRtl) 1 else -1
            val rightStep = if (isRtl) -1 else 1

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(JmColors.BgPure)
                    .navigationBarsPadding(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(JmColors.LineHair),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ReaderStepButton(
                            description = if (isRtl) "下一卷" else "上一卷",
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onStepChapter(leftStep)
                            },
                        ) {
                            IconPrevVol(color = JmColors.InkPrimary)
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
                            modifier = Modifier.weight(1f).height(46.dp),
                        )

                        ReaderStepButton(
                            description = if (isRtl) "上一卷" else "下一卷",
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onStepChapter(rightStep)
                            },
                        ) {
                            IconNextVol(color = JmColors.InkPrimary)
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
}

@Composable
private fun ReaderStepButton(
    description: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed = interaction.collectIsPressedAsState().value
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(JmRadii.CtrlShape)
            .background(if (pressed) JmColors.BgActive else JmColors.BgWell)
            .border(1.dp, JmColors.LineStrong, JmRadii.CtrlShape)
            .semantics { contentDescription = description }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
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

        // 3dp solid monochrome progress rail
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(JmColors.LineStrong),
        ) {
            Box(
                modifier = Modifier
                    .align(if (isRtl) Alignment.CenterEnd else Alignment.CenterStart)
                    .fillMaxWidth(ratio.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(JmColors.Accent),
            )
        }

        // Crisp 3dp micro-rounded square pure-white thumb
        Box(
            modifier = Modifier
                .offset { IntOffset(thumbOffsetPx.roundToInt(), 0) }
                .size(thumbSizeDp)
                .graphicsLayer {
                    val s = if (scrubActive) 1.3f else 1f
                    scaleX = s
                    scaleY = s
                }
                .clip(JmRadii.InnerShape)
                .background(JmColors.Accent),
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
                JmText(
                    text = leftEndLbl,
                    style = TextStyle(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = JmColors.InkTertiary,
                        fontFeatureSettings = "tnum",
                    ),
                )
                JmText(
                    text = rightEndLbl,
                    style = TextStyle(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = JmColors.InkTertiary,
                        fontFeatureSettings = "tnum",
                    ),
                )
            }
        }
    }
}
