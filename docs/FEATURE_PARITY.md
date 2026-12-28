# iOS → Android feature-parity checklist

The iOS application is the behavioral reference. This checklist is based on actual iOS screens, stores, services, models, and tests—not only the short README feature list. A feature is complete only when its Android behavior, persistence, lifecycle handling, and relevant tests are implemented.

Status: [x] implemented in Android; [~] partial; [ ] not implemented. This is a parity audit, not a feature marketing list: a visible control is not complete unless its real behavior and lifecycle match iOS.

## Audit correction — 2026-12-26
- iOS source of truth was rechecked directly: `MediaLibrarySection` has exactly three sections (`Скачанные`, `Скачанные треды`, `Кэш`). Offline archive management is a separate screen, not a fourth media tab.
- Android now exposes archive management from Settings → Storage as a separate screen; Settings remains a control/navigation surface, not a content list.
- Android posting is newly connected to the thread/catalog entry points. 2ch uses the native API/CAPTCHA/passcode path; 4chan uses the site form in an allowlisted WebView. Both still need live-device/server verification and several iOS parity details remain open.
- The full iOS Sources inventory has been mapped to Android implementations in docs/IOS_SOURCE_INVENTORY.md; entries marked partial/missing remain active work.
- Android catalog now includes persistent saved searches, all/unread/with-media quick filters, reverse sorting and visited markers.
- Thread reader now builds reverse-reference lookup, opens a branch/replies sheet, prevents cyclic branch-stack growth, and searches exact post numbers / >>references / #references.
- All 63 iOS Sources files, all 28 iOS test files, and the remaining project/config/resource files have been mapped in docs/IOS_SOURCE_INVENTORY.md.
- Keep comparing each Android screen against the corresponding iOS view, model, store, service, and settings before declaring parity.

## 1. Foundation, networking, and resilience
- [x] Native Kotlin / Jetpack Compose application shell and package boundaries.
- [x] 2ch and 4chan source identity namespacing (4:<board>).
- [x] Board and thread catalog API clients and parsers.
- [x] Thread API clients for 2ch and 4chan.
- [x] 2ch incremental post updates and full-refresh interval.
- [x] 4chan conditional requests, Last-Modified, and 304 handling.
- [x] Cache-first thread display and preservation of old posts after network errors.
- [x] Cancellable screen-scoped thread loading and stale-result guards.
- [x] Strict API host allowlists, HTTPS-only URLs, bounded response sizes and retries.
- [x] Parser regression tests for board, catalog, thread, metadata, references, and markup.
- [x] CI workflow for unit tests, Android lint, and debug APK assembly.
- [x] Verify media thumbnail loading, bounded decode, request coalescing, and CI after correcting the missing withContext import.
- [ ] Add Gradle wrapper scripts/JAR and verify wrapper reproducibility.
- [ ] Persistent database schema, migrations, backup-safe serialization, and integrity tests.
- [ ] Full process-death, lifecycle, cancellation, offline, timeout, and corrupted-cache test coverage.

## 2. Board catalog and navigation
- [x] 2ch board list and fallback catalog.
- [x] 4chan board list.
- [x] Group boards by category.
- [x] Search boards by ID, title, and category.
- [x] Switch source / show all sources.
- [x] Mark 18+ boards in the list.
- [ ] First-launch age choice and persistent adult-content visibility preference.
- [x] Hide 18+ boards.
- [ ] First-launch age choice and persistent adult-content visibility preference.
- [x] Favorite boards with persistent toggle state and a dedicated section in the board catalog.
- [x] Pinned boards with persistent ordering and a dedicated section in the board catalog.
- [x] Recent boards with a 12-item cap and clear action.
- [x] Hide 18+ boards toggle.
- [x] Hide favorites from the general category list.
- [~] Favorite-board groups, create/rename/delete, and assign boards; group reordering remains.
- [x] Pinned boards, independent of favorites.
- [x] Recent boards and clear-recent action.
- [x] Hide favorite boards from the general list.
- [x] Configurable visibility for recent/pinned sections; drag reordering remains.
- [ ] Drag-reorder pinned boards in the UI.
- [~] Six root tabs: Boards, Favorites, Media, Bookmarks, History, Settings; Favorites groups/catalog and populated media library remain.
- [~] Reorder/hide tabs, auto-hide bottom bar in reader, reselect-tab-to-root, and persist settings; Android uses one native Material bottom bar rather than iOS system/custom variants.
- [~] Saveable state of visited tab roots, board catalogs, readers and settings survives tab switches and Activity recreation; independent nested back stacks per tab remain incomplete.

