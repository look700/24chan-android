# Android architecture decision record

**Status:** Initial implementation baseline  
**Date:** 2026-12-25  
**Application ID:** `app.chan24.android`

## Platform and build
- Native Kotlin application with Jetpack Compose.
- Android Gradle Plugin 9.5.3, Gradle 9.6.0, JDK 17.
- Compile SDK 37; target SDK 36; minimum SDK 26.
- Compile SDK is intentionally newer than target SDK: current AndroidX Lifecycle and OkHttp artifacts require API 37 at compile time. Keeping target SDK at 36 avoids opting into API 37 runtime behavior before it is deliberately tested.
- Compose compiler plugin follows the Kotlin toolchain; Compose libraries are aligned with the Compose BOM.
- One Gradle app module initially. Package boundaries are enforced in source; module splitting is deferred until justified.

## Package boundaries
- `domain`: app-facing entities and repository contracts.
- `data`: remote API clients, parsing, repository implementations, and later persistence adapters.
- `presentation`: Compose screens, immutable UI state, and ViewModels.
- `platform`: Android-specific storage, media, security, and background-work adapters as introduced.

## State and concurrency
- ViewModels expose immutable StateFlow UI state.
- Compose collects state with lifecycle awareness.
- Network calls use cancellable coroutines; no unmanaged global scopes.
- GET requests may retry only on known transient failures.
- Mutating operations must not be automatically replayed after ambiguous transport failures.

## Network policy
- 2ch API origin is fixed to `https://2ch.su`.
- 4chan API origin is fixed to `https://a.4cdn.org`.
- The initial client disables redirects and cookies. Redirect behavior must be explicitly reviewed before any future change.
- Referer is set only to the corresponding service's public root for its own API host.
- No arbitrary URL is accepted by the API client.
- Requests have bounded connect/read/call timeouts and a bounded retry policy.

## Board identity and source parity
4chan board IDs are namespaced as `4:<board>` so that 2ch `/b/` and 4chan `/b/` remain separate records in bookmarks, history, filters, and navigation.

The board catalog can report partial success if one service is unavailable. A failure from one origin must not hide a successful result from the other.

## Current implementation boundary
The first vertical slice implements remote board catalogs and their searchable Compose presentation. Thread catalog and reader navigation are intentionally not represented as working features yet; they are the next data/presentation milestone.
