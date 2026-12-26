# 24chan for Android

Native Android client for 2ch.su and 4chan, implemented independently with Kotlin and Jetpack Compose.

**Status: active development; not release-ready.** The current working branch is `feature/thread-reader-foundation`. Its latest verified CI run executes unit tests, Android lint, debug APK assembly, and artifact upload successfully.

The iOS application at [look700/24chan-ios](https://github.com/look700/24chan-ios) is the behavioral and feature reference. Android may use native platform APIs and interaction patterns, but must preserve the same product scope, user-visible behavior, settings, states, workflows, persistence rules, and safety constraints. Do not introduce user-facing features or sections that do not exist in iOS.

## Current implementation

- Native Kotlin / Jetpack Compose app shell with six primary destinations and configurable tab visibility/order.
- Separate domain, data, and presentation boundaries; screen-scoped ViewModels and cancellable network work.
- 2ch.su and 4chan board catalogs, category grouping, search, source filtering, adult-board visibility controls, persistent favorites, pins, recents, and combined catalogs.
- Thread catalogs with sorting, search, saved searches, quick filters, list/grid presentation, media previews, visited state, and refresh.
- Thread reader for both services with cache-first loading, incremental/conditional refresh, rich post parsing, spoiler reveal, search, quote navigation, reverse references, reply counts, branch/replies sheet, and read/scroll progress.
- Persistent bookmarks, folders, history, board organization, filters, combined catalogs, own-post tracking, and saved catalog searches.
- Content filters for hidden words and structured board-scoped rules, including bounded regular expressions and post exceptions.
- Validated media URL resolution, bounded thumbnail/original caching, request coalescing, fullscreen image viewing, and a thread media gallery.
- Saved-media library, offline thread archives, download queue controls, interrupted-download recovery, and safe shared-media cleanup.
- 2ch posting flow with CAPTCHA/passcode support, named drafts, durable attachment storage, and ambiguous-submission protection; 4chan uses its official form in an allowlisted WebView with draft persistence and submission review safeguards.
- Six appearance styles (Dvach Classic, 4chan Classic, Modern, AMOLED, Terminal, Paper) with shared theme settings; screen-by-screen visual parity remains in progress.
- Searchable settings, media-library settings, privacy/network controls, and versioned JSON backup/restore for an allowlisted set of non-sensitive app data.

A feature is not considered complete merely because a control is visible. Its behavior, persistence, lifecycle handling, error states, and relevant tests must match the iOS reference.

## Known gaps

- App lock, privacy cover on backgrounding, and capture/recording protection where Android permits it.
- Complete paranoia-mode behavior across history, read marks, caches, playback state, and all persistence paths.
- Full media parity: GIF animation, inline video/audio controls and lifecycle behavior, broader format support (including VLC-class formats), complete export/share flows, and remaining gallery/viewer gestures.
- Remaining catalog, navigation, bookmark, collection, own-post/reply, and thread-reader parity details documented in the checklist.
- Complete storage accounting and cleanup controls, plus robust backup migration/restore integration and iOS thread collections.
- Translation, FAQ/help, local diagnostics/error log, complete About/build information, launcher icon, and release preparation.
- UI/accessibility/performance/lifecycle tests, dependency/license review, release signing, and reproducible Gradle wrapper verification.

## Engineering principles

- Preserve iOS product behavior; adapt only implementation details required by Android.
- Never automatically replay a post submission after an ambiguous transport failure.
- Validate URLs, redirects, headers, filenames, archive paths, and imported backup data at trust boundaries.
- Keep disposable caches separate from user-owned downloads and persistent offline archives.
- Prefer preserving user data over destructive cleanup when ownership or integrity cannot be verified.
- Keep Android changes isolated from the iOS repository.
- Batch related changes, run the focused tests, lint, and debug APK build, and report only verified results.

## Build baseline

- Android Gradle Plugin 9.5.3
- Gradle 9.6.0
- JDK 17
- Compile/target SDK 36; minimum SDK 26
- Jetpack Compose BOM 2026.06.01

CI currently runs `gradle :app:testDebugUnitTest`, `gradle :app:lintDebug`, and `gradle :app:assembleDebug`, then uploads a short-lived debug APK artifact.

See [Android architecture](docs/ANDROID_ARCHITECTURE.md), [the feature-parity checklist](docs/FEATURE_PARITY.md), and [the full iOS source inventory](docs/IOS_SOURCE_INVENTORY.md) for detailed status and remaining work.