## 3. Thread catalogs
- [x] Load catalogs for both services.
- [x] Sort by bump, newest, replies, files, and views.
- [x] Search catalog by thread text/subject/number.
- [x] Show OP subject/comment, attachment names, post/file/view counts.
- [~] List and grid layouts with configurable 2–4 column count; exact card metrics and per-board restoration remain.
- [~] Media thumbnails in grid cards are wired through the validated media repository; catalog-specific thumbnail sizing and full card parity remain.
- [x] Quick filters: all, unread/unvisited, with media; selected filter is persisted.
- [x] Sort direction toggle and persisted reverse-order preference; all sort modes are present.
- [x] Mark visited threads and visually distinguish them in list/grid; based on persistent read tracking.
- [ ] Collapse a thread without hiding it permanently.
- [ ] Hide/unhide a thread and filter exceptions.
- [ ] Hide words and apply structured content-filter rules in catalog.
- [~] Save, reuse and delete searches with a persistent 50-entry store and tests; rename/edit search metadata remains.
- [~] 30-second auto-refresh and slow-connection suspension exist; verify active-tab/lifecycle behavior and persisted per-board state.
- [ ] Per-board catalog preferences and restore last position.
- [x] Create and manage custom combined catalogs from selected 2ch/4chan boards.
- [x] Combined feed: bounded parallel loading, partial failures, offline-cache indication, sorting, and search.
- [~] Bookmark, hide, collapse and create-thread actions work; catalog-level offline download and share/open-in-browser actions remain.

## 4. Thread reading and post interactions
- [x] Parse 2ch and 4chan posts and media metadata.
- [x] Preserve source HTML and render common markup, quotes, links, line breaks, and spoilers.
- [x] Display author, trip, timestamp, subject, poster ID, country, capcode, and attachment metadata.
- [x] Search within a thread by number, author, text, and filename.
- [x] Navigate to referenced posts (>>number) within the current result set.
- [x] Refresh thread and retain visible content on request failure.
- [x] Read tracking: last-read post, visit state, and incremental progress from the last visible post.
- [x] Restore last saved scroll position when reopening a thread.
- [~] Restore last saved scroll position and jump to last-read/last-post are implemented; first-unread navigation and broader regression coverage remain.
- [x] Search match navigation (previous/next) and match counter.
- [~] Reply backlinks, reply counts, and navigation to quoted posts are implemented through a reverse-reference index and branch sheet; full UI/gesture parity and edge-case regression remain.
- [~] Branch/replies view and cycle-safe navigation are implemented; nested quote context and unavailable-reference detail remain.
- [x] Toggle visibility of posts excluded by content filters without deleting their state.
- [ ] Post likes/dislikes and board-specific reaction support.
- [~] Author IDs, tripcodes, capcodes and country/board flags are shown; country flags use emoji and 4chan flag images/user icons remain.
- [~] 4chan translation action opens Google Translate; native/system translation and in-app translated text presentation remain.
- [~] Selectable/copyable post text and copy post link are being ported; share link and open in browser remain.
- [~] Reply/quote, copy, copy-link and unhide actions are being ported to the post menu; bookmark, hide, author-filter shortcuts and full media actions remain.
- [~] Thread-level actions: bookmark, download/offline, gallery and add-to-collection work; share/hide shortcuts remain.
- [ ] Auto-refresh posts with configurable interval and slow-connection suspension.
- [ ] Scroll-aware top bar behavior and configurable post density.
- [x] Hide media in reading while keeping the thread gallery available.
- [ ] Persist reading preferences and per-thread scroll state.

