# Contributing to Just Manga

Thanks for your interest in contributing to **Just Manga**!

## Project Philosophy & Scope

Just Manga is intentionally **minimalist and local-only**:
- **In scope**: Fast local comic/manga archive decoding, zero-latency reading UX, clean metadata parsing/scraping, stability, accessibility, and Android system integration.
- **Out of scope**: Online manga aggregation/piracy extensions, user accounts, cloud sync servers, social features, analytics/telemetry, or bloated settings menus.

Please open an issue before working on large feature changes so we can align on keeping the app lean.

## Development Setup

Prerequisites:
- OpenJDK 17
- Android SDK (API 36, Build-Tools 36.0.0)

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

## Verification Checklist for PRs

1. All JVM unit tests pass (`./gradlew :app:testDebugUnitTest`).
2. Keep UI & state management in pure Kotlin + Jetpack Compose (`app/src/main/java/com/de5des/justmanga/ui/`), data/storage/network in `data/`, and high-frequency decoding/rendering in `engine/`.
3. Preserve `NativeStateStore` storage schema compatibility and `app/DESIGN.md` (*Ink & Paper · Editorial Panel*) visual tokens.
4. Ensure `./gradlew :app:assembleRelease` passes with `lintVitalRelease` clean and zero warnings.
5. Never commit keystores, credentials, copyrighted manga samples, or absolute local machine paths.
