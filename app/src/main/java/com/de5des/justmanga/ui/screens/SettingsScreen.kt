package com.de5des.justmanga.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.de5des.justmanga.BuildConfig
import com.de5des.justmanga.data.MangaModelHelpers
import com.de5des.justmanga.data.ReadMode
import com.de5des.justmanga.ui.components.BackIconButton
import com.de5des.justmanga.ui.components.ColumnFastScrubber
import com.de5des.justmanga.ui.components.ConcreteTextField
import com.de5des.justmanga.ui.components.DualConcreteToggle
import com.de5des.justmanga.ui.components.IconArrowRight
import com.de5des.justmanga.ui.components.InsetRule
import com.de5des.justmanga.ui.components.JmText
import com.de5des.justmanga.ui.components.ReadingModeRail
import com.de5des.justmanga.ui.components.SolidConcreteButton
import com.de5des.justmanga.ui.components.SolidPrimaryButton
import com.de5des.justmanga.ui.state.AppUiState
import com.de5des.justmanga.ui.theme.JmColors
import com.de5des.justmanga.ui.theme.JmType
import kotlin.math.max

@Composable
fun SettingsScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onToggleDirEditor: () -> Unit,
    onDirInputChange: (String) -> Unit,
    onApplyDir: () -> Unit,
    onResetDefaultDir: () -> Unit,
    onPickDirectory: () -> Unit,
    onSetDefaultMode: (ReadMode) -> Unit,
    onSetVolumeKeys: (Boolean) -> Unit,
    onScrapeAll: () -> Unit,
    onClearCache: () -> Unit,
    onTapVersionRow: () -> Unit,
) {
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val imeBottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val bottomPad = max(navBottom.value, imeBottom.value).dp + 36.dp

    val hasUpdate = state.hasPendingUpdate()
    val haptics = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JmColors.BgPure),
    ) {
        // Minimal Header Bar (Just Seen alignment)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(JmColors.BgPure)
                .padding(top = topInset),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BackIconButton(onClick = onBack, description = "返回书架")
                JmText(text = "设置", style = JmType.H2)
            }
            InsetRule()
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(JmColors.BgPure),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = bottomPad),
            ) {
                // Row 1: Dedicated library directory (collapsed by default)
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsRow(
                        title = "漫画目录",
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleDirEditor()
                        },
                    ) {
                        JmText(
                            text = MangaModelHelpers.shortenDirLabel(state.libraryDir),
                            style = TextStyle(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = JmColors.InkTertiary,
                                textAlign = TextAlign.End,
                            ),
                            maxLines = 1,
                        )
                    }

                    if (state.dirEditorOpen) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            ConcreteTextField(
                                value = state.libraryDirInput,
                                onValueChange = onDirInputChange,
                                placeholder = "/storage/emulated/0/Just Manga",
                                onImeAction = {
                                    keyboard?.hide()
                                    onApplyDir()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SolidPrimaryButton(
                                    text = "保存",
                                    onClick = {
                                        keyboard?.hide()
                                        onApplyDir()
                                    },
                                    contentPadding = PaddingValues(vertical = 11.dp),
                                    modifier = Modifier.weight(1f),
                                )
                                SolidConcreteButton(
                                    text = "选择",
                                    onClick = {
                                        keyboard?.hide()
                                        onPickDirectory()
                                    },
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 11.dp),
                                )
                                SolidConcreteButton(
                                    text = "默认",
                                    textColor = JmColors.InkSecondary,
                                    onClick = {
                                        keyboard?.hide()
                                        onResetDefaultDir()
                                    },
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 11.dp),
                                )
                            }
                        }
                    }
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(JmColors.LineHair))
                }

                // Row 2: Default reading mode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    JmText(
                        text = "默认模式",
                        style = TextStyle(fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = JmColors.InkPrimary),
                    )
                    ReadingModeRail(
                        active = state.defaultMode,
                        onSelect = onSetDefaultMode,
                        height = 34.dp,
                        compact = true,
                        modifier = Modifier.width(166.dp),
                    )
                }
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(JmColors.LineHair))

                // Row 3: Hardware volume keys (5dp/3dp monochrome dual toggle, zero pill switch)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    JmText(
                        text = "音量键翻页",
                        style = TextStyle(fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = JmColors.InkPrimary),
                    )
                    DualConcreteToggle(
                        leftLabel = "关",
                        rightLabel = "开",
                        rightActive = state.volumeKeys,
                        onSelectLeft = { onSetVolumeKeys(false) },
                        onSelectRight = { onSetVolumeKeys(true) },
                        height = 34.dp,
                        modifier = Modifier.width(104.dp),
                    )
                }
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(JmColors.LineHair))

                // Row 4: One-tap Bangumi scrape all
                SettingsRow(
                    title = "刮削全部信息",
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onScrapeAll()
                    },
                ) {
                    JmText(
                        text = if (state.scrapeAllActive) {
                            "${MangaModelHelpers.pad2(state.scrapeAllIndex + 1)} / ${MangaModelHelpers.pad2(state.scrapeAllTotal)}"
                        } else {
                            "${state.series.size} 部"
                        },
                        style = TextStyle(
                            fontSize = 13.sp,
                            fontWeight = if (state.scrapeAllActive) FontWeight.Bold else FontWeight.SemiBold,
                            color = if (state.scrapeAllActive) JmColors.InkPrimary else JmColors.InkTertiary,
                            fontFeatureSettings = "tnum",
                        ),
                    )
                }
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(JmColors.LineHair))

                // Row 5: Clear cover & temp cache
                SettingsRow(
                    title = "清理缓存",
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClearCache()
                    },
                ) {
                    IconArrowRight(color = JmColors.InkTertiary)
                }
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(JmColors.LineHair))

                // Row 6: Version & Update Check (Just Seen quiet pure-white dot & modal)
                SettingsRow(
                    title = "版本",
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onTapVersionRow()
                    },
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        when {
                            hasUpdate -> {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(JmColors.Accent),
                                )
                                JmText(
                                    text = "新版本 ${state.latestVersionName}",
                                    style = TextStyle(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = JmColors.InkPrimary,
                                        fontFeatureSettings = "tnum",
                                    ),
                                )
                            }
                            state.updateChecking -> {
                                JmText(
                                    text = "检查中...",
                                    style = TextStyle(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = JmColors.InkTertiary,
                                    ),
                                )
                            }
                            else -> {
                                JmText(
                                    text = BuildConfig.APP_VERSION_NAME,
                                    style = TextStyle(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = JmColors.InkTertiary,
                                        fontFeatureSettings = "tnum",
                                    ),
                                )
                            }
                        }
                    }
                }

                // Subtle Attribution
                Column(
                    modifier = Modifier.padding(top = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    JmText(
                        text = "漫画元数据与封面自动刮削来自 Bangumi 番组计划公开 API。",
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            lineHeight = 17.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = JmColors.InkMuted,
                        ),
                    )
                }
            }

            ColumnFastScrubber(
                scrollState = scrollState,
                bottomInset = navBottom,
            )
        }
    }
}

@Composable
private fun SettingsRow(
    title: String,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed = interaction.collectIsPressedAsState().value
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .background(if (pressed) JmColors.BgWell else JmColors.BgPure)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        JmText(
            text = title,
            style = TextStyle(fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = JmColors.InkPrimary),
        )
        Box(
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(start = 12.dp),
        ) {
            trailing()
        }
    }
}
