# Handoff notes for the next agent

> Полный порядок работы по переносу: [PORTING_GUIDE.md](PORTING_GUIDE.md).

Written 2026-12-27 after a session that worked alongside another agent (GPT) and the owner on branch
`feature/thread-reader-foundation`. The reference is the iOS app https://github.com/look700/24chan-ios.

## Rules that cost us time
1. **Always refresh the iOS reference before comparing.** `git fetch && git reset --hard origin/HEAD` in the iOS clone.
   The iOS app changes daily; a stale clone made us add swipe actions that iOS had already removed.
   Check `git log` there first and port new commits (they are small: e.g. 0061063 thumbnails, 6ec6d11 collapse eye).
2. **Compare against iOS code, not against the FAQ text or old docs.** The FAQ and `docs/FEATURE_PARITY.md` lag behind.
   There are no swipe actions on threads in iOS (only context menus and card buttons); do not add any.
3. **Work only on `feature/thread-reader-foundation`.** Always `git fetch origin feature/thread-reader-foundation && git rebase FETCH_HEAD`
   before pushing. GPT and the owner push to the same branch; the local `origin/...` ref can be stale, trust `git ls-remote` / `gh run list`.
4. **CI is the only compiler.** No Android SDK locally and package installs are refused. After each push poll
   `gh run list -R look700/24chan-android --branch feature/thread-reader-foundation` and read failures with
   `gh run view <id> --log-failed | grep "e: file"`. Push small commits so a failure is easy to attribute.
5. Pushes sometimes return 403 for a few minutes after the owner changes GitHub App access. Retry later; do not look for workarounds.
6. Kotlin pitfalls we hit repeatedly: missing icon imports (`androidx.compose.material.icons.filled.X`, `...automirrored.filled.X`),
   missing `material3.pulltorefresh.PullToRefreshBox` import, and regex literals in Python-generated code (double escaping of `\d`).
   Fully-qualified `Icons.Filled.X` still needs the extension import.
7. Nothing has been run on a device. Treat every UI change as unverified until the owner confirms it on a phone.

## Owner preferences
- Russian-speaking, Windows PC and iPhone, no Mac. Replies in Russian, short: what changed and what to check next.
- Anonymity matters: no analytics or trackers, paranoia mode must really leave no traces.
- Installs the debug APK from the CI artifact `24chan-android-debug` (kept 7 days).
- Ask before anything destructive or off-branch. Do not delete user data (history, bookmarks, archives) without being asked.

## What this session added (all green in CI)
Reverse image search (Google/Yandex) in the media viewer; flag/ID/capcode row in posts; app lock (BiometricPrompt) and screen privacy shield (FLAG_SECURE);
translate action for 4chan (opens Google Translate); tab icons and icon buttons instead of text glyphs; pull-to-refresh in thread, catalog and bookmarks;
fast-scroll thumb in the thread (`ReaderFastScroll.kt`); FAQ, event log and About (`AboutScreens.kt`, `data/AppLog.kt`);
dead-thread (404) handling that stops auto-refresh; clickable `>>N` and URLs in post text (`ThreadMarkupParser`); monospace `<pre>/<code>`;
paranoia mode enforcement (library store, thread cache, thumbnail cache); bookmark activity check on opening the list and on pull-down;
catalog thumbnails grouped at the leading edge; collapse eye only for the Modern style.

## Known gaps and good next steps
- Update `docs/FEATURE_PARITY.md` (duplicates and stale items) from the code, not from memory.
- No Gradle wrapper in the repo (CI uses setup-gradle).
- Translation is external (Google Translate), iOS uses the system translator. Flags are emoji only; 4chan flag images are not shown.
- No PiP, no haptics, no deep links (iOS has none either).
- The 4chan post form relies on a WebView; verify captcha and cookie handling on a real device.
- Re-verify against current iOS: favorites, combined catalog, boards screen and media viewer were reworked by GPT after my last review (commits dde6390..f13513c, 3c20709..ddbc780). Read them before changing those areas.
- iOS commit 6845e93 (task lifecycle) is Swift-concurrency specific; Android uses `viewModelScope`, no port needed.

## Follow-up implementation after the handoff above

- Added persistent Android thread collections, independent from bookmark folders. The store validates names and thread identities, deduplicates members, and preserves collection membership when a bookmark is removed.
- Added collection management from Threads → Bookmarks, collection detail/search, add from existing bookmarks, remove individual entries, and open a saved thread. Opening a thread returns to the previous collection.
- Replaced the disabled reader-menu placeholder with a working add-to-collection flow, including create-and-add. Bulk bookmark selection can add selected threads to an existing collection.
- Added reducer tests for create/rename/delete, name normalization, deduplication, removal, invalid restored entries, and unknown collection IDs.
- Included the `thread-collections` preference store in versioned backup/restore and reload it after import. Added a BackupCodec regression test.
- Completed the category-based Storage screen: measured sizes for the actual app cache/archive directories, device free space, independent cleanup for disposable cache buckets, and protected archive/saved-media buckets.
- Tightened paranoia cleanup: event logging, history/read/scroll writes and playback-memory persistence are suppressed while cleanup is pending; cleanup verifies directory deletion and clears saved playback positions. Corrected FAQ wording so recents privacy and screenshot blocking are described as separate Android controls.
- The other-agent changes immediately preceding this work are in commits `91d637e` through `e10bc66`: media playback/zoom behavior, reader scroll and reply handling, catalog sort persistence, formatting controls, and saveable per-screen navigation state. Preserve these changes and keep comparing against current iOS source.
- Collection, backup, storage, and privacy follow-up changes are awaiting a fresh CI verification. The previous run was cancelled while commits were still arriving; do not treat these latest changes as compiled or device-tested until CI runs and the owner verifies UI behavior on a phone.


