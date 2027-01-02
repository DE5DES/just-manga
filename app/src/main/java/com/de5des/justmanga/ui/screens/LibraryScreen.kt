package com.de5des.justmanga.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.de5des.justmanga.R
import com.de5des.justmanga.data.MangaModelHelpers
import com.de5des.justmanga.data.ProgressEntry
import com.de5des.justmanga.data.SeriesItem
import com.de5des.justmanga.ui.components.HeaderIconButton
import com.de5des.justmanga.ui.components.IconArrowRight
import com.de5des.justmanga.ui.components.IconClose
import com.de5des.justmanga.ui.components.IconSearch
import com.de5des.justmanga.ui.components.IconSettings
import com.de5des.justmanga.ui.components.JmText
import com.de5des.justmanga.ui.components.LazyGridFastScrubber
import com.de5des.justmanga.ui.components.MangaCoverImage
import com.de5des.justmanga.ui.components.PullToRefreshContainer
import com.de5des.justmanga.ui.components.SolidConcreteButton
import com.de5des.justmanga.ui.components.SolidPrimaryButton
import com.de5des.justmanga.ui.state.AppUiState
import com.de5des.justmanga.ui.theme.JmColors
import com.de5des.justmanga.ui.theme.JmRadii
import com.de5des.justmanga.ui.theme.JmType
import kotlin.math.roundToInt

