package com.de5des.justmanga.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.de5des.justmanga.data.LibraryFilter
import com.de5des.justmanga.data.LibraryViewMode
import com.de5des.justmanga.data.MangaModelHelpers
import com.de5des.justmanga.data.ProgressEntry
import com.de5des.justmanga.data.SeriesItem
import com.de5des.justmanga.ui.components.FilterChip
import com.de5des.justmanga.ui.components.HeaderIconButton
import com.de5des.justmanga.ui.components.IconArrowRight
import com.de5des.justmanga.ui.components.IconClose
import com.de5des.justmanga.ui.components.IconGrid
import com.de5des.justmanga.ui.components.IconList
import com.de5des.justmanga.ui.components.IconRefresh
import com.de5des.justmanga.ui.components.IconSearch
import com.de5des.justmanga.ui.components.IconSettings
import com.de5des.justmanga.ui.components.JmText
import com.de5des.justmanga.ui.components.LazyGridFastScrubber
import com.de5des.justmanga.ui.components.LazyListFastScrubber
import com.de5des.justmanga.ui.components.MangaCoverImage
import com.de5des.justmanga.ui.components.MinimalSpinner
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
    listState: LazyListState,
    onToggleSearch: () -> Unit,
    onToggleViewMode: () -> Unit,
    onScrollTop: () -> Unit,
    onSetFilterStatus: (LibraryFilter) -> Unit,
    onSetFilterGenre: (String) -> Unit,
    onResetFilters: () -> Unit,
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
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 1.6f)

    val filteredSeries = remember(
        state.series,
        state.scrapedById,
        state.progress,
        state.readChapters,
        state.filterStatus,
        state.filterGenre,
        state.searchQuery,
    ) {
        MangaModelHelpers.visibleSeries(
            series = state.series,
            scraped = state.scrapedById,
            progress = state.progress,
            readSet = state.readChapters,
            filter = state.filterStatus,
            genre = state.filterGenre,
            query = state.searchQuery,
        )
    }

    val counts = remember(state.series, state.progress, state.readChapters) {
        var readingCnt = 0
        var finishedCnt = 0
        for (ser in state.series) {
            if (MangaModelHelpers.isSeriesFinished(ser, state.readChapters)) {
                finishedCnt++
            } else if (MangaModelHelpers.isSeriesReading(ser, state.progress, state.readChapters)) {
                readingCnt++
            }
        }
        readingCnt to finishedCnt
    }

    val genres = remember(state.series, state.scrapedById) {
        MangaModelHelpers.collectAllGenres(state.series, state.scrapedById)
    }

    val isFiltering = state.filterStatus != LibraryFilter.All ||
        state.filterGenre.isNotEmpty() ||
        state.searchQuery.isNotBlank()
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

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(JmColors.BgPure),
    ) {
        val narrow = maxWidth < 365.dp
        val sideW = if (narrow) 72.dp else 80.dp
        val icoSz = if (narrow) 35.dp else 38.dp
        val compactSeg = narrow || fontScale > 1.15f

        Column(modifier = Modifier.fillMaxSize()) {
            // Top Header (Just Seen Scheme A: Strict Symmetric Centered Masthead + Frameless Tabs)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(JmColors.BgPure)
                    .padding(top = topInset, bottom = 4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.width(sideW),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        HeaderIconButton(
                            size = icoSz,
                            description = if (state.searchOpen) "收起搜索" else "搜索漫画",
                            onClick = onToggleSearch,
                        ) {
                            if (state.searchOpen) {
                                IconClose(JmColors.InkPrimary, size = 14.dp)
                            } else {
                                IconSearch(JmColors.InkPrimary)
                            }
                        }
                        HeaderIconButton(
                            size = icoSz,
                            description = if (state.viewMode == LibraryViewMode.Grid) "切换列表视图" else "切换封面墙",
                            onClick = onToggleViewMode,
                        ) {
                            if (state.viewMode == LibraryViewMode.Grid) {
                                IconList(JmColors.InkSecondary)
                            } else {
                                IconGrid(JmColors.InkPrimary)
                            }
                        }
                    }

                    val brandInteraction = remember { MutableInteractionSource() }
                    val brandPressed = brandInteraction.collectIsPressedAsState().value
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .graphicsLayer { alpha = if (brandPressed) 0.65f else 1f }
                            .semantics { contentDescription = "Just Manga" }
                            .clickable(
                                interactionSource = brandInteraction,
                                indication = null,
                                onClick = onScrollTop,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        JmText(
                            text = "JUST MANGA",
                            style = TextStyle(
                                fontSize = if (narrow) 17.5.sp else 19.5.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = if (narrow) 1.6.sp else 2.2.sp,
                                color = JmColors.InkPrimary,
                            ),
                            maxLines = 1,
                        )
                    }

                    Row(
                        modifier = Modifier.width(sideW),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End),
                    ) {
                        HeaderIconButton(
                            size = icoSz,
                            description = "扫描书库",
                            onClick = { if (!state.scanning) onScanNow() },
                        ) {
                            if (state.scanning) {
                                MinimalSpinner(color = JmColors.InkPrimary, size = 16.dp, strokeWidth = 1.9.dp)
                            } else {
                                IconRefresh(JmColors.InkSecondary)
                            }
                        }
                        Box {
                            HeaderIconButton(
                                size = icoSz,
                                description = "设置",
                                onClick = onOpenSettings,
                            ) {
                                IconSettings(JmColors.InkSecondary)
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

                // Inline Search Bar (5dp monochrome concrete field)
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

                // Centered Frameless Pure-Text Status Tabs
                if (state.hasAllFiles && state.series.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(
                            if (compactSeg) 20.dp else 32.dp,
                            Alignment.CenterHorizontally,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CenterTab(
                            label = LibraryFilter.All.label,
                            count = "${state.series.size}",
                            active = state.filterStatus == LibraryFilter.All,
                            compact = compactSeg,
                            onClick = { onSetFilterStatus(LibraryFilter.All) },
                        )
                        CenterTab(
                            label = LibraryFilter.Reading.label,
                            count = "${counts.first}",
                            active = state.filterStatus == LibraryFilter.Reading,
                            compact = compactSeg,
                            onClick = { onSetFilterStatus(LibraryFilter.Reading) },
                        )
                        CenterTab(
                            label = LibraryFilter.Finished.label,
                            count = "${counts.second}",
                            active = state.filterStatus == LibraryFilter.Finished,
                            compact = compactSeg,
                            onClick = { onSetFilterStatus(LibraryFilter.Finished) },
                        )
                    }

                    // Secondary Micro-Rounded Genre Chips (visible while filtering or searching)
                    val showGenreStrip = genres.isNotEmpty() &&
                        (state.filterStatus != LibraryFilter.All || state.filterGenre.isNotEmpty() || state.searchOpen)
                    if (showGenreStrip) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                text = "全部类型",
                                active = state.filterGenre.isEmpty(),
                                onClick = { if (state.filterGenre.isNotEmpty()) onSetFilterGenre(state.filterGenre) },
                                compact = true,
                            )
                            genres.forEach { g ->
                                FilterChip(
                                    text = g,
                                    active = state.filterGenre == g,
                                    onClick = { onSetFilterGenre(g) },
                                    compact = true,
                                )
                            }
                        }
                    }
                }
            }

            // Main Content Area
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
                            text = if (state.searchQuery.isNotBlank()) {
                                "未找到与「${state.searchQuery}」匹配的作品。"
                            } else {
                                "换个筛选条件，或返回查看全部书库。"
                            },
                            style = JmType.Sub.copy(textAlign = TextAlign.Center),
                        )
                        if (isFiltering) {
                            SolidConcreteButton(text = "显示全部", onClick = onResetFilters)
                        }
                    }
                }
                else -> {
                    val latestProgress = if (!state.searchOpen && state.searchQuery.isEmpty() && state.filterStatus == LibraryFilter.All && state.filterGenre.isEmpty()) {
                        state.progress.firstOrNull()
                    } else null
                    val latestSeries = latestProgress?.let { p ->
                        state.series.firstOrNull { it.id == p.seriesId }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(JmColors.BgPure),
                    ) {
                        val scrubTipForRatio: (Float) -> String = { r ->
                            val idx = (r.coerceIn(0f, 1f) * (filteredSeries.size - 1))
                                .roundToInt()
                                .coerceIn(0, filteredSeries.lastIndex)
                            "${MangaModelHelpers.pad2(idx + 1)} / ${MangaModelHelpers.pad2(filteredSeries.size)}"
                        }

                        if (state.viewMode == LibraryViewMode.Grid) {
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
                                tipLabelForRatio = scrubTipForRatio,
                            )
                        } else {
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(bottom = listBottomPad),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                if (latestProgress != null && latestSeries != null) {
                                    item(key = "resume_strip_list") {
                                        Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                                            ResumeMonochromeStrip(
                                                series = latestSeries,
                                                progress = latestProgress,
                                                state = state,
                                                onClick = onResumeLatest,
                                            )
                                        }
                                    }
                                }
                                items(
                                    items = filteredSeries,
                                    key = { it.id },
                                ) { ser ->
                                    MangaListRow(
                                        series = ser,
                                        state = state,
                                        onClick = { onOpenSeries(ser.id) },
                                    )
                                }
                            }

                            LazyListFastScrubber(
                                listState = listState,
                                totalItems = filteredSeries.size,
                                bottomInset = bottomInset,
                                tipLabelForRatio = scrubTipForRatio,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CenterTab(
    label: String,
    count: String,
    active: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed = interaction.collectIsPressedAsState().value
    Column(
        modifier = Modifier
            .height(38.dp)
            .graphicsLayer { alpha = if (pressed) 0.65f else 1f }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = if (compact) 4.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            JmText(
                text = label,
                style = TextStyle(
                    fontSize = if (compact) 13.5.sp else 14.5.sp,
                    fontWeight = if (active) FontWeight.Black else FontWeight.SemiBold,
                    color = if (active) JmColors.InkPrimary else JmColors.InkTertiary,
                ),
                maxLines = 1,
            )
            if (count.isNotEmpty()) {
                JmText(
                    text = count,
                    style = TextStyle(
                        fontSize = if (compact) 11.5.sp else 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (active) JmColors.InkSecondary else JmColors.InkMuted,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .width(16.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(if (active) JmColors.Accent else Color.Transparent),
        )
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
private fun MangaListRow(
    series: SeriesItem,
    state: AppUiState,
    onClick: () -> Unit,
) {
    val prog = state.progressFor(series.id)
    val readCnt = MangaModelHelpers.countReadInSeries(series, state.readChapters)
    val finished = MangaModelHelpers.isSeriesFinished(series, state.readChapters)
    val title = MangaModelHelpers.effectiveTitle(series, state.scrapedById)
    val cover = MangaModelHelpers.effectiveCover(series, state.scrapedById)
    val author = MangaModelHelpers.effectiveAuthor(series, state.scrapedById)
    val genres = MangaModelHelpers.formatGenresEditorial(MangaModelHelpers.effectiveGenres(series, state.scrapedById))

    val interaction = remember { MutableInteractionSource() }
    val pressed = interaction.collectIsPressedAsState().value

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (pressed) JmColors.BgWell else JmColors.BgPure)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(54.dp)
                    .height(81.dp)
                    .clip(JmRadii.CoverShape)
                    .background(JmColors.BgWell),
                contentAlignment = Alignment.Center,
            ) {
                if (cover.isNotEmpty()) {
                    MangaCoverImage(
                        uri = cover,
                        contentDescription = title,
                        maxWidthPx = 180,
                        maxHeightPx = 270,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    JmText(text = "无图", style = JmType.Micro)
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    JmText(
                        text = title,
                        style = JmType.Title,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    if (finished) {
                        Box(
                            modifier = Modifier
                                .clip(JmRadii.InnerShape)
                                .background(JmColors.Accent)
                                .padding(horizontal = 6.dp, vertical = 1.5.dp),
                        ) {
                            JmText(
                                text = "已读",
                                style = TextStyle(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Black,
                                    color = JmColors.OnAccent,
                                ),
                                maxLines = 1,
                            )
                        }
                    } else if (prog != null) {
                        Box(
                            modifier = Modifier
                                .clip(JmRadii.InnerShape)
                                .background(JmColors.Accent)
                                .padding(horizontal = 6.dp, vertical = 1.5.dp),
                        ) {
                            JmText(
                                text = "P.${MangaModelHelpers.pad2(prog.page + 1)}",
                                style = TextStyle(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Black,
                                    color = JmColors.OnAccent,
                                    fontFeatureSettings = "tnum",
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                }

                val volInfo = if (readCnt > 0) "已读 $readCnt / ${series.chapterCount} 卷" else "共 ${series.chapterCount} 卷"
                val subLine = listOf(author, volInfo).filter { it.isNotEmpty() }.joinToString(" · ")
                JmText(
                    text = subLine,
                    style = JmType.Sub.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
                if (genres.isNotEmpty()) {
                    JmText(text = genres, style = JmType.Micro, maxLines = 1)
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

@Composable
private fun PermissionEmptyState(
    bottomPad: androidx.compose.ui.unit.Dp,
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
    bottomPad: androidx.compose.ui.unit.Dp,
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
