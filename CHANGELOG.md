# Changelog

All notable changes to **Just Manga** are documented in this file.
This project uses **UTC CalVer** (`YYYY.MM.DD-HHMMZ`).

## [2027.01.02-0915Z]

### Changed
- **Ultra-Minimalist "Slash Koma" Pure-Monochrome Icon**: Replaced the complex hand-peel woodcut icon with a razor-sharp geometric pure `#000000 / #FFFFFF` manga-page icon composed of four asymmetric panels cleaved by a diagonal blade gutter across all legacy, round, adaptive foreground, Android themed monochrome, and Android 12+ splash assets, trimming the signed `arm64-v8a` APK down to **3.94 MB**.

## [2027.01.02-0906Z]

### Changed
- **Restored Minimalist Bookshelf & Pure-White Calligraphy Masthead**: Brought back the iconic top-left brush calligraphy wordmark (`wordmark_vagabond.png`, purified to crisp `#FFFFFF` on transparent, tap to scroll to top) with only **Search + Settings** on the top-right, matching Just Manga's original clean skeleton.
- **Removed Unnecessary Shelf Bloat**: Removed the `全部 / 在读 / 已读` filter tabs, Bangumi genre chip bar, and Grid/List view toggle so opening the app goes straight into one clean 3-column cover wall with zero-Material3 monochrome pull-to-refresh, compact continue-reading strip, scroll-position retention, and right-edge auto-hiding fast scrubber.

## [2027.01.02-0852Z]

### Changed
- **Extreme Pure-Monochrome Redesign & Zero Material3**: Removed `androidx.compose.material3` completely and rebuilt every screen and control in pure `compose.foundation` around absolute `#000000` black, `#FFFFFF` white, neutral gray steps, 3 micro-rounded radii (`4dp / 5dp / 3dp`), elevated phone default system typography (`tnum`), and `1.9–2.1dp` hand-drawn rounded line icons — leaving colorful manga covers and pages as the sole color on screen.
- **Frameless Library, Scroll Retention & Fast Scrubber**: Replaced the legacy wordmark header with a centered symmetric `JUST MANGA` system-font masthead (tap to scroll to top), added 3-column cover wall / list view switching, frameless `全部 / 在读 / 已读` filtering with Bangumi genre chips, a slim `42dp` monochrome continue-reading strip, exact scroll-position retention when returning from Detail/Settings, and a unified auto-hiding draggable right-edge fast scrubber across all scrollable views.
- **Solid Pure-Black Reader HUD & Clean Settings**: Upgraded the reader HUD to 100% solid `#000000` surfaces with monochrome RTL-aware progress controls and purged legacy red/warm tints from `MangaReaderView` webtoon footers; replaced Settings' pill switch with a `5dp/3dp` monochrome dual toggle and added a pure-monochrome update modal.
- **New Pure-Monochrome Woodcut Icon**: Shipped the new high-contrast `#000000 / #FFFFFF` "bony hand peeling back a manga page" icon across adaptive, round, monochrome themed, and Android 12+ splash assets.

## [2027.01.01-1826Z]

### Changed
- **Pure Kotlin + Jetpack Compose Rewrite**: Rebuilt the entire application UI, navigation, state management, Bangumi scraper, and GitHub update checker in pure native Kotlin + Jetpack Compose (AGP 9.2 / Kotlin 2.2 / Compose BOM 2025.05), completely removing the Blood / React Native / Expo / Node.js runtime layers while preserving 100% of the battle-tested native decoding and reader canvas (`MangaReaderView` hosted via `AndroidView`).
- **88.5% Smaller APK & ~130ms Cold Start**: Reduced the signed `arm64-v8a` release APK from **36.6 MB** down to **4.2 MB** with R8 shrinking, zero third-party networking/image/icon packs, and ~126–143ms cold startup on Android 17 hardware.
- **True Virtualized Shelf & Immersive Reader**: Upgraded the 3-column shelf to virtualized `LazyVerticalGrid` backed by a byte-bounded native `CoverImageLoader` LRU cache; added zero-lag edge-to-edge immersive system bar hiding while reading, tap-or-drag scrubber navigation, higher-contrast 3-stop HUD veils on pure-white webtoon pages, and a system folder picker (`OpenDocumentTree`) inside the collapsed Settings directory editor.
- **100% Lossless Upgrade Compatibility**: Preserved package ID, release signing key, `NativeStateStore` split hot/cold/index storage files, and `bgm_covers/` cache paths so existing users upgrade in place with zero lost progress or scraped metadata.

## [2027.01.01-1153Z]

### Fixed
- **Progress Scrubber Jump Sync**: Fixed scrubber drags updating the HUD page indicator without moving the reader canvas under Fabric while preserving the 120Hz zero-relayout adjacent paging path.

## [2026.12.30-2232Z]

### Changed
- **Zero-Bridge Engine & Storage Hardening**: Introduced split hot/cold/index `NativeStateStore`, `RefCountedSource` lifetime safety, lock-free `FileChannel.pread` `ZipConcurrentReader`, `WebtoonTileModel` automatic region tiling for ultra-tall strips, hardware bitmap fast path, and incremental 4-thread library scanning.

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