## 5. Bookmarks, folders, collections, and activity
- [x] Bookmark/unbookmark threads from catalog rows and the thread reader, separate from history.
- [x] Create, rename and delete bookmark folders; assign/unassign, filter, validate names and repair orphaned assignments.
- [x] Assign/move multiple bookmarks to folders and support unfiled items.
- [x] Bulk selection, delete, clear, and folder operations.
- [x] Track last activity, last post number, last checked time, and unread reply count for bookmarked threads.
- [ ] Refresh bookmark activity with throttling and slow-connection support.
- [x] Sort bookmarks by recently added, unread replies, and latest activity.
- [x] Independent thread collections with persistent create/rename/delete, detail/search, open/remove, add from reader and bookmark picker; independent of bookmark folders.
- [x] Add multiple bookmarks to a collection from bookmark selection; deduplicate collection members and remove individual members.
- [x] Search bookmarks by board, title, and thread number.
- [ ] Migrate legacy favorites into bookmarks without duplicates.
- [ ] Validate and repair folder assignments and collection references.

## 6. History, own posts, and replies
- [x] Thread history with timestamps and search, individual removal, and clear action.
- [x] Disable history, clear accumulated history, hide the History tab, and stop recording new visits.
- [~] Track successfully submitted 2ch posts and discover replies from loaded thread references; 4chan post-number tracking and background discovery remain.
- [ ] Detect replies quoting user's posts.
- [x] Own-posts and replies screens with board/thread/post search.
- [x] Open the exact own post or reply number from the tracking screens.
- [~] Remove individual own-post/reply tracking entries; copy/share links remain.
- [x] Clear own-post and reply tracking independently.

## 7. Filters and saved searches
- [x] Simple hidden-word list with add/remove and catalog/thread integration.
- [x] Structured rules for thread text, post text, author, media name, and media type.
- [x] Plain substring and bounded safe regular-expression matching.
- [x] Per-board rule scope and enable/disable state.
- [x] Per-post exceptions to filters.
- [x] Filter authors by name, trip, poster ID, country, flag, and capcode.
- [x] Filter media by filename/path and type.
- [~] Thread hide/collapse are separate; structured post filters and show/hide filtered posts are present, while manual per-post hide parity remains.
- [x] Restore hidden threads and expand collapsed threads in bulk from filter settings.
- [x] Saved catalog searches with board scope, persistent storage, deduplication and 50-item limit.
- [x] Catalog quick filters and saved-search management.

## 8. Media viewing and playback
- [x] Validate 2ch/4chan media URLs against service hosts and board path.
- [x] Download image thumbnails with bounded response size.
- [x] Bounded in-memory and disk thumbnail cache.
- [x] Coalesce concurrent thumbnail requests.
- [x] Downsample thumbnails before bitmap decoding.
- [ ] Full-resolution image loading and disk/memory cache coordination.
- [~] Image viewer with full-size bounded loading, zoom, pan, horizontal paging, and retry; drag-to-dismiss, gesture arbitration, and detailed lifecycle handling remain.
- [~] Thread gallery has grid/list expansion, image/GIF/video/audio/other filters, selection, internal-media-library save and Android MediaStore export; media-only navigation and full share/Files export remain.
- [ ] GIF animation.
- [ ] Inline MP4/MOV playback option.
- [ ] Native video controls: play/pause, seek, mute, speed, buffering, retry, playback position.
- [ ] WebM and other VLC-class formats with capability detection and graceful fallback.
- [ ] Audio playback and media-session/lifecycle handling.
- [~] Per-media long-video playback position is saved outside paranoia mode; persistence of user-changed mute/speed settings remains.
- [~] Inline thumbnails, branch post media and independent gallery expansion are wired; compare all per-surface size/blur settings.
- [x] Toggle media visibility without disabling gallery.
- [ ] Show/hide filename extension and file size.
- [~] Google/Yandex reverse-image search, share and save actions are available in the media viewer; external Files/Photos edge cases remain.
- [~] Media library has exactly three iOS sections: «Скачанные», «Скачанные треды», «Кэш». Archive management is a separate screen from Settings → Storage, not a media tab; saved-media viewer/card parity remains incomplete.
- [~] Search, type filters, favorites, and basic sorting/source information exist; iOS card grid, board filter, section visibility/default/last-section preferences, filename/source toggles, and grid sizing remain.
- [x] Saved media records, source origins, save from posts, and missing-file reconciliation.
- [~] Save supported images, GIFs, videos and audio to Android MediaStore; share sheet and user-selected Files export remain.

