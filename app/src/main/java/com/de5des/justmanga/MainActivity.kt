package com.de5des.justmanga

import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.de5des.justmanga.data.AndroidAppGateway
import com.de5des.justmanga.data.Screen
import com.de5des.justmanga.engine.MangaReaderKeyBus
import com.de5des.justmanga.ui.components.CoverImageLoader
import com.de5des.justmanga.ui.components.EditorialToastOverlay
import com.de5des.justmanga.ui.screens.DetailScreen
import com.de5des.justmanga.ui.screens.LibraryScreen
import com.de5des.justmanga.ui.screens.ReaderScreen
import com.de5des.justmanga.ui.screens.SettingsScreen
import com.de5des.justmanga.ui.state.AppViewModel
import com.de5des.justmanga.ui.theme.JustMangaTheme
import com.de5des.justmanga.ui.theme.JustMangaTokens

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels {
        AppViewModel.Factory(
            AndroidAppGateway(
                appContext = applicationContext,
                onCoverMemoryCacheCleared = { CoverImageLoader.clear() },
            )
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )

        setContent {
            JustMangaTheme {
                JustMangaRoot(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.controller.onAppResume()
    }

    override fun onPause() {
        viewModel.controller.onAppPause()
        super.onPause()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                if (MangaReaderKeyBus.handleVolumeKey(event.keyCode)) {
                    return true
                }
            }
        } else if (event.action == KeyEvent.ACTION_UP) {
            if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                if (MangaReaderKeyBus.shouldConsumeVolumeUp()) {
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }
}

private fun Screen.navRank(): Int = when (this) {
    Screen.Library -> 0
    Screen.Detail -> 1
    Screen.Settings -> 1
    Screen.Reader -> 2
}

@Composable
private fun JustMangaRoot(viewModel: AppViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val controller = viewModel.controller
    val activity = LocalContext.current as? ComponentActivity

    // Immediate zero-lag immersive system bars driven directly by top-level screen & HUD state
    LaunchedEffect(activity, state.screen, state.readerHud) {
        val window = activity?.window ?: return@LaunchedEffect
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (state.screen == Screen.Reader && !state.readerHud) {
            insets.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            insets.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            val resolved = AndroidAppGateway.resolveTreeUriToPath(treeUri)
            if (!resolved.isNullOrBlank()) {
                controller.applyLibraryDir(resolved)
            } else {
                controller.showToast("无法解析该目录路径，请手动输入")
            }
        }
    }

    // Intercept system back whenever we are not on idle root Library
    BackHandler(enabled = state.screen != Screen.Library || state.searchOpen) {
        controller.handleBack()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(JustMangaTokens.InkBg),
    ) {
        AnimatedContent(
            targetState = state.screen,
            transitionSpec = {
                val forward = targetState.navRank() > initialState.navRank()
                val involvesReader = targetState == Screen.Reader || initialState == Screen.Reader
                if (involvesReader) {
                    fadeIn(animationSpec = tween(160)) togetherWith fadeOut(animationSpec = tween(140))
                } else if (forward) {
                    (slideInHorizontally(tween(200)) { it / 5 } + fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(tween(200)) { -it / 8 } + fadeOut(tween(140)))
                } else {
                    (slideInHorizontally(tween(200)) { -it / 8 } + fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(tween(200)) { it / 5 } + fadeOut(tween(140)))
                }
            },
            label = "screenTransition",
        ) { currentScreen ->
            when (currentScreen) {
                Screen.Library -> LibraryScreen(
                    state = state,
                    onToggleSearch = controller::toggleSearch,
                    onSearchQueryChange = controller::setSearchQuery,
                    onClearSearch = controller::clearSearch,
                    onOpenSettings = controller::openSettings,
                    onRequestAllFiles = controller::requestAllFilesAccess,
                    onScanNow = controller::scanNow,
                    onResumeLatest = controller::resumeLatest,
                    onOpenSeries = controller::openSeries,
                )
                Screen.Detail -> DetailScreen(
                    state = state,
                    onBack = { controller.handleBack() },
                    onManualScrape = controller::manualScrape,
                    onToggleSummary = controller::toggleSummary,
                    onStartOrContinue = controller::startOrContinue,
                    onOpenChapter = controller::openChapter,
                    onMarkChapterRead = controller::markChapterRead,
                    onMarkChaptersUpTo = controller::markChaptersUpTo,
                )
                Screen.Reader -> ReaderScreen(
                    state = state,
                    onCenterTap = controller::onReaderCenterTap,
                    onPageChange = controller::onReaderPageChanged,
                    onChapterLoaded = controller::onReaderChapterLoaded,
                    onBoundaryStep = controller::onReaderBoundaryStep,
                    onExitReader = controller::exitReader,
                    onSetReaderMode = controller::setReaderMode,
                    onJumpToPage = controller::jumpToPage,
                    onStepChapter = controller::stepChapter,
                )
                Screen.Settings -> SettingsScreen(
                    state = state,
                    onBack = { controller.handleBack() },
                    onDownloadUpdate = controller::downloadUpdate,
                    onToggleDirEditor = controller::toggleDirEditor,
                    onDirInputChange = controller::setLibraryDirInput,
                    onApplyDir = { controller.applyLibraryDir() },
                    onResetDefaultDir = controller::resetDefaultLibraryDir,
                    onPickDirectory = { folderPickerLauncher.launch(null) },
                    onSetDefaultMode = controller::setDefaultMode,
                    onSetVolumeKeys = controller::setVolumeKeys,
                    onScrapeAll = controller::startScrapeAll,
                    onClearCache = controller::clearCache,
                    onCheckUpdateManual = controller::checkUpdateManual,
                )
            }
        }

        EditorialToastOverlay(message = state.toast)
    }
}
