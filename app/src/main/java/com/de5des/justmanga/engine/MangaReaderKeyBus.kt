package com.de5des.justmanga.engine

import android.view.KeyEvent
import java.lang.ref.WeakReference

object MangaReaderKeyBus {
  private val lock = Any()

  @Volatile
  var volumePagingEnabled: Boolean = true

  @Volatile
  private var activeReaderRef: WeakReference<MangaReaderView>? = null

  fun attach(view: MangaReaderView) {
    synchronized(lock) {
      activeReaderRef = WeakReference(view)
    }
  }

  fun detach(view: MangaReaderView) {
    synchronized(lock) {
      if (activeReaderRef?.get() === view) {
        activeReaderRef = null
      }
    }
  }

  fun isActive(view: MangaReaderView): Boolean {
    synchronized(lock) {
      return activeReaderRef?.get() === view
    }
  }

  fun hasActiveReader(): Boolean {
    synchronized(lock) {
      return activeReaderRef?.get() != null
    }
  }

  fun shouldConsumeVolumeUp(): Boolean {
    return volumePagingEnabled && activeReaderRef?.get() != null
  }

  fun handleVolumeKey(keyCode: Int): Boolean {
    if (!volumePagingEnabled) return false
    val view = activeReaderRef?.get() ?: return false
    return when (keyCode) {
      KeyEvent.KEYCODE_VOLUME_DOWN -> {
        view.post { view.stepPage(+1) }
        true
      }
      KeyEvent.KEYCODE_VOLUME_UP -> {
        view.post { view.stepPage(-1) }
        true
      }
      else -> false
    }
  }
}