## 9. Downloads and offline archives
- [x] User-initiated thread download with size estimate, confirmation, and preparation errors.
- [~] Persistent thread snapshots plus original media downloads; optional thumbnail archive and full byte-level progress parity remain.
- [x] Separate temporary HTTP/media caches from user-owned offline archives.
- [~] Reader falls back to persistent archive snapshots when the regular thread cache is absent; offline gallery and offline original-media parity remain.
- [~] Download queue with per-thread progress, pause, resume, cancel, retry, and current-file status; lifecycle behavior still needs device testing.
- [~] Persist recovery records; interrupted jobs are restored as retryable rather than silently resumed. Automatic recovery/repair parity remains.
- [ ] Validate filenames, paths, MIME types, sizes, redirects, and content ownership.
- [~] Reconcile missing thread files and detect missing archived media; deeper corruption repair remains.
- [x] Shared-media ownership manifests; remove media only when no retained archive references it.
- [x] Safe orphan cleanup preserves media if any retained archive manifest cannot be read.
- [x] Filter offline archives by board and search.
- [x] Multi-select archive deletion and cross-category storage accounting are present; disposable cache buckets can be cleared independently while archives and saved media remain protected.
- [ ] Export archive/media to Files, Photos, and Android share targets.
- [x] Archive list shows stored size and supports individual/all archive removal; Settings → Storage shows all cache/archive/media buckets and device free space.
- [ ] Paranoia-mode policy for local persistence and cleanup.

## 10. Posting, sessions, and drafts
- [~] 2ch posting API, persisted cookie session, passcode login, CAPTCHA and SHA-512 challenge; more protocol regression coverage remains.
- [~] CAPTCHA image/keyboard loading, emoji selection, and multi-step challenge handling; explicit manual refresh remains.
- [~] New-thread and reply entry points are connected for 2ch and 4chan; live submission, error, and confirmation behavior still needs device/server verification.
- [~] Default names, subject, sage, and OP mark options are implemented; full board-specific option parity remains.
- [x] Multiple named 2ch drafts per board/thread with autosave, attachment byte persistence, restore, rename/delete, atomic storage, 50-draft / 200 MiB limits and delete-all controls.
- [x] 4chan WebView draft persistence and board-specific default names.
- [~] 4chan WebView cookies persist and can be cleared; local cookie presence is checked, but this does not prove a valid 4chan Pass session.
- [~] Official 4chan form runs in an allowlisted WebView with CAPTCHA and site-native validation; native Compose form remains.
- [x] Attachment picker for images, GIF, video, and audio.
- [x] Attachment limits: maximum 4 files and 40 MiB total (subject to live server constraints).
- [~] JPEG/PNG attachments are re-encoded with bounded dimensions when metadata stripping is enabled; exact iOS size/quality policy and format parity remain.
- [~] JPEG/PNG metadata is stripped when enabled; GIF/video metadata is not rewritten.
- [x] Generate privacy-safe attachment names and validate MIME/extension.
- [~] 2ch POST is never automatically replayed after an ambiguous transport failure; 4chan WebView persists uncertain submissions, parses redirect confirmation, and blocks repeat POST until review (live-device validation remains).
- [~] 2ch distinguishes rejected, accepted, and uncertain results; 4chan now has a redirect parser plus a review gate for ambiguous outcomes, pending live-device validation.
- [~] Track 2ch and 4chan posts after confirmed submission; ambiguous 4chan outcomes require manual post-number confirmation.
- [~] Persist own posts and discover replies while opening their threads; continuous background refresh remains.

