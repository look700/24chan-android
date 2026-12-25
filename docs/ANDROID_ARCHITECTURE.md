# Android architecture decision record

Status: Active implementation baseline
Date: 2026-12-25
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

## Network policy
- 2ch API origin is fixed to https://2ch.su.
- 4chan API origin is fixed to https://a.4cdn.org.
- Media origins are resolved independently through a strict service-specific allowlist.
- The API and media clients disable redirects and cookies unless a narrowly scoped feature explicitly requires them.
- Referer must only be sent to the corresponding trusted service hosts.
- No arbitrary server-provided URL is accepted without validation.
- Requests have bounded connect/read/call timeouts, response sizes, and retry policies.

## Board identity and source parity
4chan board IDs are namespaced as 4:<board> so that 2ch /b/ and 4chan /b/ remain separate records in bookmarks, history, filters, and navigation.

The board catalog can report partial success if one service is unavailable. A failure from one origin must not hide a successful result from the other.

## Current implementation boundary
Implemented vertical slices:
- Board catalogs for both services, category grouping, search, and source filtering.
- Thread catalogs with sorting, search, OP text/attachment metadata, and navigation.
- Thread parsing, cache-first reading, 2ch delta refresh, 4chan conditional refresh, and failure retention.
- Post cards with bounded HTML markup rendering, spoilers, metadata, in-thread search, quote navigation, and persisted read progress.
- Persistent user libraries for board favorites/pins/recents and thread bookmarks/folders/history.
- Validated remote image thumbnail resolution, bounded memory/disk cache, request coalescing, and downsampled decoding.

Not implemented yet: full user navigation/tabs, local organization stores, read tracking, reply backlinks, combined catalogs, full media viewer/playback, downloads/offline archives, posting, theme engine, searchable settings, privacy, and backup/restore. See docs/FEATURE_PARITY.md for the detailed source-of-truth checklist.
