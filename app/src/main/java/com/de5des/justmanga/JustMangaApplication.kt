package com.de5des.justmanga

import android.app.Application
import com.de5des.justmanga.data.NativeStateStore
import com.de5des.justmanga.engine.MangaPagePipeline
import com.de5des.justmanga.ui.components.CoverImageLoader

class JustMangaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        NativeStateStore.init(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        MangaPagePipeline.onTrimMemory(level)
        CoverImageLoader.onTrimMemory(level)
    }
}