## 11. Appearance, themes, and reading preferences
- [~] Dvach Classic palette and typography are implemented in the shared theme engine; exact screen-by-screen visual parity remains.
- [~] 4chan Classic / Yotsuba palette and typography are implemented; exact screen-by-screen visual parity remains.
- [~] Modern theme is implemented; exact screen-by-screen visual parity remains.
- [~] AMOLED / Midnight theme is implemented; exact screen-by-screen visual parity remains.
- [~] Terminal / Retro theme is implemented; exact screen-by-screen visual parity remains.
- [~] Paper / Editorial theme is implemented; exact screen-by-screen visual parity remains.
- [~] Per-theme system/light/dark color scheme is wired; verify each palette and contrast on device.
- [~] Per-theme font family and layout density are wired; remaining metrics need visual regression.
- [~] Global font size, post text size, metadata size, and light-font option are wired; verify all surfaces.
- [x] Relative/absolute time and date format preferences are wired in reader.
- [~] Thumbnail size and spoiler/thumbnail blur are wired; catalog/gallery parity remains.
- [x] Reactions visibility preference is wired where source metadata is available.
- [ ] Post spacing, card padding, thread spacing, and density presets.
- [ ] Respect system dynamic color only where it does not break explicit theme fidelity.

## 12. Settings, tabs, help, and diagnostics
- [~] Searchable settings menu with all iOS categories and navigation preferences; many category-specific controls and behaviors remain.
- [ ] Catalog settings: grid, columns, sort, quick filters, auto-refresh.
- [ ] Reading settings: density, hide media, auto-refresh, top-bar behavior.
- [ ] Media settings: inline playback, default mute/speed, expansion, metadata display.
- [ ] Slow-connection mode and request/refresh policy.
- [ ] Animation and tab-navigation preferences.
- [ ] Reorder/hide tabs, tab bar appearance, auto-hide, reselect-to-root.
- [x] Separate downloaded-thread management and media-library navigation plus category-level storage accounting, free-space display, and selective disposable-cache cleanup are available.
- [x] FAQ/help screens.
- [x] Local error log with copyable diagnostics report; privacy mode suppresses logging.
- [x] About/version/build information.

## 13. Privacy, security, and backup
- [x] Biometric/device-credential app lock with relock on background return.
- [~] Recents snapshot hiding is independent on Android 13+; Android 12 and older require FLAG_SECURE as a compatibility fallback.
- [x] Capture/recording privacy shield uses FLAG_SECURE when enabled.
- [~] Paranoia mode suppresses new history/read/scroll writes, event logs and playback memory, and clears regenerable disk caches; verify cleanup and lifecycle behavior on device.
- [~] History can be disabled and local history cleared; verify all navigation and backup-restore paths.
- [ ] Strip EXIF and other supported image metadata before upload.
- [ ] Secure handling and explicit clearing of 4chan session credentials.
- [~] Backup import enforces a 10 MiB size cap, app/schema version, store/key allowlist, value count and type validation; collections now reload after restore, while schema migrations and rollback-failure tests remain.
- [x] Versioned Android JSON backup/restore covers settings, favorite boards, bookmarks/folders, history/read marks, filters, combined catalogs, saved searches, own posts, and independent thread collections.
- [x] Exclude credentials, passcodes, cookies/session data, drafts, saved-media files, offline archives and transient caches from backup.
- [ ] Restore with migrations and no destructive partial import.

## 14. Quality and release
- [~] Parser/reducer/filter/media URL/offline manager/posting policy tests exist; parity with the 28 iOS test files remains incomplete. 
- [ ] Repository tests with fake HTTP responses and cancellation.
- [~] Backup codec round-trip, type, allowlist and invalid-input tests exist; persistence migration and rollback-failure tests remain.
- [ ] UI tests for navigation, search, selection, and key workflows.
- [ ] Accessibility semantics, TalkBack, keyboard, large fonts, and contrast.
- [ ] Performance tests for long threads, large catalogs, image decoding, and cache eviction.
- [ ] Memory/leak review for media/player lifecycle and concurrent downloads.
- [~] Offline fallback, retry, pause/resume between files, cancellation, and interrupted-job recovery are implemented; automated lifecycle/corruption coverage remains.
- [ ] Dependency/license and security review.
- [ ] Release build, signing configuration, versioning, and CI artifact.
- [ ] User-facing documentation and known limitations.


