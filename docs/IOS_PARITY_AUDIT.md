# 24chan Android — iOS parity audit

Last checked: 2026-12-26  
Reference: `look700/24chan-ios` (`main`), with Android source checked at the audit base commit `82facb9`.

## Parity rule

The iOS application is the product specification. New Android features must be checked against the corresponding iOS implementation before design or coding. Android may use native Android architecture and controls, but must preserve the same user-visible purpose, settings, states, workflows, persistence rules, safety checks, and edge cases. Do not invent extra user-facing sections or move operational screens into Settings when iOS places them elsewhere.

## Settings inventory

| iOS area | Android status at audit base | Required parity work |
|---|---|---|
| Appearance and themes | Core theme engine and settings controls ported; per-screen visual parity still needs regression work | Verify all six palettes, typography, spacing, surfaces, contrast and classic full-bleed layouts across every screen. |
| Catalogs | Grid/list toggle, persisted 2–4 column count, image-thumbnail previews, bookmark/hide/collapse actions are now wired to the actual catalog | Verify classic/modern card spacing, visited markers, download actions and per-style thumbnail sizing on device. |
| Media and media library | Partial; thread-level controls are wired for text-only mode, feed hiding, image expansion, file extension/size, inline MP4, mute/speed, date/time, reactions and thumbnail appearance; media library now uses adaptive preview cards and dedicated settings | Complete reply-branch and gallery expansion behavior; verify every media type and setting on device. |
| Navigation and panels | Partial | Match system/custom bottom navigation choice, auto-hide of bottom and top bars, reselect-to-root behavior, tab order/visibility and nested sections. |
| Reading | Partial; density, top-bar auto-hide, 30-second catalog/post refresh, text-only mode and media hiding are now wired; slow-connection mode suspends automatic refresh | Verify scroll behavior and timing on device; add the remaining reading controls from iOS. |
| Content filters | Functional core ported: hidden words, board-scoped rules, regex rules with safety limits, post exceptions, hidden/collapsed threads and reset actions; wired to board catalogs, combined feed and thread reader | Verify behavior against all iOS filter edge cases; add per-rule editing and collapsed-thread parity in combined feeds. |
| Privacy and behavior | Partial; slow-connection mode suspends auto-refresh, limits request concurrency and increases API timeouts; history disable/cleanup, paranoia draft restrictions and global Compose animation suppression are wired | Verify all storage/cache/history/read-position paths under paranoia and test slow-network behavior on device. |
| App protection | Missing | Implement Android biometric/device-credential lock and secure app-switcher/capture behavior where Android permits; do not expose nonfunctional toggles. |
| Storage and cleanup | Partial | Offline archive manager exists. Port storage accounting, cache controls, read-mark reset and safe deletion semantics, retaining shared archive media. |
| Backup | Missing | Implement versioned export/import with migration and conflict/error handling; exclude site sessions and sensitive transient state just as iOS does. |
| Posting | Native 2ch and 4chan composers; 2ch has multiple named drafts, durable attachment bytes, restore/rename/delete, atomic storage and iOS-aligned 50-draft / 200 MiB limits; 4chan draft and per-board name storage now honor paranoia mode and clear empty values | Verify full composer lifecycle on device and validate all CAPTCHA/session/uncertain-submission edge cases. |
| Help and about | Missing/partial | Port FAQ, error log, licenses, build/version details and app disclaimer. |

## Media library placement and sections

The iOS media library has exactly three sections:
1. `Скачанные` — separately saved media copies.
2. `Скачанные треды` — media belonging to persistent offline thread archives.
3. `Кэш` — media with an actual local cached original, excluding thumbnails and archive-only files.

Offline thread archive management is a storage-management workflow, not a fourth media-library tab. Keep it in the storage area. Settings for media-library opening, visible sections, default sorting and card presentation belong in the dedicated media-library settings screen; media playback and thread/gallery behavior remain in the main media settings category.

The iOS index also deduplicates media by canonical URL and retains all source-thread relationships. Android currently indexes many items per source and has narrower cache discovery; this must be brought into parity. The Android cache index must not treat a thumbnail as an original.

## Posting parity

The Android app already has a native 2ch composer with emoji CAPTCHA/passcode flow, multipart posting, attachment validation, draft text fields and an uncertain-submission guard. It also opens the official 4chan site in an embedded WebView with file chooser, cookies, text draft restoration and a submission-review guard.

