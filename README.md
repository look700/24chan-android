# 24chan for Android

Native Android client for 2ch.su and 4chan.

> **Status: initial development.** This repository is being built from scratch. The iOS app in [look700/24chan-ios](https://github.com/look700/24chan-ios) is the functional reference, not a source-code template. Android implementation will use native Kotlin and Jetpack Compose APIs and will not share runtime code with the iOS app.

## Product goals

Preserve the breadth and behavior of the iOS client while adapting interaction patterns to Android:

- Board directory, categories, search, favorites, and 18+ filtering.
- Thread catalog with sorting, search, list/grid presentation, previews, and media thumbnails.
- Thread reader with quote navigation, reply backlinks, refresh, search, and read tracking.
- Bookmarks and folders, activity indicators, history, hidden threads, and content filters.
- Image, GIF, video, audio, and WebM viewing with zoom and gallery navigation.
- Downloads, exports, persistent offline archives, and storage management.
- 2ch.su thread/reply posting and 4chan reading/posting flows, including CAPTCHA and drafts.
- Six appearance styles: Dvach Classic, 4chan Classic, Modern, AMOLED, Terminal, and Paper.
- Searchable settings, typography/media/navigation preferences, privacy controls, and backup/restore.

## Engineering principles

- Kotlin-first, Android-native architecture; Jetpack Compose for UI.
- Unidirectional data flow, lifecycle-aware state collection, and structured concurrency.
- Explicit separation of UI, domain rules, data sources, persistence, and platform integrations.
- Network requests must have explicit retry semantics. Never automatically replay a post submission when acceptance is uncertain.
- Validate URLs, redirects, headers, filenames, archive paths, and imported backup data at trust boundaries.
- Keep temporary caches separate from user-owned downloads and persistent offline archives.
- Make destructive cleanup conservative: if ownership or references cannot be verified, preserve data.
- Build testable pure domain logic and cover parsing, sorting, filters, persistence migrations, posting, and recovery with automated tests.
- Keep Android changes isolated from the iOS repository.

## Planned architecture

The initial implementation is expected to use a single application module with clear package boundaries. Module splitting will be based on measured build complexity and stable dependency boundaries rather than introduced prematurely.

- **app / presentation** — Compose screens, navigation, UI state, and Android lifecycle integration.
- **domain** — entities, use cases, validation, sorting, filtering, and repository contracts.
- **data** — 2ch/4chan API clients, DTO mapping, repositories, cache and persistence implementations.
- **core** — shared networking policy, dispatchers, error mapping, logging, and reusable primitives.
- **platform** — media playback, document/photo export, biometric authentication, and background downloads.

The exact dependency set and Android minimum SDK will be fixed in the architecture decision record after checking the current Android toolchain and platform requirements.

## Development sequence

1. Audit the iOS reference: API contracts, models, state stores, persistence, security rules, posting flows, media, and tests.
2. Record Android architecture decisions and a feature-parity checklist.
3. Establish a reproducible Gradle/CI build and a minimal launchable Compose app.
4. Implement and test the network/data foundation and board/thread read flows.
5. Add reader interactions, local collections, media, downloads, and offline behavior.
6. Add posting for 2ch and 4chan, including robust CAPTCHA/session handling.
7. Add appearance, settings, privacy, backup/restore, accessibility, and performance hardening.
8. Run full verification and close parity gaps before calling the app release-ready.

## Reference

- iOS product and behavior reference: https://github.com/look700/24chan-ios
- 2ch.su API origin: https://2ch.su
- 4chan API documentation: https://github.com/4chan/4chan-API

## Current state

The Android repository started empty. No application code, build configuration, or tests are present yet.