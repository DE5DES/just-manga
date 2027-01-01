package com.de5des.justmanga.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.de5des.justmanga.R
import com.de5des.justmanga.data.MangaModelHelpers
import com.de5des.justmanga.data.ProgressEntry
import com.de5des.justmanga.data.SeriesItem
import com.de5des.justmanga.ui.components.BookSpineOverlay
import com.de5des.justmanga.ui.components.HairlineDivider
import com.de5des.justmanga.ui.components.IconArrowRight
import com.de5des.justmanga.ui.components.IconClose
import com.de5des.justmanga.ui.components.IconSearch
import com.de5des.justmanga.ui.components.IconSettings
import com.de5des.justmanga.ui.components.IconSlashMark
import com.de5des.justmanga.ui.components.IconTankobonEmpty
import com.de5des.justmanga.ui.components.MangaCoverImage
import com.de5des.justmanga.ui.components.pressScaleClickable
import com.de5des.justmanga.ui.state.AppUiState
import com.de5des.justmanga.ui.theme.JustMangaTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: AppUiState,
    onToggleSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestAllFiles: () -> Unit,
    onScanNow: () -> Unit,
    onResumeLatest: () -> Unit,
    onOpenSeries: (String) -> Unit,
) {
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
            focusRequester.requestFocus()
        } else {
            keyboard?.hide()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JustMangaTokens.InkBg)
            .statusBarsPadding(),
    ) {
        // Editorial masthead: Vagabond brush wordmark + volume count + crisp icon actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = JustMangaTokens.PagePaddingH, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconSlashMark()
                Image(
                    painter = painterResource(id = R.drawable.wordmark_vagabond),
                    contentDescription = "Just Manga",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.width(122.dp).height(29.dp),
                )
                if (state.hasAllFiles && state.series.isNotEmpty()) {
                    Text(
                        text = MangaModelHelpers.pad2(state.series.size),
                        style = JustMangaTokens.MonoTabular,
                        color = JustMangaTokens.InkMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .semantics { contentDescription = if (state.searchOpen) "收起搜索" else "搜索漫画" }
                        .pressScaleClickable(pressedScale = 0.88f, haptic = HapticFeedbackType.TextHandleMove) {
                            onToggleSearch()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.searchOpen) {
                        IconClose(color = JustMangaTokens.Crimson)
                    } else {
                        IconSearch(color = JustMangaTokens.PaperWhite)
                    }
                }

                Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .semantics { contentDescription = "打开设置" }
                            .pressScaleClickable(pressedScale = 0.88f, haptic = HapticFeedbackType.TextHandleMove) {
                                onOpenSettings()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        IconSettings(color = JustMangaTokens.PaperWhite)
                    }
                    if (hasUpdateDot) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 8.dp, end = 7.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(JustMangaTokens.Crimson),
                        )
                    }
                }
            }
        }

        HairlineDivider(modifier = Modifier.padding(horizontal = JustMangaTokens.PagePaddingH))

        // Animated editorial underline search bar
        AnimatedVisibility(
            visible = state.searchOpen,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(modifier = Modifier.padding(horizontal = JustMangaTokens.PagePaddingH, vertical = 6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconSearch(color = JustMangaTokens.InkMuted, size = 18.dp)
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (state.searchQuery.isEmpty()) {
                            Text(
                                text = "书名、作者或标签...",
                                color = JustMangaTokens.InkMuted,
                                fontSize = 14.5.sp,
                            )
                        }
                        BasicTextField(
                            value = state.searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            cursorBrush = SolidColor(JustMangaTokens.Crimson),
                            textStyle = TextStyle(
                                color = JustMangaTokens.PaperWhite,
                                fontSize = 14.5.sp,
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester),
                        )
                    }
                    if (state.searchQuery.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .semantics { contentDescription = "清空搜索" }
                                .pressScaleClickable(pressedScale = 0.88f) { onClearSearch() },
                            contentAlignment = Alignment.Center,
                        ) {
                            IconClose(color = JustMangaTokens.InkSub, size = 16.dp)
                        }
                    }
                }
                HairlineDivider(
                    color = if (state.searchQuery.isNotEmpty()) JustMangaTokens.Crimson else JustMangaTokens.HairlineStrong,
                )
            }
        }

        // Body states
        when {
            !state.hasAllFiles -> {
                PermissionEmptyState(onRequestAllFiles = onRequestAllFiles)
            }
            state.series.isEmpty() -> {
                EmptyShelfState(
                    libraryDir = state.libraryDir,
                    scanning = state.scanning,
                    onScanNow = onScanNow,
                    onOpenSettings = onOpenSettings,
                )
            }
            else -> {
                val refreshState = rememberPullToRefreshState()
                PullToRefreshBox(
                    isRefreshing = state.scanning,
                    onRefresh = onScanNow,
                    state = refreshState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    indicator = {
                        PullToRefreshDefaults.Indicator(
                            state = refreshState,
                            isRefreshing = state.scanning,
                            containerColor = JustMangaTokens.InkElevated,
                            color = JustMangaTokens.Crimson,
                            modifier = Modifier.align(Alignment.TopCenter),
                        )
                    },
                ) {
                    val latestProgress = if (state.searchQuery.isEmpty()) state.progress.firstOrNull() else null
                    val latestSeries = latestProgress?.let { p ->
                        state.series.firstOrNull { it.id == p.seriesId }
                    }

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                        contentPadding = PaddingValues(
                            start = JustMangaTokens.PagePaddingH,
                            end = JustMangaTokens.PagePaddingH,
                            top = 16.dp,
                            bottom = 32.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(13.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        // Tankobon Obi resume strip
                        if (latestProgress != null && latestSeries != null) {
                            item(key = "resume_obi", span = { GridItemSpan(3) }) {
                                ResumeObiCard(
                                    series = latestSeries,
                                    progress = latestProgress,
                                    state = state,
                                    onClick = onResumeLatest,
                                )
                            }
                        }

                        if (filteredSeries.isEmpty()) {
                            item(key = "no_match", span = { GridItemSpan(3) }) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 56.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "NO MATCH",
                                        style = JustMangaTokens.MonoTabular,
                                        color = JustMangaTokens.Crimson,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.2.sp,
                                    )
                                    Text(
                                        text = "未找到与「${state.searchQuery}」匹配的漫画",
                                        color = JustMangaTokens.InkMuted,
                                        fontSize = 13.5.sp,
                                    )
                                }
                            }
                        } else {
                            items(
                                items = filteredSeries,
                                key = { it.id },
                            ) { ser ->
                                MangaCoverCard(
                                    series = ser,
                                    state = state,
                                    onClick = { onOpenSeries(ser.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionEmptyState(onRequestAllFiles: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        IconTankobonEmpty()
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "STORAGE ACCESS",
            style = JustMangaTokens.MonoTabular,
            color = JustMangaTokens.Crimson,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "授权读取你的专属漫画目录",
            color = JustMangaTokens.PaperWhite,
            fontSize = 21.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Just Manga 仅读取你指定的本地目录，不扫描手机相册或其他隐私文件。",
            color = JustMangaTokens.InkSub,
            fontSize = 14.sp,
            lineHeight = 22.sp,
        )
        Spacer(modifier = Modifier.height(24.dp))
        val btnShape = RoundedCornerShape(JustMangaTokens.RadiusControl)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(btnShape)
                .background(JustMangaTokens.Crimson)
                .pressScaleClickable(pressedScale = 0.98f, haptic = HapticFeedbackType.TextHandleMove) {
                    onRequestAllFiles()
                }
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "开启所有文件访问权限",
                color = JustMangaTokens.PaperWhite,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
            )
            IconArrowRight(color = JustMangaTokens.PaperWhite)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmptyShelfState(
    libraryDir: String,
    scanning: Boolean,
    onScanNow: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val refreshState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = scanning,
        onRefresh = onScanNow,
        state = refreshState,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = refreshState,
                isRefreshing = scanning,
                containerColor = JustMangaTokens.InkElevated,
                color = JustMangaTokens.Crimson,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 28.dp)
                .padding(top = 96.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconTankobonEmpty()
            Text(
                text = "EMPTY SHELF",
                style = JustMangaTokens.MonoTabular,
                color = JustMangaTokens.Crimson,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp,
            )
            Text(
                text = "书架还是空的",
                color = JustMangaTokens.PaperWhite,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                text = libraryDir,
                fontFamily = FontFamily.Monospace,
                color = JustMangaTokens.PaperWhite.copy(alpha = 0.85f),
                fontSize = 12.5.sp,
                lineHeight = 19.sp,
            )
            Text(
                text = "把漫画文件夹或 CBZ / CBR / CB7 / EPUB / PDF 放进这个目录，下拉刷新即可直接阅读。",
                color = JustMangaTokens.InkSub,
                fontSize = 13.5.sp,
                lineHeight = 21.sp,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val shape = RoundedCornerShape(JustMangaTokens.RadiusControl)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .clip(shape)
                        .background(JustMangaTokens.Crimson)
                        .pressScaleClickable(pressedScale = 0.98f, haptic = HapticFeedbackType.TextHandleMove) {
                            onScanNow()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "立即扫描",
                        color = JustMangaTokens.PaperWhite,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .clip(shape)
                        .background(JustMangaTokens.InkSurface)
                        .border(1.dp, JustMangaTokens.HairlineStrong, shape)
                        .pressScaleClickable(pressedScale = 0.98f) { onOpenSettings() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "更改目录",
                        color = JustMangaTokens.PaperWhite,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun ResumeObiCard(
    series: SeriesItem,
    progress: ProgressEntry,
    state: AppUiState,
    onClick: () -> Unit,
) {
    val title = MangaModelHelpers.effectiveTitle(series, state.scrapedById)
    val cover = MangaModelHelpers.effectiveCover(series, state.scrapedById)
    val shape = RoundedCornerShape(JustMangaTokens.RadiusControl)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(JustMangaTokens.InkSurface)
            .border(1.dp, JustMangaTokens.Hairline, shape)
            .pressScaleClickable(pressedScale = 0.985f, haptic = HapticFeedbackType.TextHandleMove) { onClick() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(74.dp)
                .background(JustMangaTokens.Crimson),
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(38.dp)
                    .height(54.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(JustMangaTokens.InkElevated),
            ) {
                if (cover.isNotEmpty()) {
                    MangaCoverImage(
                        uri = cover,
                        contentDescription = title,
                        maxWidthPx = 140,
                        maxHeightPx = 200,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                BookSpineOverlay()
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = "CONTINUE · 继续阅读",
                    style = JustMangaTokens.MonoTabular,
                    color = JustMangaTokens.Crimson,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                )
                Text(
                    text = title,
                    color = JustMangaTokens.PaperWhite,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${progress.chapterTitle}  ·  P.${MangaModelHelpers.pad2(progress.page + 1)}",
                    style = JustMangaTokens.MonoTabular,
                    color = JustMangaTokens.InkMuted,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            IconArrowRight(color = JustMangaTokens.PaperWhite)
        }
    }
}

@Composable
private fun MangaCoverCard(
    series: SeriesItem,
    state: AppUiState,
    onClick: () -> Unit,
) {
    val prog = state.progressFor(series.id)
    val hasProg = prog != null
    val readCnt = MangaModelHelpers.countReadInSeries(series, state.readChapters)
    val title = MangaModelHelpers.effectiveTitle(series, state.scrapedById)
    val cover = MangaModelHelpers.effectiveCover(series, state.scrapedById)

    val subText = when {
        prog != null -> "P.${MangaModelHelpers.pad2(prog.page + 1)} · ${prog.chapterIndex + 1}/${series.chapterCount}"
        readCnt > 0 -> "$readCnt/${series.chapterCount} VOLS"
        else -> "${MangaModelHelpers.pad2(series.chapterCount)} VOLS"
    }

    val ratio = when {
        readCnt > 0 && series.chapterCount > 0 -> (readCnt.toFloat() / series.chapterCount.toFloat()).coerceIn(0.08f, 1f)
        prog != null && series.chapterCount > 0 -> ((prog.chapterIndex + 1).toFloat() / series.chapterCount.toFloat()).coerceIn(0.08f, 1f)
        prog != null -> 0.14f
        else -> 0f
    }
    val showBar = hasProg || readCnt > 0
    val coverShape = RoundedCornerShape(JustMangaTokens.RadiusSharp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pressScaleClickable(pressedScale = 0.965f, haptic = HapticFeedbackType.TextHandleMove) { onClick() },
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.69f)
                .clip(coverShape)
                .background(JustMangaTokens.InkSurface)
                .border(1.dp, JustMangaTokens.Hairline, coverShape),
        ) {
            if (cover.isNotEmpty()) {
                MangaCoverImage(
                    uri = cover,
                    contentDescription = title,
                    maxWidthPx = 360,
                    maxHeightPx = 520,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(10.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(modifier = Modifier.width(14.dp).height(2.dp).background(JustMangaTokens.Crimson))
                    Text(
                        text = title,
                        color = JustMangaTokens.PaperWhite.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${MangaModelHelpers.pad2(series.chapterCount)} VOLS",
                        style = JustMangaTokens.MonoTabular,
                        color = JustMangaTokens.InkMuted,
                        fontSize = 10.sp,
                    )
                }
            }

            BookSpineOverlay(modifier = Modifier.align(Alignment.CenterStart))

            if (showBar) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .background(Color.Black.copy(alpha = 0.55f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .weight(ratio.coerceAtLeast(0.01f))
                            .background(JustMangaTokens.Crimson),
                    )
                    if (ratio < 1f) {
                        Spacer(modifier = Modifier.weight((1f - ratio).coerceAtLeast(0.01f)))
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = JustMangaTokens.PaperWhite,
                fontSize = 12.5.sp,
                lineHeight = 16.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subText,
                style = JustMangaTokens.MonoTabular,
                color = if (hasProg) JustMangaTokens.InkSub else JustMangaTokens.InkMuted,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
