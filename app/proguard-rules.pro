# Keep NDK libarchive JNI bindings
-keep class me.zhanghai.android.libarchive.** { *; }

# Keep core engine reflection / JNI entry points
-keep class com.de5des.justmanga.engine.MangaReaderView { *; }
-keep class com.de5des.justmanga.engine.MangaPagePipeline { *; }
-keep class com.de5des.justmanga.data.NativeStateStore { *; }