Remaining differences to close:
- The Android 2ch draft store now uses a no-backup private directory, atomic index and attachment writes, recovery of AtomicFile backup copies, safe orphan cleanup, multiple named drafts, attachment restore, per-draft 4-file / 40 MiB limits, and global 50-draft / 200 MiB limits. Corrupt metadata is retained rather than triggering destructive cleanup. Verify behavior through rotation, process death, low storage and corrupted-index scenarios on device.
- The 4chan composer now skips draft/name restoration in paranoia mode, removes stored draft and board-name values when privacy mode is active, and clears empty drafts/names instead of retaining stale values.
- The 4chan settings actions must affect only 4chan draft/name/session data and must not clear unrelated website data or remove submission-safety markers.
- Verify Android metadata stripping, 2ch CAPTCHA retry/error handling, pass-session status, 4chan file chooser, cookies, and manual confirmation against iOS behavior.
- Do not automatically retry an ambiguous POST. Preserve the review gate until the user checks the thread.

## Other observed implementation gaps

- Media library now uses an adaptive preview grid with configurable card size, file-name/source visibility and saved/cache/archive sections. Compare card proportions, preview loading and long-press/context actions with iOS on device.
- Media-library cached/downloaded items are currently scoped more narrowly than iOS (which indexes saved-library threads, archives, bookmarks, collections, history and open threads, with archive/cache sources separated).
- The Android fullscreen viewer has image zoom/paging and Media3 playback integration, but gesture parity, local saved-file viewer navigation, drag-to-dismiss and GIF animation need device verification.
- Thread reader still needs the iOS reverse-reference/reply-count and replies-sheet workflow, plus full contextual actions and media expansion behavior.
- The shared theme engine now exists and the catalog grid consumes media thumbnails, but catalog/library/navigation screens still need their card spacing, post surfaces, borders, typography, visited markers and full-bleed behavior brought onto the shared metrics.

## Work order

1. Preserve and verify the current green CI baseline.
2. Finish media-library placement/settings/rendering and offline archive UX parity.
3. Verify durable 2ch multi-draft attachment storage on device, then finish 4chan session/draft parity.
4. Port filters and reading controls with real behavior.
5. Implement shared themes and navigation/panel parity.
6. Implement security, backup, storage-management completeness, help/about and final cross-screen regression tests.

This audit is a working checklist, not a claim that the listed incomplete features have been implemented.


## Thread gallery and media viewer recheck — 2026-12-28
Reference: iOS `160ccac91f85fb07cd18bda5c07dc61ab8a2a3a6`.
- iOS `ThreadGalleryView.swift` presents a thumbnail-only grid/list, with no filename captions below each item. Selecting media presents the fullscreen viewer without treating the gallery as dismissed navigation.
- Android now uses bounded full-tile thumbnail rendering and consumes attachment poster URLs for video previews; the gallery remains composed beneath the viewer so swipe-down returns to it.
- Android fullscreen video player now occupies the available pager area, preserves portrait aspect ratio with fit scaling, and uses custom minimal controls instead of Media3's built-in controller.
- CI and manual device verification remain pending. Check video poster availability on both providers and confirm playback gestures/layout on a physical device.


## Build failure correction — 2026-12-28
- CI run `52290598465` caught one compile-time API mismatch: `PlayerView.setVideoTextureView()` was unavailable in the pinned Media3 version.
- Corrected in `57965075d20bab6aa93f167a45ab90398751511e` by removing that call and the now-unused `TextureView` import. The default PlayerView surface is retained; no controller or navigation behavior changed in this correction.
- Await a green CI run on the corrected branch head before treating this work as build-verified.


## Media Library paging and interface density — 2026-12-28
- Android's Media Library now opens a multi-item fullscreen pager: Saved uses the complete filtered Saved collection; Downloaded and Cache use all visible media from the selected source thread.
- Each page retains its source board/thread identity, so local-file resolution, save/share actions, and source-post navigation remain correct across mixed-board Saved items.
- The standalone Close text action has been removed from the fullscreen media viewer; swipe-down/system back dismisses the viewer without discarding the underlying gallery.
- Fast-scroll start/end arrows are transient and are now available across the major long lists. Shared dropdown menus, app typography and remaining screen titles have been brought onto a denser, centered layout.
- Verify on a physical device: cross-board Saved paging, same-thread Downloaded/Cache paging, video paging and playback, dismissal back to gallery, arrow placement around bottom navigation, and the compact menu layout in every theme.
