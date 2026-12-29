# Contributing to Just Manga

Thanks for your interest in contributing to **Just Manga**!

## Project Philosophy & Scope

Just Manga is intentionally **minimalist and local-only**:
- **In scope**: Fast local comic/manga archive decoding, zero-latency reading UX, clean metadata parsing/scraping, stability, accessibility, and Android system integration.
- **Out of scope**: Online manga aggregation/piracy extensions, user accounts, cloud sync servers, social features, analytics/telemetry, or bloated settings menus.

Please open an issue before working on large feature changes so we can align on keeping the app lean.

## Development Setup

Prerequisites:
- Node.js 22+
- [Blood](https://blood-lang.org) `0.0.25`
- LLVM `clang` & `lld` (for WebAssembly test/dev builds)
- OpenJDK 17, Android SDK (API 36/37), Android NDK 27

```bash
npm ci
npm test
```

## Verification Checklist for PRs

1. All pure-Blood view-tree unit tests pass (`npm test`).
2. Keep Blood UI/business logic in `src/*.blood` and keep native Kotlin code in `native/android/*.kt` minimal and focused on decoding/rendering/OS APIs.
3. For Android release builds (`./gradlew assembleRelease`), verify that `lib/arm64-v8a/libbloodapp.so` is present and its Blood hash matches `assets/index.android.bundle`.
4. Never commit keystores, credentials, copyrighted manga samples, or absolute local machine paths.