## Thread media gallery and viewer — 2026-12-28
Reference checked against iOS commit `160ccac91f85fb07cd18bda5c07dc61ab8a2a3a6` (`ThreadGalleryView.swift`, `ThreadView.swift`, `MediaViewer.swift`).
- [x] Gallery cells use the available tile bounds; filenames and per-cell captions are removed.
- [x] Video tiles render their server-provided thumbnail when present, with a play overlay.
- [x] Opening a file keeps the gallery underneath; dismissing the media viewer returns to the gallery. Explicitly navigating to the source post closes the gallery.
- [x] Fullscreen video uses the full pager area with fit scaling, including portrait aspect ratios; native legacy next/previous controls are disabled and playback controls are compact Compose overlays.
- [~] CI and real-device validation are still required. Verify portrait/landscape playback, scrubbing, mute/speed, horizontal paging, and swipe-down dismissal.


## Media3 player build follow-up — 2026-12-28
- [x] Removed unsupported `PlayerView.setVideoTextureView()` call after CI identified the unresolved reference; default Media3 video surface remains in use with FIT resize mode.
- [~] The corrected commit `5796507` still requires a successful CI run and physical-device playback/layout checks.


## Favorites, video controls, and media thumbnails — 2026-12-28
- [x] Favorites no longer starts/restarts both remote board catalog requests merely by composing the tab; board catalog loading is deferred until the add-board picker needs it, and an in-flight request is not cancelled/restarted.
- [x] Fullscreen video controls are tap-toggle overlays and auto-hide after playback resumes; the pager remains swipe-driven.
- [x] Saved-media, downloaded-thread media, and cache grids share a video-poster extraction path from their local media files. Image/GIF tiles continue to load the local image file directly.
- [~] Verify on device with saved image/video, offline archive image/video, cached image/video, and repeated Favorites tab entry. CI and device validation pending.


## Responsiveness and large-thread optimization — 2026-12-28
- [x] HTTP response body reads and UTF-8 conversion run on Dispatchers.IO; catalog JSON parsing runs on Dispatchers.Default, keeping network waits and parsing off the UI thread.
- [x] Single-source board refresh has a bounded timeout so an unavailable 4chan/2ch API returns to a cached/error state rather than leaving the source selector loading indefinitely.
- [x] Thread media indices are built once per thread instead of scanning every attachment list separately for every composed post card.
- [x] 2ch CAPTCHA main image is larger (up to 360dp wide / 320dp high), emoji keyboard uses four columns like iOS, and bitmap decoding is off the main thread with bounded decode sizes.
- [~] Verify on a device with unavailable 4chan API, a very large thread/gallery, and the 2ch CAPTCHA flow. CI/device validation for this batch pending.

- [x] Favorites → combined catalog and individual board catalogs have bounded refresh deadlines; cached thread catalogs remain visible when a selected source is unavailable.
- [~] Device verification still required for opening Favorites with multiple unavailable catalog domains and switching repeatedly between 2ch and 4chan.

- [x] Thread HTML-to-Compose markup parsing now runs on Dispatchers.Default; paragraph boundary tracking is O(1) per tag instead of repeatedly copying the accumulated AnnotatedString.
- [~] Verify scroll smoothness on threads with long posts and many paragraph tags on a physical device.

- [x] Media Library toolbar now mirrors the iOS arrangement: filters at leading edge, centered title, search/sort/refresh at trailing edge, with balanced toolbar slots.
- [~] Final device visual check of toolbar symmetry and dynamic actions across Saved / Downloaded / Cache sections.

- [x] Settings category pages use a centered inline title, matching the rest of the navigation hierarchy.


## Media Library paging and compact UI — 2026-12-28
- [x] Tapping a Saved media tile opens a pager over the full currently filtered Saved collection, not a one-item pager.
- [x] Downloaded and Cache viewers include all currently visible media from the selected source board/thread.
- [x] Pager items retain per-item source board/thread metadata so media loading, saving/sharing, and “open source post” work for the correct origin.
- [x] Removed the standalone Close text button from the fullscreen media viewer; swipe-down/system back dismisses the viewer while preserving the gallery underneath.
- [x] Fast-scroll arrows appear only while scrolling and jump to list/grid start or end. Added to the major long lists across the app.
- [x] Shared dropdown menus and app typography are compacted; post-body sizing remains user-controlled.
- [~] Physical-device validation remains: mixed-board Saved paging, Downloaded/Cache paging, portrait/landscape video, swipe-down dismissal, and fast-scroll overlays near the bottom navigation.