## Media gallery/viewer follow-up — 2026-12-28
- Android thread gallery now fills its tile bounds, removes filename captions, and renders 2ch/4chan video poster thumbnails from the attachment thumbnail URL when available.
- Opening media from the gallery now layers the viewer above the still-open gallery; swipe-down dismisses only the viewer. Navigating to the source post closes the gallery intentionally.
- Fullscreen Media3 playback now uses the full available page area with fit scaling (portrait videos can use the full screen height), disables built-in previous/next controls, and uses compact play/pause, seek, mute and speed controls.
- These changes are not CI-verified or device-tested yet; do not report UI parity until both checks are complete.


## Media3 compile correction — 2026-12-28
- CI run 52290598465 failed at Kotlin compilation because `PlayerView.setVideoTextureView()` is not part of the Media3 PlayerView API in the version used by this project.
- Removed the unsupported call and unused `TextureView` import in commit `5796507`; `PlayerView` keeps its default video surface and `RESIZE_MODE_FIT`.
- Re-run CI on the corrected branch head before reporting the gallery/player batch as build-verified. Device verification is still pending.


## 2026-12-28 — Favorites responsiveness and media previews
- Favorites must not trigger board catalog network refresh on every tab composition. Load catalog lazily when the add-board picker is opened, and do not cancel/restart an active catalog request.
- Media library video tiles derive bounded poster frames from local saved/archive/cache files off the main thread. Verify all three storage sections on device; no thumbnail can be generated when the underlying local media file is absent/corrupt.
- Fullscreen playback controls should toggle on tap and auto-hide during playback; horizontal media paging remains gesture-driven.


## 2026-12-28 — UI responsiveness and large-thread work
- Keep HTTP response body reads/UTF-8 conversion on Dispatchers.IO and catalog parsing on Dispatchers.Default; never resume large response processing on the Compose main thread.
- Thread media-to-post lookup is precomputed once for the whole thread. Avoid building a full media index inside each PostCard.
- 2ch CAPTCHA follows iOS sizing: main image up to 360dp wide, four keyboard columns; decode CAPTCHA bitmaps on Dispatchers.Default with sampling.
- Board source refresh is bounded; an unavailable API must produce a recoverable error/cached state rather than an indefinite spinner. Verify on device with 4chan unavailable and on a large thread/gallery.

- Combined catalog refresh uses bounded per-board and total deadlines; preserve cached catalogs and report unavailable boards rather than leaving Favorites in a loading state.
- Individual thread catalog refresh also has a bounded timeout and keeps the last cached list available.

- ThreadMarkupParser must stay linear in post HTML length. Do not call toAnnotatedString() just to inspect the trailing character inside the tag loop; track paragraph boundary state directly. Parse AnnotatedString on Dispatchers.Default.

- Media Library toolbar parity: keep filter menu leading, title centered, and search/sort/refresh trailing. Balance leading/trailing toolbar widths as actions change by section.

- Keep settings category detail headers center-aligned like iOS inline navigation titles.


## Media-library paging and interface-density pass — 2026-12-28
- The fullscreen viewer no longer shows a separate “Закрыть” text button. Dismissal is through the existing swipe-down/system-back behavior; the thread gallery remains underneath when the viewer is dismissed.
- Media Library now opens a swipeable pager over the full filtered Saved list. Downloaded and Cache sections build a pager from all visible media items belonging to the selected source board/thread.
- Each pager item carries its own source board/thread metadata. Loading local archive/cache/saved originals, saving/sharing, and jumping to the source post therefore use the correct origin even when Saved contains files from multiple boards and threads.
- Fast-scroll arrows now appear temporarily during scrolling and jump to the beginning/end. They are integrated into boards, thread catalogs, combined catalog, favorites, media library, thread collections/library/history, own posts/replies, offline archives and settings. The reader's draggable scrubber remains available for long threads.
- Dropdown menus now use one compact shared item component and consistent rounded surfaces. App-chrome typography is denser while post text size remains controlled by reader settings.
- Remaining device checks: swipe through Saved items from different boards; swipe through Downloaded/Cache items from one source thread; verify local video playback and source-post navigation; test fast-scroll arrows on long lists and confirm they do not overlap the bottom navigation or media controls.
