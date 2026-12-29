package com.de5des.justmanga

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

class MangaEngineModule(private val appContext: ReactApplicationContext) :
  ReactContextBaseJavaModule(appContext) {

  private val ioExecutor = Executors.newSingleThreadExecutor { r ->
    Thread(r, "JustManga-IO")
  }

  override fun getName(): String = "MangaEngine"

  private fun hasAllFilesAccess(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      Environment.isExternalStorageManager()
    } else {
      true
    }
  }

  @ReactMethod
  fun ping(promise: Promise) {
    try {
      val maxHeapMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L)
      val defaultDir = MangaLibraryScanner.defaultLibraryDir().absolutePath
      val hasAccess = hasAllFilesAccess()
      if (hasAccess) {
        MangaLibraryScanner.ensureDirectory(defaultDir)
      }
      val payload = JSONObject().apply {
        put("nativeOk", true)
        put("platform", "android")
        put("apiLevel", Build.VERSION.SDK_INT)
        put("abi", Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown")
        put("model", Build.MODEL ?: "Android")
        put("hasAllFilesAccess", hasAccess)
        put("maxHeapMb", maxHeapMb)
        put("defaultLibraryDir", defaultDir)
      }
      promise.resolve(payload.toString())
    } catch (e: Exception) {
      promise.reject("PING_ERROR", e.message, e)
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
  fun setVolumeKeysEnabled(enabled: Boolean, promise: Promise) {
    MangaReaderKeyBus.volumePagingEnabled = enabled
    promise.resolve(JSONObject().put("enabled", enabled).toString())
  }

  @ReactMethod
  fun clearCache(promise: Promise) {
    ioExecutor.execute {
      try {
        MangaPagePipeline.clearMemoryCache()
        File(appContext.cacheDir, "covers").deleteRecursively()
        File(appContext.cacheDir, "archive_work").deleteRecursively()
        promise.resolve(JSONObject().put("cleared", true).toString())
      } catch (e: Exception) {
        promise.reject("CLEAR_CACHE_ERROR", e.message, e)
      }
    }
  }
}
