# 24chan for Android

Native Android client for 2ch.su and 4chan.

**Status: early development.** The native Kotlin/Jetpack Compose app now supports both board catalogs, thread catalogs, cache-first thread reading, post parsing/rendering, in-thread search, quote navigation, and safe image thumbnail loading with bounded caches. Unit tests, Android lint, and debug APK assembly pass in CI. The project is not yet release-ready.

The iOS application at [look700/24chan-ios](https://github.com/look700/24chan-ios) is the behavioral and feature reference, not a source-code template. Android is implemented independently using native platform APIs.

## Current implementation

- Kotlin and Jetpack Compose application shell.
- Separate domain, data, and presentation package boundaries.
- 2ch.su board catalog with the mobile API and legacy endpoint fallback.
- 4chan board catalog from the public API.
- Distinct namespaced 4chan board IDs (for example, `4:g`) to avoid collisions with 2ch.
- Search by board ID, title, and category; source filters for Dvach and 4chan.
- Persistent board favorites, pins, recent-board list, and optional hiding of 18+ boards/favorites from the general list.
- Thread bookmarks with folders, history, bookmark activity/unread counts, and persistent read/scroll progress.
- Explicit loading, empty, retry, and error states.
- Cancellable HTTP GET requests, strict HTTPS host allowlist, no cookies, no automatic redirects, bounded retries, and response-size limits.
- Parser and media URL security regression tests; Android CI for unit tests, lint, and debug APK assembly.
- Thread reader with 2ch/4chan parsing, incremental updates, cache-first loading, search, rich post markup, spoiler reveal, quote navigation, and read-position restoration.
- Validated media URL resolution plus bounded memory/disk thumbnail and original-image caching, in-flight request coalescing, downsampled decoding, and a fullscreen image viewer with zoom, pan, retry, and paging.
- Persistent offline thread archives with original-media storage, size estimate, per-file progress, pause/resume between files, cancellation, retries, interrupted-job recovery, safe shared-media cleanup, and offline reader fallback.
- Animated GIF rendering through Coil and video/audio playback through Media3 using the same validated, redirect-disabled OkHttp client as the media repository.
- Media library with saved originals, downloaded-thread media, actual original cache, archive management, type filters, search, sorting, and persistent media favorites.
- Detailed iOS-to-Android parity checklist covering browsing, organization, reading, media, downloads, posting, appearance, privacy, settings, and recovery.

## Planned product scope

- Thread catalog with sorting, search, list/grid presentation, previews, and media thumbnails.
- Thread reader with quote navigation, reply backlinks, refresh, search, and read tracking.
- Bookmarks and folders, activity indicators, history, hidden threads, and content filters.
- Animated GIF, video, audio, and WebM playback; a dedicated full media gallery and drag-to-dismiss viewer gestures.
- Archive export, granular storage dashboard, and additional offline-media recovery controls.
- 2ch.su thread/reply posting and 4chan posting flows, including CAPTCHA and drafts.
- Six appearance styles: Dvach Classic, 4chan Classic, Modern, AMOLED, Terminal, and Paper.
- Searchable settings, typography/media/navigation preferences, privacy controls, and backup/restore.

## Engineering principles

- Preserve user-visible behavior while adapting interaction patterns to Android.
- Never automatically replay a post submission after an ambiguous transport failure.
- Validate URLs, redirects, headers, filenames, archive paths, and imported backup data at trust boundaries.
- Keep disposable caches separate from user-owned downloads and persistent offline archives.
- Prefer preserving data over destructive cleanup when ownership cannot be verified.
- Cover parsing, sorting, filters, persistence migrations, posting, and recovery with automated tests.
- Keep Android changes isolated from the iOS repository.

## Build baseline

- Android Gradle Plugin 9.5.3
- Gradle 9.6.0
- JDK 17
- Compile/target SDK 36; minimum SDK 26
- Jetpack Compose BOM 2026.06.01

See [Android architecture](docs/ANDROID_ARCHITECTURE.md) and [the feature-parity checklist](docs/FEATURE_PARITY.md) for implementation boundaries and remaining work.
