# Feature parity and porting checklist

Items are complete only after Android implementation and verification.

## Repository and foundation
- [x] Inspect primary iOS API, models, posting, appearance, state, storage, and privacy files.
- [x] Inventory 63 iOS source files and 29 test files.
- [x] Create native Kotlin/Compose Gradle project skeleton.
- [x] Establish domain/data/presentation package boundaries.
- [x] Add cancellable HTTP GET client with bounded retry policy and strict service-host allowlist.
- [x] Add 2ch.su and 4chan board catalog parsing.
- [x] Namespace 4chan board identifiers to prevent collisions with 2ch.
- [x] Add searchable/filterable board catalog screen and loading/error/empty states.
- [x] Add board parser regression tests.
- [x] Add CI for unit tests, lint, and debug APK assembly.
- [ ] Run CI and fix build/test/lint failures.
- [ ] Add Gradle wrapper scripts and wrapper JAR; verify wrapper reproducibility.

## Read-only browsing
- [x] Board catalog for 2ch.su.
- [x] Board catalog for 4chan.
- [x] Search and source filters in board catalog.
- [ ] Thread catalog, sorting, search, list/grid, post/media previews.
- [ ] Thread loading, refresh, incremental updates, and caching.
- [ ] Post rendering, HTML parsing, quote links and backlinks.
- [ ] In-thread search and read markers.

## Local organization and filtering
- [ ] Bookmarks and folders.
- [ ] New-reply/activity tracking.
- [ ] History and hidden threads.
- [ ] Word and author-based content filters.
- [ ] Saved searches and quick filters.
- [ ] Persistence schema, migrations, and integrity tests.

## Media, downloads, and offline
- [ ] Image viewer, zoom, gallery navigation.
- [ ] GIF playback.
- [ ] Video/audio playback and lifecycle-safe controls.
- [ ] WebM capability detection and graceful fallback.
- [ ] Media cache limits and eviction.
- [ ] User-initiated downloads and export.
- [ ] Offline thread snapshots and shared-media ownership.
- [ ] Interrupted download recovery, cancellation, and storage accounting.

## Posting
- [ ] 2ch session and challenge lifecycle.
- [ ] CAPTCHA image/keyboard/answer flow.
- [ ] Drafts and attachment validation.
- [ ] Thread creation and replies.
- [ ] Safe submission result model: rejected vs accepted vs uncertain.
- [ ] My-post and reply tracking.
- [ ] 4chan read/post flow and board-specific constraints.

## Appearance, settings, and privacy
- [ ] Dvach Classic, 4chan Classic, Modern, AMOLED, Terminal, Paper.
- [ ] Font family, density, typography, media and navigation preferences.
- [ ] Searchable settings.
- [ ] Biometric/app lock.
- [ ] Background privacy cover and capture behavior where supported.
- [ ] Backup/restore with validation and versioning.

## Release quality
- [ ] Full automated test suite.
- [ ] Release build and CI artifact.
- [ ] Performance, accessibility, large-font, and lifecycle review.
- [ ] Network failure, offline, timeout, cancellation, and process-death scenarios.
- [ ] Privacy/security and dependency/license review.
- [ ] Documentation and known limitations.
