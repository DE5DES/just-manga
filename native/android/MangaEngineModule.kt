package com.de5des.justmanga

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import com.facebook.react.bridge.LifecycleEventListener
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

class MangaEngineModule(private val appContext: ReactApplicationContext) :
  ReactContextBaseJavaModule(appContext), LifecycleEventListener {

  private val ioExecutor = Executors.newSingleThreadExecutor { r ->
    Thread(r, "JustManga-IO").apply { isDaemon = true }
  }

  init {
    NativeStateStore.init(appContext)
    appContext.addLifecycleEventListener(this)
  }

  override fun getName(): String = "MangaEngine"

  override fun onHostResume() {
    // No-op
  }

  override fun onHostPause() {
    NativeStateStore.flushNow()
  }

  override fun onHostDestroy() {
    NativeStateStore.flushNow()
  }

  override fun invalidate() {
    try {
      appContext.removeLifecycleEventListener(this)
    } catch (_: Exception) {
    }
    NativeStateStore.flushNow()
    super.invalidate()
  }

  private fun hasAllFilesAccess(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      Environment.isExternalStorageManager()
    } else {
      true
    }
  }

  private fun buildPingPayload(): JSONObject {
    val maxHeapMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L)
    val defaultDir = MangaLibraryScanner.defaultLibraryDir().absolutePath
    val hasAccess = hasAllFilesAccess()
    if (hasAccess) {
      MangaLibraryScanner.ensureDirectory(defaultDir)
    }
    return JSONObject().apply {
      put("nativeOk", true)
      put("platform", "android")
      put("apiLevel", Build.VERSION.SDK_INT)
      put("abi", Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown")
      put("model", Build.MODEL ?: "Android")
      put("hasAllFilesAccess", hasAccess)
      put("maxHeapMb", maxHeapMb)
      put("defaultLibraryDir", defaultDir)
    }
  }

  @ReactMethod
  fun ping(promise: Promise) {
    try {
      promise.resolve(buildPingPayload().toString())
    } catch (e: Exception) {
      promise.reject("PING_ERROR", e.message, e)
    }
  }

  @ReactMethod
  fun bootstrap(rootPath: String?, promise: Promise) {
    ioExecutor.execute {
      try {
        val pingObj = buildPingPayload()
        val stateRaw = NativeStateStore.loadFullStateJson()
        val defaultDir = pingObj.optString("defaultLibraryDir", MangaLibraryScanner.defaultLibraryDir().absolutePath)
        val hasAccess = pingObj.optBoolean("hasAllFilesAccess", false)

        val savedLibDir = NativeStateStore.getLibraryDirHint().trim()
        val trimmedReq = rootPath?.trim().orEmpty()
        val target = when {
          trimmedReq.isNotEmpty() && trimmedReq != defaultDir -> trimmedReq
          savedLibDir.isNotEmpty() -> savedLibDir
          trimmedReq.isNotEmpty() -> trimmedReq
          else -> defaultDir
        }
        if (hasAccess && target == defaultDir) {
          MangaLibraryScanner.ensureDirectory(target)
        }

        val cachedLib = if (hasAccess) MangaLibraryScanner.loadCachedLibrary(target) else null
        val libraryObj = cachedLib ?: JSONObject().apply {
          val dir = File(target)
          put("rootPath", dir.absolutePath)
          put("exists", hasAccess && dir.exists() && dir.isDirectory)
          put("scanMs", 0L)
          put("fromCache", false)
          put("series", JSONArray())
        }

        val payload = JSONObject().apply {
          put("ping", pingObj)
          put("stateRaw", stateRaw)
          put("library", libraryObj)
        }
        promise.resolve(payload.toString())
      } catch (e: Exception) {
        promise.reject("BOOTSTRAP_ERROR", e.message, e)
      }
    }
  }

  @ReactMethod
  fun getStorageStatus(promise: Promise) {
    try {
      val defaultDir = MangaLibraryScanner.defaultLibraryDir().absolutePath
      val hasAccess = hasAllFilesAccess()
      if (hasAccess) {
        MangaLibraryScanner.ensureDirectory(defaultDir)
      }
      val payload = JSONObject().apply {
        put("hasAllFilesAccess", hasAccess)
        put("defaultLibraryDir", defaultDir)
      }
      promise.resolve(payload.toString())
    } catch (e: Exception) {
      promise.reject("STORAGE_STATUS_ERROR", e.message, e)
    }
  }

  @ReactMethod
  fun requestAllFilesAccess(promise: Promise) {
    try {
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
        promise.resolve(JSONObject().put("opened", true).toString())
      } else {
        promise.resolve(JSONObject().put("opened", false).toString())
      }
    } catch (e: Exception) {
      promise.reject("ALL_FILES_INTENT_ERROR", e.message, e)
    }
  }

  @ReactMethod
  fun scanLibrary(rootPath: String?, promise: Promise) {
    ioExecutor.execute {
      try {
        val target = if (rootPath.isNullOrBlank()) {
          MangaLibraryScanner.defaultLibraryDir().absolutePath
        } else {
          rootPath.trim()
        }
        if (hasAllFilesAccess() && target == MangaLibraryScanner.defaultLibraryDir().absolutePath) {
          MangaLibraryScanner.ensureDirectory(target)
        }
        val result = MangaLibraryScanner.scanLibrary(appContext, target)
        promise.resolve(result.toString())
      } catch (e: Exception) {
        promise.reject("SCAN_ERROR", e.message, e)
      }
    }
  }

  @ReactMethod
  fun scanLibraryIncremental(rootPath: String?, forceFull: Boolean, promise: Promise) {
    ioExecutor.execute {
      try {
        val target = if (rootPath.isNullOrBlank()) {
          MangaLibraryScanner.defaultLibraryDir().absolutePath
        } else {
          rootPath.trim()
        }
        if (hasAllFilesAccess() && target == MangaLibraryScanner.defaultLibraryDir().absolutePath) {
          MangaLibraryScanner.ensureDirectory(target)
        }
        val result = MangaLibraryScanner.scanLibraryIncremental(appContext, target, forceFull)
        promise.resolve(result.toString())
      } catch (e: Exception) {
        promise.reject("SCAN_INCREMENTAL_ERROR", e.message, e)
      }
    }
  }

  @ReactMethod
  fun setVolumeKeysEnabled(enabled: Boolean, promise: Promise) {
    MangaReaderKeyBus.volumePagingEnabled = enabled
    promise.resolve(JSONObject().put("enabled", enabled).toString())
  }

  @ReactMethod
  fun loadAppState(promise: Promise) {
    ioExecutor.execute {
      try {
        val raw = NativeStateStore.loadFullStateJson()
        promise.resolve(raw)
      } catch (e: Exception) {
        promise.reject("STATE_LOAD_ERROR", e.message, e)
      }
    }
  }

  @ReactMethod
  fun saveAppState(json: String?, promise: Promise) {
    val payload = json ?: ""
    if (payload.isEmpty()) {
      promise.resolve(JSONObject().put("saved", false).toString())
      return
    }
    try {
      NativeStateStore.saveFullStateAsync(payload)
      promise.resolve(JSONObject().put("saved", true).toString())
    } catch (e: Exception) {
      promise.reject("STATE_SAVE_ERROR", e.message, e)
    }
  }

  @ReactMethod
  fun flushState(promise: Promise) {
    ioExecutor.execute {
      try {
        NativeStateStore.flushNow()
        promise.resolve(JSONObject().put("flushed", true).toString())
      } catch (e: Exception) {
        promise.reject("STATE_FLUSH_ERROR", e.message, e)
      }
    }
  }

  @ReactMethod
  fun clearCache(promise: Promise) {
    ioExecutor.execute {
      try {
        MangaPagePipeline.clearMemoryCache()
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
        promise.resolve(JSONObject().put("cleared", true).toString())
      } catch (e: Exception) {
        promise.reject("CLEAR_CACHE_ERROR", e.message, e)
      }
    }
  }
}
