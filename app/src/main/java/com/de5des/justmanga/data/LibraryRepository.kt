package com.de5des.justmanga.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import com.de5des.justmanga.engine.MangaLibraryScanner
import com.de5des.justmanga.engine.MangaPagePipeline
import com.de5des.justmanga.engine.MangaReaderKeyBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Pure Kotlin gateway separating Android I/O & network calls from AppViewModel so full business logic
 * can be verified deterministically in pure JVM unit tests.
 */
interface AppGateway {
    fun currentTimeMillis(): Long = System.currentTimeMillis()
    suspend fun bootstrap(defaultFallbackDir: String): BootstrapPayload
    suspend fun getStorageStatus(): StorageStatus
    suspend fun scanLibraryIncremental(rootPath: String, forceFull: Boolean): ScanResult
    suspend fun loadPersistedStateRaw(): String
    fun savePersistedStateAsync(json: String)
    suspend fun flushState()
    fun setVolumeKeysEnabled(enabled: Boolean)
    suspend fun clearCache(): Boolean
    suspend fun scrapeBangumi(seriesId: String, rawTitle: String): ScrapeResult
    suspend fun checkUpdate(currentVersionCode: Long): UpdateCheckResult
    fun openAllFilesAccessSettings(): Boolean
    fun openExternalUrl(url: String): Boolean
}

class AndroidAppGateway(
    private val appContext: Context,
    private val onCoverMemoryCacheCleared: () -> Unit = {},
) : AppGateway {

    init {
        NativeStateStore.init(appContext)
    }

    private fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    override suspend fun bootstrap(defaultFallbackDir: String): BootstrapPayload = withContext(Dispatchers.IO) {
        val defaultDir = MangaLibraryScanner.defaultLibraryDir().absolutePath
        val hasAccess = hasAllFilesAccess()
        if (hasAccess) {
            MangaLibraryScanner.ensureDirectory(defaultDir)
        }
        val stateRaw = NativeStateStore.loadFullStateJson()
        val savedDir = NativeStateStore.getLibraryDirHint().trim()
        val target = when {
            savedDir.isNotEmpty() -> savedDir
            defaultFallbackDir.isNotBlank() -> defaultFallbackDir.trim()
            else -> defaultDir
        }
        if (hasAccess && target == defaultDir) {
            MangaLibraryScanner.ensureDirectory(target)
        }
        val cachedJson = if (hasAccess) MangaLibraryScanner.loadCachedLibrary(target) else null
        val cachedScan = cachedJson?.let { MangaModelHelpers.parseScanResult(it, defaultChanged = false) }
        BootstrapPayload(
            status = StorageStatus(hasAllFilesAccess = hasAccess, defaultLibraryDir = defaultDir),
            stateRaw = stateRaw,
            cachedLibrary = cachedScan,
        )
    }

    override suspend fun getStorageStatus(): StorageStatus = withContext(Dispatchers.IO) {
        val defaultDir = MangaLibraryScanner.defaultLibraryDir().absolutePath
        val hasAccess = hasAllFilesAccess()
        if (hasAccess) {
            MangaLibraryScanner.ensureDirectory(defaultDir)
        }
        StorageStatus(hasAllFilesAccess = hasAccess, defaultLibraryDir = defaultDir)
    }

    override suspend fun scanLibraryIncremental(rootPath: String, forceFull: Boolean): ScanResult =
        withContext(Dispatchers.IO) {
            val defaultDir = MangaLibraryScanner.defaultLibraryDir().absolutePath
            val target = rootPath.trim().ifEmpty { defaultDir }
            if (hasAllFilesAccess() && target == defaultDir) {
                MangaLibraryScanner.ensureDirectory(target)
            }
            val resultJson = MangaLibraryScanner.scanLibraryIncremental(appContext, target, forceFull)
            MangaModelHelpers.parseScanResult(resultJson, defaultChanged = forceFull)
        }

    override suspend fun loadPersistedStateRaw(): String = withContext(Dispatchers.IO) {
        NativeStateStore.loadFullStateJson()
    }

    override fun savePersistedStateAsync(json: String) {
        if (json.isNotBlank()) {
            NativeStateStore.saveFullStateAsync(json)
        }
    }

    override suspend fun flushState() = withContext(Dispatchers.IO) {
        NativeStateStore.flushNow()
    }

    override fun setVolumeKeysEnabled(enabled: Boolean) {
        MangaReaderKeyBus.volumePagingEnabled = enabled
    }

    override suspend fun clearCache(): Boolean = withContext(Dispatchers.IO) {
        try {
            MangaPagePipeline.clearMemoryCache()
            onCoverMemoryCacheCleared()
            File(appContext.cacheDir, "covers").deleteRecursively()
            val archiveWork = File(appContext.cacheDir, "archive_work")
            if (archiveWork.exists() && archiveWork.isDirectory) {
                val children = archiveWork.listFiles() ?: emptyArray()
                for (child in children) {
                    if (child.isDirectory && MangaPagePipeline.isActiveWorkDir(child)) {
                        continue
                    }
                    child.deleteRecursively()
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun scrapeBangumi(seriesId: String, rawTitle: String): ScrapeResult =
        withContext(Dispatchers.IO) {
            BangumiScraper.scrape(seriesId, rawTitle, appContext.filesDir)
        }

    override suspend fun checkUpdate(currentVersionCode: Long): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            GitHubUpdateChecker.checkLatest(currentVersionCode)
        }

    override fun openAllFilesAccessSettings(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:${appContext.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    appContext.startActivity(intent)
                } catch (_: Exception) {
                    val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    appContext.startActivity(fallback)
                }
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    override fun openExternalUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(trimmed)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        /**
         * Resolves a standard Android SAF directory tree URI (e.g. primary:Just Manga) into a
         * direct filesystem path for the high-speed native scanner.
         */
        fun resolveTreeUriToPath(treeUri: Uri): String? {
            return try {
                val docId = DocumentsContract.getTreeDocumentId(treeUri) ?: return null
                val parts = docId.split(":", limit = 2)
                if (parts.isEmpty()) return null
                val volume = parts[0]
                val relPath = if (parts.size > 1) parts[1].trimStart('/') else ""
                if (volume.equals("primary", ignoreCase = true)) {
                    val base = Environment.getExternalStorageDirectory().absolutePath
                    if (relPath.isEmpty()) base else "$base/$relPath"
                } else if (volume.isNotEmpty() && !volume.equals("home", ignoreCase = true)) {
                    if (relPath.isEmpty()) "/storage/$volume" else "/storage/$volume/$relPath"
                } else if (volume.equals("home", ignoreCase = true)) {
                    val docs = File(Environment.getExternalStorageDirectory(), "Documents").absolutePath
                    if (relPath.isEmpty()) docs else "$docs/$relPath"
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}
