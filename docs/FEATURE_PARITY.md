# Feature parity and porting checklist

This is a living checklist. Items are marked complete only after Android implementation and verification, not merely because the iOS reference has the feature.

## Reference audit

- [x] Confirm iOS product scope from README.
- [x] Confirm Android repository is initially empty and isolated.
- [x] Inspect primary API/model/posting/appearance/state/storage/privacy source files.
- [x] Inventory existing iOS unit-test areas.
- [ ] Complete endpoint-by-endpoint API contract inventory.
- [ ] Complete persistent-key/schema inventory and migration requirements.
- [ ] Complete screen/navigation and interaction inventory.
- [ ] Complete media format, download, and offline archive behavior inventory.
- [ ] Complete 2ch posting session/CAPTCHA protocol inventory.
- [ ] Complete 4chan API and posting/CAPTCHA protocol inventory.
- [ ] Review all security-sensitive network and file-handling paths.

## Android foundation

- [ ] Gradle wrapper, version catalog, Android app module.
- [ ] CI: debug/release compile, unit tests, lint, dependency verification.
- [ ] Kotlin/Compose application entry point and navigation shell.
- [ ] Dependency composition and dispatcher providers.
- [ ] Centralized logging with secret/content redaction.
- [ ] Baseline accessibility, localization, and edge-to-edge behavior.

## Read-only browsing

- [ ] Board catalog, categories, search, favorites, 18+ filtering.
- [ ] Thread catalog, sorting, search, list/grid, post/media previews.
- [ ] Thread loading, refresh, pagination/update semantics.
- [ ] Post rendering, HTML/text parsing, quote links and backlinks.
- [ ] In-thread search and read markers.
- [ ] 4chan read API support.

## Local organization and filtering

- [ ] Bookmarks and folders.
- [ ] New-reply/activity tracking.
- [ ] History.
- [ ] Hidden threads.
- [ ] Word and author-based content filters.
- [ ] Saved searches and quick filters where present in the reference.
- [ ] Persistence migrations and data-integrity tests.

## Media, downloads, and offline

- [ ] Image viewer, zoom, gallery navigation.
- [ ] GIF playback.
- [ ] Video/audio playback and lifecycle-safe controls.
- [ ] WebM capability detection and graceful fallback.
- [ ] Thumbnail and media cache limits/eviction.
- [ ] User-initiated downloads and export.
- [ ] Offline thread snapshots and shared-media ownership.
- [ ] Interrupted download recovery, cancellation, and storage accounting.
- [ ] Storage management UI.

## Posting

- [ ] 2ch session and challenge lifecycle.
- [ ] CAPTCHA image/keyboard/answer flow.
- [ ] Drafts and attachment selection/validation.
- [ ] Thread creation and replies, including sage/op mark where supported.
- [ ] Safe submission result model: rejected vs accepted vs uncertain.
- [ ] My-post tracking and reply tracking.
- [ ] 4chan read/post flow and board-specific constraints.
- [ ] 4chan CAPTCHA/session handling and draft recovery.

## Appearance, settings, and privacy

- [ ] Dvach Classic theme.
- [ ] 4chan Classic theme.
- [ ] Modern theme.
- [ ] AMOLED/Midnight theme.
- [ ] Terminal/Retro theme.
- [ ] Paper/Editorial theme.
- [ ] Font family, density, typography, media and navigation preferences.
- [ ] Settings search.
- [ ] Biometric/app lock.
- [ ] Background privacy cover and capture behavior where supported.
- [ ] Backup/restore with validation and versioning.

## Release quality

- [ ] Full automated test suite.
- [ ] Release build and CI artifact.
- [ ] Performance: large threads, image lists, scrolling, memory and playback.
- [ ] Network failure, offline, timeout, cancellation, and process-death scenarios.
- [ ] Accessibility and large-font review.
- [ ] Privacy/security review and dependency/license review.
- [ ] Documentation and known limitations.
