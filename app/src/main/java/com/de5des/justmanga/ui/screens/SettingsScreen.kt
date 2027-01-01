package com.de5des.justmanga.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.de5des.justmanga.BuildConfig
import com.de5des.justmanga.data.MangaModelHelpers
import com.de5des.justmanga.data.ReadMode
import com.de5des.justmanga.ui.components.EditorialSwitch
import com.de5des.justmanga.ui.components.HairlineDivider
import com.de5des.justmanga.ui.components.IconArrowRight
import com.de5des.justmanga.ui.components.IconBack
import com.de5des.justmanga.ui.components.IconFolder
import com.de5des.justmanga.ui.components.ReadingModeRail
import com.de5des.justmanga.ui.components.pressScaleClickable
import com.de5des.justmanga.ui.state.AppUiState
import com.de5des.justmanga.ui.theme.JustMangaTokens

@Composable
fun SettingsScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onDownloadUpdate: () -> Unit,
    onToggleDirEditor: () -> Unit,
    onDirInputChange: (String) -> Unit,
    onApplyDir: () -> Unit,
    onResetDefaultDir: () -> Unit,
    onPickDirectory: () -> Unit,
    onSetDefaultMode: (ReadMode) -> Unit,
    onSetVolumeKeys: (Boolean) -> Unit,
    onScrapeAll: () -> Unit,
    onClearCache: () -> Unit,
    onCheckUpdateManual: () -> Unit,
) {
    val hasUpdate = state.hasPendingUpdate()
    val haptics = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JustMangaTokens.InkBg)
            .statusBarsPadding(),
    ) {
        // Minimal top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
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
            Text(
                text = "设置",
                color = JustMangaTokens.PaperWhite,
                fontSize = 19.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }

        HairlineDivider(modifier = Modifier.padding(horizontal = JustMangaTokens.PagePaddingH))

        // Ultra-minimal single-screen 6-row checklist
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = JustMangaTokens.PagePaddingH)
                .padding(top = 12.dp, bottom = 32.dp),
        ) {
            // Optional slim update notice when a newer release exists
            if (hasUpdate) {
                val shape = RoundedCornerShape(JustMangaTokens.RadiusControl)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .clip(shape)
                        .background(JustMangaTokens.CrimsonTint)
                        .border(1.dp, JustMangaTokens.Crimson.copy(alpha = 0.45f), shape)
                        .pressScaleClickable(pressedScale = 0.985f, haptic = HapticFeedbackType.TextHandleMove) {
                            onDownloadUpdate()
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(48.dp)
                            .background(JustMangaTokens.Crimson),
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "新版本 v${state.latestVersionName}",
                            style = JustMangaTokens.MonoTabular,
                            color = JustMangaTokens.PaperWhite,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "下载更新 →",
                            color = JustMangaTokens.Crimson,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // 1 / Dedicated library directory (collapsed by default; tap to edit or pick via system picker)
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleDirEditor()
                        },
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "漫画目录",
                        color = JustMangaTokens.PaperWhite,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = MangaModelHelpers.shortenDirLabel(state.libraryDir),
                        fontFamily = FontFamily.Monospace,
                        color = JustMangaTokens.InkMuted,
                        fontSize = 12.5.sp,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }

                AnimatedVisibility(
                    visible = state.dirEditorOpen,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Column(
                        modifier = Modifier.padding(bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val fieldShape = RoundedCornerShape(JustMangaTokens.RadiusControl)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .clip(fieldShape)
                                .background(JustMangaTokens.InkSurface)
                                .border(1.dp, JustMangaTokens.HairlineStrong, fieldShape)
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (state.libraryDirInput.isEmpty()) {
                                Text(
                                    text = "/storage/emulated/0/Just Manga",
                                    fontFamily = FontFamily.Monospace,
                                    color = JustMangaTokens.InkMuted,
                                    fontSize = 13.sp,
                                )
                            }
                            BasicTextField(
                                value = state.libraryDirInput,
                                onValueChange = onDirInputChange,
                                singleLine = true,
                                cursorBrush = SolidColor(JustMangaTokens.Crimson),
                                textStyle = TextStyle(
                                    color = JustMangaTokens.PaperWhite,
                                    fontSize = 13.sp,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = {
                                    keyboard?.hide()
                                    onApplyDir()
                                }),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clip(fieldShape)
                                    .background(JustMangaTokens.Crimson)
                                    .pressScaleClickable(pressedScale = 0.98f, haptic = HapticFeedbackType.TextHandleMove) {
                                        keyboard?.hide()
                                        onApplyDir()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "保存",
                                    color = JustMangaTokens.PaperWhite,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .height(40.dp)
                                    .clip(fieldShape)
                                    .background(JustMangaTokens.InkSurface)
                                    .border(1.dp, JustMangaTokens.HairlineStrong, fieldShape)
                                    .pressScaleClickable(pressedScale = 0.98f) {
                                        keyboard?.hide()
                                        onPickDirectory()
                                    }
                                    .padding(horizontal = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconFolder(color = JustMangaTokens.PaperWhite, size = 15.dp)
                                Text(
                                    text = "选择",
                                    color = JustMangaTokens.PaperWhite,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .height(40.dp)
                                    .clip(fieldShape)
                                    .background(JustMangaTokens.InkSurface)
                                    .border(1.dp, JustMangaTokens.HairlineStrong, fieldShape)
                                    .pressScaleClickable(pressedScale = 0.98f) {
                                        keyboard?.hide()
                                        onResetDefaultDir()
                                    }
                                    .padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "默认",
                                    color = JustMangaTokens.InkSub,
                                    fontSize = 13.5.sp,
                                )
                            }
                        }
                    }
                }
            }
            HairlineDivider()

            // 2 / Default reading mode
            Row(
                modifier = Modifier.fillMaxWidth().height(58.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "默认模式",
                    color = JustMangaTokens.PaperWhite,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
                ReadingModeRail(
                    active = state.defaultMode,
                    onSelect = onSetDefaultMode,
                    height = 32.dp,
                    compact = true,
                    modifier = Modifier.width(162.dp),
                )
            }
            HairlineDivider()

            // 3 / Hardware volume key paging
            Row(
                modifier = Modifier.fillMaxWidth().height(58.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "音量键翻页",
                    color = JustMangaTokens.PaperWhite,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
                EditorialSwitch(
                    checked = state.volumeKeys,
                    onCheckedChange = onSetVolumeKeys,
                )
            }
            HairlineDivider()

            // 4 / One-tap Bangumi scrape all
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onScrapeAll()
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "刮削全部信息",
                    color = JustMangaTokens.PaperWhite,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = if (state.scrapeAllActive) {
                        "${MangaModelHelpers.pad2(state.scrapeAllIndex + 1)} / ${MangaModelHelpers.pad2(state.scrapeAllTotal)}"
                    } else {
                        "${MangaModelHelpers.pad2(state.series.size)} 部"
                    },
                    style = JustMangaTokens.MonoTabular,
                    color = if (state.scrapeAllActive) JustMangaTokens.Crimson else JustMangaTokens.InkMuted,
                    fontSize = 12.5.sp,
                    fontWeight = if (state.scrapeAllActive) FontWeight.Bold else FontWeight.Normal,
                )
            }
            HairlineDivider()

            // 5 / Clear cache
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClearCache()
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "清理缓存",
                    color = JustMangaTokens.PaperWhite,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
                IconArrowRight(color = JustMangaTokens.InkMuted)
            }
            HairlineDivider()

            // 6 / Version & manual update check
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCheckUpdateManual()
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "版本",
                    color = JustMangaTokens.PaperWhite,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hasUpdate) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(JustMangaTokens.Crimson),
                        )
                    }
                    Text(
                        text = when {
                            state.updateChecking -> "检查中..."
                            hasUpdate -> state.latestVersionName
                            else -> BuildConfig.APP_VERSION_NAME
                        },
                        style = JustMangaTokens.MonoTabular,
                        color = if (hasUpdate) JustMangaTokens.Crimson else JustMangaTokens.InkMuted,
                        fontSize = 12.5.sp,
                        fontWeight = if (hasUpdate) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}
