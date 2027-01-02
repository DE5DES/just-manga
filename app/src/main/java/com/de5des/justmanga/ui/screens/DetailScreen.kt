package com.de5des.justmanga.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.de5des.justmanga.data.ChapterItem
import com.de5des.justmanga.data.MangaModelHelpers
import com.de5des.justmanga.ui.components.BackIconButton
import com.de5des.justmanga.ui.components.IconArrowRight
import com.de5des.justmanga.ui.components.IconCheck
import com.de5des.justmanga.ui.components.JmText
import com.de5des.justmanga.ui.components.LazyListFastScrubber
import com.de5des.justmanga.ui.components.MangaCoverImage
import com.de5des.justmanga.ui.components.MinimalSpinner
import com.de5des.justmanga.ui.components.PlainTextButton
import com.de5des.justmanga.ui.components.SolidConcreteButton
import com.de5des.justmanga.ui.components.SolidPrimaryButton
import com.de5des.justmanga.ui.state.AppUiState
import com.de5des.justmanga.ui.theme.JmColors
import com.de5des.justmanga.ui.theme.JmRadii
import com.de5des.justmanga.ui.theme.JmType
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onManualScrape: (String) -> Unit,
    onToggleSummary: () -> Unit,
    onStartOrContinue: (String) -> Unit,
    onOpenChapter: (String, Int) -> Unit,
    onMarkChapterRead: (String, Boolean) -> Unit,
    onMarkChaptersUpTo: (String, Int) -> Unit,
) {
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listBottomPad = bottomInset + 36.dp
    val ser = state.selectedSeries()
    val haptics = LocalHapticFeedback.current
    var menuChapter by remember { mutableStateOf<Pair<Int, ChapterItem>?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(JmColors.BgPure),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Clean Frameless Header Bar (Just Seen alignment: no divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = topInset)
                    .height(46.dp)
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackIconButton(onClick = onBack, description = "返回书架")

                if (ser != null) {
                    val isScraping = state.scrapeBusy && state.scrapeSeriesId == ser.id
                    val syncInteraction = remember { MutableInteractionSource() }
                    val syncPressed = syncInteraction.collectIsPressedAsState().value
                    Row(
                        modifier = Modifier
                            .clip(JmRadii.CtrlShape)
                            .graphicsLayer { alpha = if (syncPressed) 0.55f else 1f }
                            .clickable(
                                enabled = !isScraping,
                                interactionSource = syncInteraction,
                                indication = null,
                            ) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onManualScrape(ser.id)
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isScraping) {
                            MinimalSpinner(color = JmColors.InkPrimary, size = 14.dp, strokeWidth = 1.8.dp)
                        }
                        JmText(
                            text = if (isScraping) "同步中" else "更新资料",
                            style = TextStyle(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isScraping) JmColors.InkPrimary else JmColors.InkSecondary,
                            ),
                        )
                    }
                }
            }

            if (ser == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    JmText(text = "未找到该漫画", style = JmType.Sub)
                }
            } else {
                val prog = state.progressFor(ser.id)
                val readCnt = MangaModelHelpers.countReadInSeries(ser, state.readChapters)
                val title = MangaModelHelpers.effectiveTitle(ser, state.scrapedById)
                val cover = MangaModelHelpers.effectiveCover(ser, state.scrapedById)
                val author = MangaModelHelpers.effectiveAuthor(ser, state.scrapedById)
                val genres = MangaModelHelpers.formatGenresEditorial(
                    MangaModelHelpers.effectiveGenres(ser, state.scrapedById)
                )
                val summary = MangaModelHelpers.effectiveSummary(ser, state.scrapedById)

                val ctaMain = if (prog != null) "继续阅读" else "开始阅读"
                val ctaSub = if (prog != null) {
                    "${prog.chapterTitle} · P.${MangaModelHelpers.pad2(prog.page + 1)}"
                } else {
                    "第 01 卷 · 共 ${ser.chapterCount} 卷"
                }

                val listState = rememberLazyListState()

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(JmColors.BgPure),
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 20.dp,
                            end = 20.dp,
                            top = 10.dp,
                            bottom = listBottomPad,
                        ),
                    ) {
                        item(key = "hero") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 22.dp),
                                verticalArrangement = Arrangement.spacedBy(22.dp),
                            ) {
                                // Hero: 4dp Micro-Rounded Cover + Deduplicated Single-Occurrence Metadata
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(114.dp)
                                            .height(171.dp)
                                            .clip(JmRadii.CoverShape)
                                            .background(JmColors.BgWell),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (cover.isNotEmpty()) {
                                            MangaCoverImage(
                                                uri = cover,
                                                contentDescription = title,
                                                maxWidthPx = 420,
                                                maxHeightPx = 630,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            JmText(text = "无封面", style = JmType.Sub)
                                        }
                                    }

                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(top = 2.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        JmText(
                                            text = title,
                                            style = TextStyle(
                                                fontSize = 21.sp,
                                                lineHeight = 27.5.sp,
                                                fontWeight = FontWeight.Black,
                                                color = JmColors.InkPrimary,
                                                letterSpacing = (-0.3).sp,
                                            ),
                                            maxLines = 3,
                                        )
                                        if (author.isNotEmpty()) {
                                            JmText(
                                                text = author,
                                                style = TextStyle(
                                                    fontSize = 13.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = JmColors.InkSecondary,
                                                ),
                                                maxLines = 1,
                                            )
                                        }
                                        val countLine = if (readCnt > 0) {
                                            "共 ${ser.chapterCount} 卷 · 已读 $readCnt"
                                        } else {
                                            "共 ${ser.chapterCount} 卷"
                                        }
                                        JmText(
                                            text = countLine,
                                            style = TextStyle(
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = JmColors.InkPrimary,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            maxLines = 1,
                                        )
                                        if (genres.isNotEmpty()) {
                                            JmText(
                                                text = genres,
                                                style = TextStyle(
                                                    fontSize = 12.5.sp,
                                                    lineHeight = 18.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = JmColors.InkTertiary,
                                                ),
                                                maxLines = 2,
                                            )
                                        }
                                    }
                                }

                                // Single Outlined Monochrome Primary Action Bar (#0A0A0A + 1.2dp #FFFFFF)
                                val ctaInteraction = remember { MutableInteractionSource() }
                                val ctaPressed = ctaInteraction.collectIsPressedAsState().value
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .clip(JmRadii.CtrlShape)
                                        .background(if (ctaPressed) JmColors.BgActive else JmColors.BgCta)
                                        .border(1.2.dp, JmColors.Accent, JmRadii.CtrlShape)
                                        .clickable(interactionSource = ctaInteraction, indication = null) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onStartOrContinue(ser.id)
                                        }
                                        .padding(horizontal = 18.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    JmText(
                                        text = ctaMain,
                                        style = TextStyle(
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Black,
                                            color = JmColors.InkPrimary,
                                        ),
                                        maxLines = 1,
                                    )
                                    Row(
                                        modifier = Modifier.weight(1f, fill = false).padding(start = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        JmText(
                                            text = ctaSub,
                                            style = TextStyle(
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = JmColors.InkSecondary,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            maxLines = 1,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        IconArrowRight(color = JmColors.InkPrimary, size = 16.dp)
                                    }
                                }

                                // Synopsis: 2dp vertical rule + bold-comfort body copy
                                if (summary.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(IntrinsicSize.Min)
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                            ) {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onToggleSummary()
                                            },
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(2.dp)
                                                .fillMaxHeight()
                                                .clip(RoundedCornerShape(1.dp))
                                                .background(JmColors.LineStrong),
                                        )
                                        JmText(
                                            text = summary,
                                            style = JmType.Body,
                                            maxLines = if (state.summaryExpanded) Int.MAX_VALUE else 4,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }

                            // Frameless Book-Index Section Header
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                JmText(text = "书目目录", style = JmType.Label)
                                JmText(text = "长按标记已读", style = JmType.Micro)
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(JmColors.LineHair),
                            )
                        }

                        itemsIndexed(
                            items = ser.chapters,
                            key = { _, ch -> ch.id },
                        ) { ci, ch ->
                            val isRead = ch.id in state.readChapters
                            val isCurrent = prog != null && prog.chapterIndex == ci
                            val sizeNote = if (ch.sizeMb > 0.0) "${ch.format} · ${ch.sizeMb}M" else ch.format

                            val rowInteraction = remember { MutableInteractionSource() }
                            val rowPressed = rowInteraction.collectIsPressedAsState().value

                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (rowPressed) JmColors.BgWell else JmColors.BgPure)
                                        .combinedClickable(
                                            interactionSource = rowInteraction,
                                            indication = null,
                                            onClick = {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onOpenChapter(ser.id, ci)
                                            },
                                            onLongClick = {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                menuChapter = ci to ch
                                            },
                                        )
                                        .padding(vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    JmText(
                                        text = MangaModelHelpers.pad2(ci + 1),
                                        style = TextStyle(
                                            fontSize = 12.5.sp,
                                            fontWeight = if (isCurrent && !isRead) FontWeight.Black else FontWeight.Bold,
                                            color = when {
                                                isCurrent && !isRead -> JmColors.InkPrimary
                                                isRead -> JmColors.InkMuted
                                                else -> JmColors.InkTertiary
                                            },
                                            fontFeatureSettings = "tnum",
                                        ),
                                        modifier = Modifier.width(24.dp),
                                    )
                                    JmText(
                                        text = ch.title,
                                        style = TextStyle(
                                            fontSize = 14.5.sp,
                                            fontWeight = if (isCurrent && !isRead) FontWeight.Black else FontWeight.Bold,
                                            color = if (isRead) JmColors.InkMuted else JmColors.InkPrimary,
                                        ),
                                        maxLines = 1,
                                        modifier = Modifier.weight(1f),
                                    )
                                    when {
                                        isCurrent && !isRead -> {
                                            Box(
                                                modifier = Modifier
                                                    .clip(JmRadii.InnerShape)
                                                    .background(JmColors.Accent)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            ) {
                                                JmText(
                                                    text = "P.${MangaModelHelpers.pad2(prog!!.page + 1)}",
                                                    style = TextStyle(
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Black,
                                                        color = JmColors.OnAccent,
                                                        fontFeatureSettings = "tnum",
                                                    ),
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                        isRead -> {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                IconCheck(color = JmColors.InkMuted, size = 12.dp)
                                                JmText(
                                                    text = "已读",
                                                    style = TextStyle(
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = JmColors.InkMuted,
                                                    ),
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                        else -> {
                                            JmText(
                                                text = sizeNote,
                                                style = JmType.NumMicro,
                                                maxLines = 1,
                                            )
                                        }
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
                    }

                    LazyListFastScrubber(
                        listState = listState,
                        totalItems = ser.chapters.size + 1,
                        bottomInset = bottomInset,
                        tipLabelForRatio = { r ->
                            val idx = (r.coerceIn(0f, 1f) * ser.chapters.size).roundToInt()
                                .coerceIn(1, ser.chapters.size.coerceAtLeast(1))
                            "第 ${MangaModelHelpers.pad2(idx)} 卷"
                        },
                    )
                }
            }
        }

        // Pure Monochrome Chapter Read-Status Modal Overlay (Zero Material3)
        val activeMenu = menuChapter
        if (activeMenu != null && ser != null) {
            val (ci, ch) = activeMenu
            val alreadyRead = ch.id in state.readChapters
            ChapterActionModal(
                chapterTitle = ch.title,
                alreadyRead = alreadyRead,
                onDismiss = { menuChapter = null },
                onToggleRead = { markRead ->
                    menuChapter = null
                    onMarkChapterRead(ch.id, markRead)
                },
                onMarkUpTo = {
                    menuChapter = null
                    onMarkChaptersUpTo(ser.id, ci)
                },
            )
        }
    }
}

@Composable
private fun ChapterActionModal(
    chapterTitle: String,
    alreadyRead: Boolean,
    onDismiss: () -> Unit,
    onToggleRead: (Boolean) -> Unit,
    onMarkUpTo: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.84f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(316.dp)
                .clip(JmRadii.CtrlShape)
                .background(JmColors.BgWell)
                .border(1.dp, JmColors.LineStrong, JmRadii.CtrlShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                JmText(
                    text = if (alreadyRead) "当前章节已读" else "章节阅读状态",
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = JmColors.InkTertiary,
                    ),
                )
                JmText(
                    text = chapterTitle,
                    style = JmType.H2,
                    maxLines = 2,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (alreadyRead) {
                    SolidPrimaryButton(
                        text = "设为未读",
                        onClick = { onToggleRead(false) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    SolidPrimaryButton(
                        text = "设为已读",
                        onClick = { onToggleRead(true) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SolidConcreteButton(
                        text = "本卷及之前已读",
                        onClick = onMarkUpTo,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                PlainTextButton(
                    text = "取消",
                    textColor = JmColors.InkTertiary,
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
