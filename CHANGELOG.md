# Changelog

All notable changes to **Just Manga** are documented in this file.
This project uses **UTC CalVer** (`YYYY.MM.DD-HHMMZ`).

## [2027.01.01-1153Z]

### Fixed
- **Reader Progress Scrubber Sync under React Native Fabric**: Fixed a bug introduced in the zero-bridge reader refactor where dragging the reading progress scrubber updated the HUD page counter without visually advancing the page. `MangaReaderView.jumpToPage()` now triggers a controlled Fabric measure/layout pass (and `requestTransform()`) for Webtoon jumps and non-smooth or long-range (`> 3` pages) paged jumps while preserving the 120Hz zero-relayout hot path for adjacent page turns, and resets stale jump nonces across chapter switches.

## [2026.12.30-2232Z]

### Performance & Architecture
- **Zero-Bridge Native Reader Hot Path**: While the HUD is hidden, page turns run 100% inside the native `MangaReaderView` with zero JS/Blood bridge events, frozen background screens (`Library`/`Detail`), and `v.feed` chapter-list virtualization — cutting active reader views from 209 to 52 and sustaining 0% jank across 40 rapid page turns (`99th` frame time `6ms`, `0` slow UI/bitmap uploads).
- **Lock-Free Multi-Core ZIP Decoding & Smart Pipeline**: Added `ZipConcurrentReader` (`FileChannel.pread` + `ThreadLocal<Inflater>`, auto-fallback to `ZipFile` for Zip64/encrypted archives), priority-scheduled decode queue with unified `inFlight` deduplication, `ARGB_8888` + `Bitmap.Config.HARDWARE` pass-through (API 28+), and `onTrimMemory` cache governance (native heap inside reader reduced from `48.6 MB` to `26.5 MB`).
- **Auto-Tiled Ultra-Tall Webtoon Strips**: Added `WebtoonTileModel` + `BitmapRegionDecoder` automatic vertical tiling (`<= 2048px` per tile) for long strips (`height > 4096` or aspect ratio `> 3.5`), eliminating downscale blur and OOM risk with seamless 0px seams.
- **Hot/Cold Native State Split & Incremental Library Scan**: Introduced `NativeStateStore` splitting state into hot prefs/progress, cold scraped metadata, and library index with 800ms debounced async atomic writes, monotonic progress merging, lossless migration from `just_manga_state.json`, directory-signature incremental scanning, and single-call cold-start bootstrap (average cold start `148.7ms`).

### Fixed
- **12 Stability & Correctness Fixes (B1–B12)**:
  - Fixed concurrent chapter-switch Use-After-Free via `RefCountedSource` (`B1`).
  - Eliminated per-open `JustManga-Open` thread & View/Context leak (`B2`, `B3`).
  - Protected active archive extraction workdirs during cache clearing (`B4`).
  - Fixed out-of-order solid RAR/7z/CB7 streaming to emit pages in natural order (`B5`).
  - Fixed webtoon pinch-zoom gesture interference with vertical scrolling (`B7`) and added `OverScroller` fling.
  - Fixed stepping to the previous volume to land on its last page via `initialPage = -1` (`B8`).
  - Reset `PaperDepthPageTransformer` view transforms on recycle (`B9`), eliminated double-open EPUB cover reads (`B10`), and reused Webtoon footer drawables with controlled Fabric layout passes (`B11`).
  - Added `LifecycleEventListener` flush on `onHostPause`/`onHostDestroy` so force-stopping retains exact reading progress (`B12`).

## [2026.12.29-2310Z]

### Fixed
- **Rock-Solid Native State Persistence**: Moved reading progress, read-chapter marks, Bangumi metadata cache, and settings persistence into synchronous atomic file writes (`tmp` + `fsync` + `renameTo`) in `MangaEngineModule` with a `config_loaded` guard preventing pre-load `AppLeave` blank overwrites, plus automatic migration from legacy `blood-native.json`.
- **Seamless Next/Previous Volume Flow**: Continuing past the last page in RTL/LTR paged modes (via edge tap, overscroll swipe, or volume-down key) now automatically marks the finished volume as read and transitions straight into page 1 of the next volume; Webtoon mode adds a clean end-of-volume footer card to jump directly into the next volume without backing out.
- **RTL-Mirrored Manga Progress Scrubber**: In Japanese RTL mode, the reader progress bar now fills right-to-left (dragging left advances pages) with mirrored start/end page labels and mirrored volume step buttons; Webtoon and LTR modes remain left-to-right.

