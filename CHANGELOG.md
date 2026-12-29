# Changelog

All notable changes to **Just Manga** are documented in this file.
This project uses **UTC CalVer** (`YYYY.MM.DD-HHMMZ`).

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
