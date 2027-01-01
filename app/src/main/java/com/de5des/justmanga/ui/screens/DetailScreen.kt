package com.de5des.justmanga.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.de5des.justmanga.data.ChapterItem
import com.de5des.justmanga.data.MangaModelHelpers
import com.de5des.justmanga.ui.components.BookSpineOverlay
import com.de5des.justmanga.ui.components.EditorialSectionHeader
import com.de5des.justmanga.ui.components.HairlineDivider
import com.de5des.justmanga.ui.components.IconArrowRight
import com.de5des.justmanga.ui.components.IconBack
import com.de5des.justmanga.ui.components.IconCheck
import com.de5des.justmanga.ui.components.IconSyncMeta
import com.de5des.justmanga.ui.components.MangaCoverImage
import com.de5des.justmanga.ui.components.pressScaleClickable
import com.de5des.justmanga.ui.state.AppUiState
import com.de5des.justmanga.ui.theme.JustMangaTokens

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
    val ser = state.selectedSeries()
    val haptics = LocalHapticFeedback.current
    var menuChapter by remember { mutableStateOf<Pair<Int, ChapterItem>?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JustMangaTokens.InkBg)
            .statusBarsPadding(),
    ) {
        // Clean editorial top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .semantics { contentDescription = "返回书架" }
                    .pressScaleClickable(pressedScale = 0.88f) { onBack() },
                contentAlignment = Alignment.Center,
            ) {
                IconBack(color = JustMangaTokens.PaperWhite)
            }

            if (ser != null) {
                val isScraping = state.scrapeBusy && state.scrapeSeriesId == ser.id
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(JustMangaTokens.RadiusControl))
                        .clickable(enabled = !isScraping) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onManualScrape(ser.id)
                        }
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isScraping) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            color = JustMangaTokens.Crimson,
                            strokeWidth = 1.8.dp,
                        )
                    } else {
                        IconSyncMeta(color = JustMangaTokens.InkSub)
                    }
                    Text(
                        text = if (isScraping) "同步中" else "更新资料",
                        color = if (isScraping) JustMangaTokens.Crimson else JustMangaTokens.InkSub,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        if (ser == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(text = "未找到该漫画", color = JustMangaTokens.InkMuted, fontSize = 14.sp)
            }
        } else {
            val prog = state.progressFor(ser.id)
            val readCnt = MangaModelHelpers.countReadInSeries(ser, state.readChapters)
            val title = MangaModelHelpers.effectiveTitle(ser, state.scrapedById)
            val cover = MangaModelHelpers.effectiveCover(ser, state.scrapedById)
            val author = MangaModelHelpers.effectiveAuthor(ser, state.scrapedById)
            val genres = MangaModelHelpers.formatGenresEditorial(MangaModelHelpers.effectiveGenres(ser, state.scrapedById))
            val summary = MangaModelHelpers.effectiveSummary(ser, state.scrapedById)

            val ctaMain = if (prog != null) "继续阅读" else "开始阅读"
            val ctaSub = if (prog != null) {
                "${prog.chapterTitle} · P.${MangaModelHelpers.pad2(prog.page + 1)}"
            } else {
                "VOL.01 / 共 ${ser.chapterCount} 卷"
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding(),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                item(key = "hero") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(JustMangaTokens.HeroBandTop, JustMangaTokens.InkBg),
                                )
                            )
                            .padding(horizontal = JustMangaTokens.PagePaddingH)
                            .padding(top = 8.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            val coverShape = RoundedCornerShape(JustMangaTokens.RadiusSharp)
                            Box(
                                modifier = Modifier
                                    .width(120.dp)
                                    .aspectRatio(0.69f)
                                    .clip(coverShape)
                                    .background(JustMangaTokens.InkSurface)
                                    .border(1.dp, JustMangaTokens.HairlineStrong, coverShape),
                            ) {
                                if (cover.isNotEmpty()) {
                                    MangaCoverImage(
                                        uri = cover,
                                        contentDescription = title,
                                        maxWidthPx = 420,
                                        maxHeightPx = 610,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                BookSpineOverlay(modifier = Modifier.align(Alignment.CenterStart))
                            }

                            Column(
                                modifier = Modifier.weight(1f).padding(top = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Text(
                                    text = title,
                                    color = JustMangaTokens.PaperWhite,
                                    fontSize = 20.sp,
                                    lineHeight = 26.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.3).sp,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (author.isNotEmpty()) {
                                    Text(
                                        text = "/ $author",
                                        color = JustMangaTokens.InkSub,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (genres.isNotEmpty()) {
                                    Text(
                                        text = genres,
                                        color = JustMangaTokens.InkMuted,
                                        fontSize = 11.5.sp,
                                        lineHeight = 17.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Row(
                                    modifier = Modifier.padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${MangaModelHelpers.pad2(ser.chapterCount)} VOLS",
                                        style = JustMangaTokens.MonoTabular,
                                        color = JustMangaTokens.Crimson,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    if (readCnt > 0) {
                                        Text(
                                            text = "·  已读 $readCnt",
                                            style = JustMangaTokens.MonoTabular,
                                            color = JustMangaTokens.InkMuted,
                                            fontSize = 11.5.sp,
                                        )
                                    }
                                }
                            }
                        }

                        if (summary.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onToggleSummary()
                                    },
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .fillMaxHeight()
                                        .background(JustMangaTokens.HairlineStrong),
                                )
                                Text(
                                    text = summary,
                                    color = JustMangaTokens.InkSub,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (state.summaryExpanded) Int.MAX_VALUE else 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        // Primary sharp crimson CTA
                        val ctaShape = RoundedCornerShape(JustMangaTokens.RadiusControl)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .clip(ctaShape)
                                .background(JustMangaTokens.Crimson)
                                .pressScaleClickable(pressedScale = 0.985f, haptic = HapticFeedbackType.TextHandleMove) {
                                    onStartOrContinue(ser.id)
                                }
                                .padding(horizontal = 18.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = ctaMain,
                                    color = JustMangaTokens.PaperWhite,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = ctaSub,
                                    style = JustMangaTokens.MonoTabular,
                                    color = JustMangaTokens.PaperWhite.copy(alpha = 0.82f),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            IconArrowRight(color = JustMangaTokens.PaperWhite)
                        }
                    }

                    EditorialSectionHeader(
                        indexLabel = "INDEX",
                        title = "书目目录",
                        rightHint = "长按标记已读",
                        modifier = Modifier.padding(horizontal = JustMangaTokens.PagePaddingH, vertical = 4.dp),
                    )
                }

                itemsIndexed(
                    items = ser.chapters,
                    key = { _, ch -> ch.id },
                ) { ci, ch ->
                    val isRead = ch.id in state.readChapters
                    val isCurrent = prog != null && prog.chapterIndex == ci
                    val rightNote = when {
                        isRead -> "已读"
                        isCurrent -> "P.${MangaModelHelpers.pad2(prog!!.page + 1)}"
                        ch.sizeMb > 0.0 -> "${ch.format} · ${ch.sizeMb}M"
                        else -> ch.format
                    }
                    val rowBg = if (isCurrent && !isRead) {
                        JustMangaTokens.CrimsonTint.copy(alpha = 0.65f)
                    } else {
                        Color.Transparent
                    }
                    val titleColor = if (isRead) JustMangaTokens.InkMuted else JustMangaTokens.PaperWhite
                    val metaColor = when {
                        isRead -> JustMangaTokens.InkMuted.copy(alpha = 0.8f)
                        isCurrent -> JustMangaTokens.Crimson
                        else -> JustMangaTokens.InkMuted
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = JustMangaTokens.PagePaddingH),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(rowBg)
                                .combinedClickable(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenChapter(ser.id, ci)
                                    },
                                    onLongClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        menuChapter = ci to ch
                                    },
                                )
                                .padding(vertical = 14.dp)
                                .padding(end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(20.dp)
                                    .clip(RoundedCornerShape(1.dp))
                                    .background(if (isCurrent && !isRead) JustMangaTokens.Crimson else Color.Transparent),
                            )
                            Text(
                                text = MangaModelHelpers.pad2(ci + 1),
                                style = JustMangaTokens.MonoTabular,
                                color = if (isCurrent && !isRead) JustMangaTokens.Crimson else JustMangaTokens.InkMuted,
                                fontSize = 12.sp,
                                fontWeight = if (isCurrent && !isRead) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.width(26.dp),
                            )
                            Text(
                                text = ch.title,
                                color = titleColor,
                                fontSize = 14.sp,
                                fontWeight = if (isCurrent && !isRead) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (isRead) {
                                    IconCheck(color = JustMangaTokens.InkMuted)
                                }
                                Text(
                                    text = rightNote,
                                    style = JustMangaTokens.MonoTabular,
                                    color = metaColor,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (isCurrent && !isRead) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                        HairlineDivider()
                    }
                }
            }
        }
    }

    // Minimalist Ink & Paper chapter read-status dialog
    val activeMenu = menuChapter
    if (activeMenu != null && ser != null) {
        val (ci, ch) = activeMenu
        val alreadyRead = ch.id in state.readChapters
        ChapterActionDialog(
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

@Composable
private fun ChapterActionDialog(
    chapterTitle: String,
    alreadyRead: Boolean,
    onDismiss: () -> Unit,
    onToggleRead: (Boolean) -> Unit,
    onMarkUpTo: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(JustMangaTokens.RadiusControl)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(JustMangaTokens.InkElevated)
                .border(1.dp, JustMangaTokens.HairlineStrong, shape)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (alreadyRead) "当前章节已读" else "章节阅读状态",
                style = JustMangaTokens.MonoTabular,
                color = JustMangaTokens.Crimson,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
            )
            Text(
                text = chapterTitle,
                color = JustMangaTokens.PaperWhite,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            HairlineDivider()

            if (alreadyRead) {
                DialogActionRow(label = "设为未读", highlight = true) { onToggleRead(false) }
            } else {
                DialogActionRow(label = "设为已读", highlight = true) { onToggleRead(true) }
                DialogActionRow(label = "本卷及之前已读", highlight = false) { onMarkUpTo() }
            }
            DialogActionRow(label = "取消", muted = true) { onDismiss() }
        }
    }
}

@Composable
private fun DialogActionRow(
    label: String,
    highlight: Boolean = false,
    muted: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(JustMangaTokens.RadiusControl)
    val bg = when {
        highlight -> JustMangaTokens.Crimson
        muted -> Color.Transparent
        else -> JustMangaTokens.InkSurface
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(shape)
            .background(bg)
            .then(
                if (!highlight && !muted) Modifier.border(1.dp, JustMangaTokens.Hairline, shape) else Modifier
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (muted) JustMangaTokens.InkMuted else JustMangaTokens.PaperWhite,
            fontSize = 14.sp,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Medium,
        )
    }
}
