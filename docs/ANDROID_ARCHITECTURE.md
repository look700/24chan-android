# Android architecture decision record

Status: Active implementation baseline  
Last reviewed: 2026-12-26  
Application ID: app.chan24.android

## Platform and build
- Native Kotlin application with Jetpack Compose.
- Android Gradle Plugin 9.5.3, Gradle 9.6.0, JDK 17.
- Compile/target SDK 36; minimum SDK 26.
- Compose compiler plugin follows the Kotlin toolchain; Compose libraries are aligned with the Compose BOM.
- One Gradle app module initially. Package boundaries are enforced in source; module splitting is deferred until justified.

## Package boundaries
- domain: app-facing entities and repository contracts.
- data: remote API clients, parsing, repository implementations, and persistence adapters.
- presentation: Compose screens, immutable UI state, and ViewModels.
- platform: Android-specific storage, media, security, and background-work adapters as introduced.

## State and concurrency
- ViewModels expose immutable StateFlow UI state.
- Compose collects state with lifecycle awareness.
- Screen-scoped network work uses cancellable coroutines and stale-generation guards.
- Shared media requests are deduplicated and bounded; decoding happens off the main thread.
- Mutating operations must not be automatically replayed after ambiguous transport failures.
- Persistent user-owned data must be separated from disposable HTTP/media caches.
- Persistent stores validate imported or recovered data before using it; uncertain/corrupt user-owned data is retained for recovery rather than silently deleted.

## Network policy
- 2ch API origin is fixed to https://2ch.su.
- 4chan API origin is fixed to https://a.4cdn.org.
- Media origins are resolved independently through a strict service-specific allowlist.
- The API and media clients disable redirects and cookies unless a narrowly scoped feature explicitly requires them.
- Referer must only be sent to the corresponding trusted service hosts.
- No arbitrary server-provided URL is accepted without validation.
- Requests have bounded connect/read/call timeouts, response sizes, and retry policies.
- 4chan's official posting flow is isolated in an allowlisted WebView; its cookies and submission state are not treated as ordinary API-client state.

## Board identity and source parity
4chan board IDs are namespaced as `4:<board>` so that 2ch /b/ and 4chan /b/ remain separate records in bookmarks, history, filters, and navigation.

The board catalog can report partial success if one service is unavailable. A failure from one origin must not hide a successful result from the other.

## Current implementation boundary

Implemented vertical slices include:
- Board catalogs for both services, category grouping, search, source filtering, and persistent board organization.
- Thread catalogs with sorting, search, quick filters, saved searches, list/grid presentation, and combined catalogs.
- Thread parsing, cache-first reading, 2ch delta refresh, 4chan conditional refresh, and failure retention.
- Post cards with bounded HTML markup rendering, spoilers, metadata, in-thread search, quote navigation, reverse references, branch/replies navigation, and persisted read progress.
- Persistent libraries for board favorites/pins/recents, thread bookmarks/folders/history, content filters, combined catalogs, own posts, and saved searches.
- Validated media URL resolution, bounded memory/disk caching, gallery/viewer flows, saved media, and persistent offline thread archives.
- 2ch and 4chan posting entry points, CAPTCHA/session handling, durable drafts/attachments, and safeguards for ambiguous submission outcomes.
- Shared appearance/theme settings, navigation/settings controls, and versioned backup/restore for an allowlisted subset of non-sensitive data.

These are working implementation slices, not a claim of full iOS parity. The detailed status of partial and missing behaviors is maintained in `docs/FEATURE_PARITY.md` and `docs/IOS_SOURCE_INVENTORY.md`.

## Explicitly incomplete areas
- App lock, privacy cover/capture protection, and complete paranoia-mode enforcement.
- Full media playback/format parity, export/share workflows, and some gallery/viewer gestures.
- Remaining navigation, catalog, bookmark, collection, reply-tracking, and reading-preference parity.
- Full storage accounting, backup migrations/restore guarantees, translation, help, diagnostics, and release metadata.
- UI, accessibility, lifecycle, performance, and persistence-corruption test coverage.

## Verification
The GitHub Actions workflow runs unit tests, Android lint, and debug APK assembly on pushes to `main` and `feature/**`, and on pull requests targeting `main`. A successful workflow run is the build/test evidence; local device behavior still requires device validation.