@Composable
fun LibraryScreen(
    state: AppUiState,
    gridState: LazyGridState,
    onToggleSearch: () -> Unit,
    onScrollTop: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestAllFiles: () -> Unit,
    onScanNow: () -> Unit,
    onResumeLatest: () -> Unit,
    onOpenSeries: (String) -> Unit,
) {
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listBottomPad = bottomInset + 18.dp

    val filteredSeries = remember(state.series, state.scrapedById, state.searchQuery) {
        if (state.searchQuery.isBlank()) {
            state.series
        } else {
            state.series.filter { MangaModelHelpers.matchesQuery(it, state.scrapedById, state.searchQuery) }
        }
    }

    val hasUpdateDot = state.hasPendingUpdate()
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(state.searchOpen) {
        if (state.searchOpen) {
            runCatching { focusRequester.requestFocus() }
        } else {
            keyboard?.hide()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JmColors.BgPure),
    ) {
        // Minimalist Masthead: Original pure-white brush wordmark on left + Search & Settings on right
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(JmColors.BgPure)
                .padding(top = topInset, bottom = 4.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val brandInteraction = remember { MutableInteractionSource() }
                val brandPressed = brandInteraction.collectIsPressedAsState().value
                Row(
                    modifier = Modifier
                        .graphicsLayer { alpha = if (brandPressed) 0.65f else 1f }
                        .clickable(
                            interactionSource = brandInteraction,
                            indication = null,
                            onClick = onScrollTop,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.wordmark_vagabond),
                        contentDescription = "Just Manga",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .width(126.dp)
                            .height(30.dp),
                    )
                    if (state.hasAllFiles && state.series.isNotEmpty()) {
                        JmText(
                            text = MangaModelHelpers.pad2(state.series.size),
                            style = TextStyle(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = JmColors.InkMuted,
                                fontFeatureSettings = "tnum",
                            ),
                            maxLines = 1,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    HeaderIconButton(
                        size = 38.dp,
                        description = if (state.searchOpen) "收起搜索" else "搜索漫画",
                        onClick = onToggleSearch,
                    ) {
                        if (state.searchOpen) {
                            IconClose(JmColors.InkPrimary, size = 14.dp)
                        } else {
                            IconSearch(JmColors.InkPrimary)
                        }
                    }

                    Box {
                        HeaderIconButton(
                            size = 38.dp,
                            description = "设置",
                            onClick = onOpenSettings,
                        ) {
                            IconSettings(JmColors.InkPrimary)
                        }
                        if (hasUpdateDot) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 6.dp, end = 5.dp)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(JmColors.Accent),
                            )
                        }
                    }
                }
            }

            // Inline Search Bar (5dp monochrome concrete field, hidden until opened)
            if (state.searchOpen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .clip(JmRadii.CtrlShape)
                        .background(JmColors.BgWell)
                        .border(1.dp, JmColors.LineStrong, JmRadii.CtrlShape)
                        .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconSearch(color = JmColors.InkTertiary, size = 16.dp)
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (state.searchQuery.isEmpty()) {
                            JmText(
                                text = "搜索书名、作者或标签",
                                style = TextStyle(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = JmColors.InkMuted,
                                ),
                                maxLines = 1,
                            )
                        }
                        BasicTextField(
                            value = state.searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            cursorBrush = SolidColor(JmColors.Accent),
                            textStyle = TextStyle(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = JmColors.InkPrimary,
                            ),
                            keyboardOptions = KeyboardOptions(
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Search,
                            ),
                            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester),
                        )
                    }
                    if (state.searchQuery.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(JmRadii.InnerShape)
                                .semantics { contentDescription = "清空搜索" }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onClearSearch,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            IconClose(color = JmColors.InkSecondary, size = 11.dp)
                        }
                    }
                }
            }
        }

        // Main Content Area: Straight into one single whole 3-column bookshelf
        when {
            !state.bootstrapped -> {
                Box(modifier = Modifier.fillMaxSize().background(JmColors.BgPure))
            }
            !state.hasAllFiles -> {
                PermissionEmptyState(
                    bottomPad = listBottomPad,
                    onRequestAllFiles = onRequestAllFiles,
                )
            }
            state.series.isEmpty() -> {
                EmptyShelfState(
                    libraryDir = state.libraryDir,
                    scanning = state.scanning,
                    bottomPad = listBottomPad,
                    onScanNow = onScanNow,
                    onOpenSettings = onOpenSettings,
                )
            }
            filteredSeries.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 36.dp)
                        .padding(bottom = listBottomPad + 36.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    JmText(text = "没有匹配的漫画", style = JmType.H2)
                    JmText(
                        text = "未找到与「${state.searchQuery}」匹配的作品。",
                        style = JmType.Sub.copy(textAlign = TextAlign.Center),
                    )
                    SolidConcreteButton(text = "清空搜索", onClick = onClearSearch)
                }
            }
            else -> {
                val latestProgress = if (!state.searchOpen && state.searchQuery.isEmpty()) {
                    state.progress.firstOrNull()
                } else null
                val latestSeries = latestProgress?.let { p ->
                    state.series.firstOrNull { it.id == p.seriesId }
                }

                PullToRefreshContainer(
                    refreshing = state.scanning,
                    onRefresh = onScanNow,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(JmColors.BgPure),
                ) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        state = gridState,
                        contentPadding = PaddingValues(
                            start = 14.dp,
                            end = 14.dp,
                            top = 6.dp,
                            bottom = listBottomPad,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (latestProgress != null && latestSeries != null) {
                            item(key = "resume_strip", span = { GridItemSpan(3) }) {
                                ResumeMonochromeStrip(
                                    series = latestSeries,
                                    progress = latestProgress,
                                    state = state,
                                    onClick = onResumeLatest,
                                )
                            }
                        }
                        items(
                            items = filteredSeries,
                            key = { it.id },
                        ) { ser ->
                            MangaCoverTile(
                                series = ser,
                                state = state,
                                onClick = { onOpenSeries(ser.id) },
                            )
                        }
                    }

                    LazyGridFastScrubber(
                        gridState = gridState,
                        totalItems = filteredSeries.size,
                        columns = 3,
                        bottomInset = bottomInset,
                        tipLabelForRatio = { r ->
                            val idx = (r.coerceIn(0f, 1f) * (filteredSeries.size - 1))
                                .roundToInt()
                                .coerceIn(0, filteredSeries.lastIndex)
                            "${MangaModelHelpers.pad2(idx + 1)} / ${MangaModelHelpers.pad2(filteredSeries.size)}"
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ResumeMonochromeStrip(
    series: SeriesItem,
    progress: ProgressEntry,
    state: AppUiState,
    onClick: () -> Unit,
) {
    val title = MangaModelHelpers.effectiveTitle(series, state.scrapedById)
    val interaction = remember { MutableInteractionSource() }
    val pressed = interaction.collectIsPressedAsState().value

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(JmRadii.CtrlShape)
            .background(if (pressed) JmColors.BgActive else JmColors.BgWell)
            .border(1.dp, JmColors.LineHair, JmRadii.CtrlShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .clip(JmRadii.InnerShape)
                .background(JmColors.Accent)
                .padding(horizontal = 6.dp, vertical = 1.5.dp),
        ) {
            JmText(
                text = "续读",
                style = TextStyle(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Black,
                    color = JmColors.OnAccent,
                ),
                maxLines = 1,
            )
        }
        JmText(
            text = title,
            style = TextStyle(
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = JmColors.InkPrimary,
            ),
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        JmText(
            text = "P.${MangaModelHelpers.pad2(progress.page + 1)}",
            style = TextStyle(
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = JmColors.InkSecondary,
                fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
        )
        IconArrowRight(color = JmColors.InkPrimary, size = 14.dp)
    }
}

@Composable
private fun MangaCoverTile(
    series: SeriesItem,
    state: AppUiState,
    onClick: () -> Unit,
) {
    val prog = state.progressFor(series.id)
    val readCnt = MangaModelHelpers.countReadInSeries(series, state.readChapters)
    val finished = MangaModelHelpers.isSeriesFinished(series, state.readChapters)
    val title = MangaModelHelpers.effectiveTitle(series, state.scrapedById)
    val cover = MangaModelHelpers.effectiveCover(series, state.scrapedById)

    val badgeText = when {
        finished -> "已读"
        prog != null -> "P.${MangaModelHelpers.pad2(prog.page + 1)}"
        readCnt > 0 -> "$readCnt/${series.chapterCount}"
        else -> ""
    }

    val interaction = remember { MutableInteractionSource() }
    val pressed = interaction.collectIsPressedAsState().value

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (pressed) 0.78f else 1f }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(JmRadii.CoverShape)
                .background(JmColors.BgWell),
            contentAlignment = Alignment.Center,
        ) {
            if (cover.isNotEmpty()) {
                MangaCoverImage(
                    uri = cover,
                    contentDescription = title,
                    maxWidthPx = 360,
                    maxHeightPx = 540,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                JmText(
                    text = title,
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = JmColors.InkSecondary,
                        textAlign = TextAlign.Center,
                    ),
                    maxLines = 3,
                    modifier = Modifier.padding(8.dp),
                )
            }

            if (badgeText.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .clip(JmRadii.InnerShape)
                        .background(JmColors.Accent)
                        .padding(horizontal = 5.dp, vertical = 1.5.dp),
                ) {
                    JmText(
                        text = badgeText,
                        style = TextStyle(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            color = JmColors.OnAccent,
                            fontFeatureSettings = "tnum",
                        ),
                        maxLines = 1,
                    )
                }
            }
        }

        JmText(
            text = title,
            style = TextStyle(
                fontSize = 12.5.sp,
                lineHeight = 16.5.sp,
                fontWeight = FontWeight.Bold,
                color = JmColors.InkPrimary,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun PermissionEmptyState(
    bottomPad: Dp,
    onRequestAllFiles: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp)
            .padding(bottom = bottomPad + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.Start,
    ) {
        JmText(text = "授权读取本地漫画目录", style = JmType.H1)
        JmText(
            text = "Just Manga 仅读取你指定的专属目录，不扫描相册或其他隐私文件。",
            style = JmType.Body,
        )
        Spacer(modifier = Modifier.height(6.dp))
        SolidPrimaryButton(
            text = "开启所有文件访问权限",
            onClick = onRequestAllFiles,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun EmptyShelfState(
    libraryDir: String,
    scanning: Boolean,
    bottomPad: Dp,
    onScanNow: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp)
            .padding(bottom = bottomPad + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.Start,
    ) {
        JmText(text = "书架还是空的", style = JmType.H1)
        JmText(
            text = libraryDir,
            style = JmType.NumSub,
        )
        JmText(
            text = "将漫画文件夹或 CBZ / CBR / CB7 / EPUB / PDF 放入该目录，点下方即可扫描阅读。",
            style = JmType.Body,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SolidPrimaryButton(
                text = if (scanning) "扫描中..." else "立即扫描",
                onClick = { if (!scanning) onScanNow() },
                modifier = Modifier.weight(1f),
            )
            SolidConcreteButton(
                text = "更改目录",
                onClick = onOpenSettings,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