### Changed
- **Custom Brush Calligraphy Wordmark**: Replaced the generic top-left title text with a bespoke *Vagabond*-inspired dry-brush katana calligraphy wordmark (`JUST MANGA`) paired with the Eye-3 crimson slash.
- **Ultra-Minimal 6-Row Settings**: Removed all verbose subtitles and section headers, collapsing the dedicated folder editor into a single tap-to-expand row and compacting the entire Settings screen into 6 clean lines.

## [2026.12.29-1025Z]

### Changed
- **Editorial "Ink & Paper" UI Overhaul**: Redesigned the entire interface in pure Blood (`src/ui_kit.blood`, `src/main.blood`) around deep ink black (`#08080A`), warm paper white (`#F4F2EE`), razor-sharp custom SVG iconography echoing the Eye-3 mark, and hairline editorial typography — removing generic dark gray rounded cards and button bricks.
- **Physical Tankobon Shelf & Book-Index Chapters**: Bookshelf covers now feature crisp `3px` cut corners, left book-spine grooves, bottom `2.5px` crimson bookmark progress lines, native pull-to-refresh, a spring-expanding underline search bar, and a manga *Obi* (belly-band) resume strip with mini cover preview. Series detail replaces repetitive chapter cards with a clean monospace-indexed catalog and expandable synopsis.
- **Interactive Reader Scrubber & Motion System**: Replaced `-10/-1/+1/+10` jump buttons with a responsive drag scrubber (`44dp` hit area) and floating monospace page preview pill; upgraded HUD overlays, mode switcher rail, and toast notifications with crisp spring physics and real multi-screen native stack navigation.
- **Native Paging & Zoom Feel**: Added a subtle paper-stack `PaperDepthPageTransformer` for RTL/LTR paging in `MangaReaderView` and `200ms` eased double-tap zoom animations for both Webtoon and single-page views.

## [2026.12.29-0552Z]

### Added
- **Dedicated Local Library**: Auto-creates `/storage/emulated/0/Just Manga` (customizable in Settings) with natural numeric sorting and zero full-disk scanning.
- **Full-Format Native Decoding Engine**: Supports image folders (including Android `ImageDecoder` hardware AVIF/HEIF), `CBZ/ZIP` random Central Directory reading, `EPUB` OPF/spine extraction, `PDF` via Android `PdfRenderer`, and `CBR/RAR` (including RAR5), `CB7/7Z`, `CBT/TAR` via NDK `libarchive`.
- **Zero-Latency Pre-Decode Pipeline**: 3-thread background pre-decoding (`N-1` and `N+1 ~ N+4`) backed by a `largeHeap` native `LruCache` bitmap pool that never crosses the JS/JSON bridge.
- **Minimalist 3-Mode Native Reader (`MangaReaderView`)**: Seamless vertical Webtoon scrolling, right-to-left Manga paging, and left-to-right paging with pinch/double-tap zoom, edge-tap navigation, volume-key paging, full-screen gesture back, and automatic progress persistence.
- **Chapter Read Management**: Long-press any chapter in series detail to mark as read, mark up to current chapter as read, or mark unread; reaching the last page marks chapters read automatically.
- **Bangumi Metadata Scraping**: Local-first (`ComicInfo.xml` / EPUB metadata) plus two-stage Bangumi v0 scraping covering title, author, genres, summary, and high-res offline-cached covers, including one-tap **Scrape All Manga** in Settings.
- **Zero-Rate-Limit Update Checks**: 24-hour throttled silent GitHub Releases check with a subtle crimson indicator dot on Settings, manual version-row check, and direct APK download.
- **Minimalist Visual Identity**: Pure-black high-contrast UI and custom **Eye-3** adaptive/monochrome icons with safe-zone margins and seamless dark splash screen.
