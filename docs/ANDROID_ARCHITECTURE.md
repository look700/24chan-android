# Android architecture decision record

**Status:** Proposed baseline  
**Date:** 2026-12-25  
**Scope:** 24chan Android, independent from 24chan iOS

## 1. Product and platform boundary

The iOS application is the behavioral reference. Android is a separate native application, not a Swift-to-Kotlin line-by-line translation. Preserve user-visible capabilities and important behavioral guarantees while using Android lifecycle, navigation, storage, media, and permission models.

The Android repository owns its own package namespace, build, CI, tests, release process, and persistence schema. No Android change may modify the iOS repository.

## 2. Initial application shape

Start with one Gradle application module and enforce package boundaries:

- `app`: application entry point, dependency composition, navigation, Compose UI.
- `core/network`: HTTP client configuration, host policy, headers, error normalization.
- `core/common`: dispatchers, clocks, IDs, logging abstractions, result types.
- `domain/model`: stable app-facing entities.
- `domain/repository`: repository contracts.
- `domain/usecase`: business operations and validation.
- `data/remote/twoch`: 2ch.su DTOs, serializers, API services.
- `data/remote/fourchan`: 4chan DTOs and API services.
- `data/local`: Room database, DataStore preferences, migrations.
- `data/repository`: repository implementations and cache policy.
- `feature/*`: feature-oriented presentation packages.
- `platform/media`, `platform/download`, `platform/security`: Android-specific adapters.

Do not create a separate Gradle module for every package at the outset. Split modules only when dependency boundaries and build performance justify it.

## 3. UI and state

- Kotlin and Jetpack Compose.
- Unidirectional data flow: immutable screen state, explicit user intents, and state updates owned by ViewModels.
- Collect state with lifecycle-aware Compose APIs.
- Keep composables focused on rendering and event forwarding; put business rules in use cases/domain code.
- Use Navigation Compose with typed or otherwise centrally defined destinations; avoid passing large mutable objects through navigation.
- Model loading, empty, content, and recoverable error states explicitly.
- Preserve scroll position and in-progress user input across expected configuration changes and navigation.

## 4. Concurrency

- Kotlin Coroutines and Flow.
- Structured concurrency; no unmanaged global scopes.
- Inject dispatchers and clocks where deterministic tests need them.
- Cancel obsolete searches/refreshes and protect against stale responses with request generations or equivalent ownership.
- UI state mutation stays on the main dispatcher; disk and blocking work stays off the main thread.
- Background downloads use WorkManager only when work must survive process death or app exit; foreground user-visible transfers should expose progress and cancellation.

## 5. Network and trust boundaries

- One centrally configured HTTP client per service policy, with explicit timeouts, redirect behavior, user agent, and header rules.
- HTTPS only for configured service origins. Never forward cookies, authorization, or Referer to an untrusted host after redirects.
- Treat API payloads as untrusted. Decode tolerant server fields at DTO boundaries, then map into strict domain models.
- Retry only operations known to be safe and idempotent. Do not automatically retry post submission after an ambiguous transport failure: the server may already have accepted it.
- Distinguish rejected submissions from uncertain submissions in the UI and domain result.
- Bound response sizes, attachment sizes, decompression, and concurrent media requests.
- Redact credentials, cookies, captcha answers, and post contents from logs.

## 6. Persistence and storage ownership

Use separate storage responsibilities:

- Room: structured user data and metadata (bookmarks, folders, history, read markers, hidden threads, offline archive index, download records).
- DataStore: small preferences and appearance/settings values.
- Cache: disposable HTTP/image/media cache with bounded size and eviction.
- Downloads: user-owned exported files, managed through Android storage APIs.
- Offline archives: persistent app-owned snapshots and media with explicit ownership/reference tracking.

Never treat a cache entry as an offline archive. Do not delete shared media until all retained archive references have been verified. If metadata is unreadable or ownership is uncertain, prefer retaining data over destructive cleanup.

Database changes require explicit, tested migrations. Backup/restore must validate schema version, paths, sizes, and content before writing.

## 7. Media and platform integration

- Coil for image loading and thumbnail presentation.
- AndroidX Media3 for supported audio/video playback; WebM support depends on codec/container support on the target device.
- Use content URIs and Android document/photo pickers rather than raw filesystem paths.
- Use Photo Picker / Storage Access Framework for user-selected media and exports.
- Use AndroidX Biometric for device authentication, while handling devices without enrolled biometrics.
- Apply privacy cover behavior when the app backgrounds where Android lifecycle/window APIs permit; document platform limitations rather than promising identical behavior to iOS.

Library choices are provisional until the dependency catalog and target SDK are reviewed together.

## 8. Testing strategy

- Unit tests for parsing, DTO mapping, sorting, filters, validation, retry policy, and state reducers.
- Repository tests with fake HTTP responses and an in-memory database.
- Migration tests from every released schema version.
- Compose UI tests for critical navigation and posting flows.
- Instrumentation tests for platform APIs that cannot be meaningfully tested on the JVM.
- Regression tests for known iOS invariants: safe posting semantics, conservative archive cleanup, bookmark/folder integrity, read tracking, and privacy preferences.

## 9. Delivery gates

A feature is not complete merely because its screen renders. It must include domain behavior, persistence where applicable, loading/error/empty states, accessibility semantics, cancellation/lifecycle handling, tests, and documentation. A release candidate requires a reproducible Release build and the relevant automated test suite.
