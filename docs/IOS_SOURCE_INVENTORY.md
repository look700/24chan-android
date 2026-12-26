# Полная инвентаризация исходников iOS → Android

Дата сверки: 2026-12-26  
iOS reference: look700/24chan-ios, main, commit 6335310cd5d9900808c95cbe852965d3f0675256  
Android snapshot: look700/24chan-android, feature/thread-reader-foundation (full source tree checked 2026-12-26)

## Правило переноса

iOS — спецификация поведения и продукта. Android может использовать другие API, архитектуру, навигацию и нативные компоненты, но должен сохранять назначение, состояния, настройки, сценарии, правила хранения, ошибки и ограничения. Совпадение названий экранов или наличие кнопки не считается переносом, если действие не работает.

Статусы: **Есть** — основная функция реализована; **Частично** — рабочая основа есть, но поведение iOS перенесено не полностью; **Нет** — эквивалента пока нет либо текущий Android-элемент не выполняет ту же задачу.

## Карта всех файлов Sources/

| iOS-файл | Android-реализация | Статус и оставшиеся отличия |
|---|---|---|
| API.swift | HttpClient, Boards/Catalog/ThreadRemoteDataSource, PostingApi, MediaRepository, offline data layer | Частично: основные API есть; ещё сверить все протоколы, кэширование, сетевые политики, ошибки и редкие ответы. |
| About.swift | AppShellScreens.kt | Частично: есть базовая информация; лицензии, disclaimers и build details не перенесены полностью. |
| AppLock.swift | — | Нет: биометрическая/системная блокировка и lock screen отсутствуют. |
| AppLog.swift | — | Нет: безопасный локальный журнал ошибок и экспорт отчёта отсутствуют. |
| AppStore.swift | BoardLibraryStore, ThreadLibraryStore, ContentFilterStore, CombinedCatalogStore, MyPostsStore | Частично: состояние разделено по Android-слоям; нужно сверить миграции, группы, коллекции, saved searches и правила очистки. |
| Appearance.swift | ReaderTheme.kt | Частично: шесть стилей и метрики заведены; требуется визуальная регрессия всех экранов, точная палитра, типографика и классические поверхности. |
| AppearanceSettingsView.swift | AppearanceSettingsContent.kt | Частично: основные параметры есть; проверить каждый ключ, preview и реальное применение на всех экранах. |
| Backup.swift | BackupCodec.kt, BackupManager.kt, SettingsCategoryScreen.kt | Частично: versioned JSON export/import с лимитом 10 MiB, allowlist, type validation, merge restore и rollback есть; формат отличается от iOS plist, нужны migration/restore integration tests и перенос коллекций. |
| BoardsView.swift | BoardCatalogScreen.kt, BoardCatalogViewModel.kt, BoardLibraryStore.kt | Частично: каталоги и основные действия есть; остаются возрастной выбор, drag-reorder, полный порядок/секции и edge cases. |
| Branch.swift | ThreadPostLookup.kt, ThreadReaderScreen.kt | Частично: обратные ссылки, подсчёт ответов, ветка поста/ответов и защита навигации от циклов реализованы; остаётся проверить UI/жесты и недоступные ссылки. |
| BuildStamp.swift | BuildConfig | Частично: версия Android-сборки есть, эквивалент iOS build stamp/времени сборки и диагностики не закончен. |
| CatalogView.swift | ThreadCatalogScreen.kt, ThreadCatalogViewModel.kt, ThreadCatalogGridCard.kt, SavedCatalogSearchStore.kt | Частично: каталог, сетка, фильтры, направление сортировки, просмотренные треды и сохранённые поиски портируются; ещё нужны точные карточки, все контекстные действия, per-board state и регрессия автообновления. |
| Chan24App.swift | MainActivity.kt, AppNavigationStore.kt | Частично: корневые вкладки и маршрутизация есть; iOS-поведение стека вкладок, reselect-to-root и восстановление состояния нужно довести. |
| CombinedCatalog.swift | CombinedCatalogScreen.kt, CombinedCatalogStore.kt | Частично: объединённые каталоги досок есть; сверить весь жизненный цикл и не путать их с пользовательскими коллекциями тредов iOS. |
| Common.swift | общие Compose-компоненты presentation | Частично: базовые карточки/состояния/медиа-компоненты есть; нет полного аналога selectable text, share helpers и всех общих представлений. |
| ComposeDraftLibraryView.swift | PostingComposeDialog.kt, ComposeDraftStore.kt | Частично: библиотека нескольких именованных черновиков реализуется в композере; проверить полный UX и восстановление после завершения/сбоя. |
| ComposeDraftStore.swift | ComposeDraftStore.kt | Частично: отдельные файлы вложений, атомарный индекс, лимиты и CRUD есть; нужна полноценная миграция и стресс-тесты. |
| ComposeTextEditor.swift | PostingComposeDialog.kt | Частично: базовый редактор есть; форматирующая панель, выделение/оборачивание текста и предпросмотр iOS ещё не совпадают. |
| ComposeVM.swift | PostingApi.kt, PostingComposeDialog.kt | Частично: отправка, CAPTCHA, вложения и uncertain-result guard есть; сверить каждый этап, отмену, cooldown, повтор и восстановление. |
| ComposeView.swift | PostingComposeDialog.kt | Частично: форма 2ch работает через native Compose; отсутствует часть iOS-редактора и точные состояния UI. |
| ContentFilters.swift | ContentFilterStore.kt, ContentFilterSettingsContent.kt | Частично: скрытые слова, правила, regex, board scope и исключения есть; сверить полный редактор правил и действия над постами/тредами. |
| ControlledArchiveMediaDownload.swift | OfflineDownloadManager.kt и archive downloader | Частично: pause/resume/cancel и ограниченная загрузка есть; сравнить checkpoint, retry, temp staging и условия отмены. |
| DiskCache.swift | ThreadCache.kt, MediaRepository.kt, OfflineArchiveStore.kt, SavedMediaStore.kt | Частично: разделение кэша и пользовательских файлов есть; остаются полный storage accounting, политика паранойи и повреждённые записи. |
| Downloader.swift | ThreadGalleryScreen.kt / MediaStore | Частично: сохранение в app media library и Android MediaStore есть; системный share sheet и user-selected Files export для всех типов медиа не реализованы. |
| FavoritesView.swift | FavoritesScreen.kt, BoardLibraryStore.kt, ThreadLibraryStore.kt | Частично: избранные доски и треды есть; проверить группы, каталог избранных, сортировку, activity и массовые действия. |
| FourChan.swift | BoardsRemoteDataSource.kt, CatalogParser.kt, MediaUrlResolver.kt | Частично: каталоги и строгая проверка media URL есть; сравнить все особенности API и категорий. |
| FourChanComposeView.swift | PostingComposeDialog.kt WebView flow | Частично: официальная форма сайта встроена; live-сценарии, file chooser, cookies, подтверждение и ошибки требуют проверки на устройстве. |
| FourChanDraftStore.swift | PostingComposeDialog.kt / SharedPreferences | Частично: текстовые черновики и имена досок сохраняются; нужно полное соответствие privacy и очистки. |
| FourChanSessionStore.swift | Android CookieManager | Частично: cookies сайта используются; безопасная проверка/очистка сессии и реальное состояние Pass нужно довести. |
| HTMLText.swift | ThreadMarkupParser.kt | Частично: common markup, цитаты, ссылки и spoilers есть; сравнить нестандартную разметку и HTML entities. |
| FAQView.swift | — | Нет: FAQ со сценариями приложения не перенесён. |
| HistoryView.swift | ThreadLibraryScreen.kt, MyPostsScreen.kt | Частично: история и мои посты разнесены по Android-разделам; проверить секции, сортировку, поиск и replies. |
| MediaLibraryView.swift | MediaLibraryScreen.kt, SavedMediaStore.kt | Частично: три правильных раздела и базовый индекс есть; источник/дедупликация, фильтры досок, действия и viewer ещё не полностью совпадают. |
| MediaPlaybackControls.swift | ThreadMediaViewer.kt, Media3 UI | Частично: основные playback controls есть; сравнить mute, speed, progress, buffering, error и lifecycle. |
| MediaViewer.swift | ThreadMediaViewer.kt | Частично: fullscreen, paging, zoom/pan, GIF/Media3 playback и retry есть; drag-to-dismiss, gesture arbitration и page lifecycle требуют доводки. |
| MediaZoomViews.swift | ThreadMediaViewer.kt | Частично: zoom/pan реализованы Compose-жестами; требуется проверка на реальном устройстве и сохранение позиции. |
| Models.swift | domain/Board.kt, CatalogThread.kt, ThreadPost.kt | Частично: базовые модели есть; проверить все поля, миграции и совместимость форматов. |
| MyPostsView.swift | MyPostsScreen.kt, MyPostsStore.kt | Частично: локальное отслеживание отправленных постов начато; поиск ответов, переходы и полные действия не закончены. |
| NativeVideoPlayer.swift | AndroidX Media3 в ThreadMediaViewer.kt | Частично: системные видео/аудио форматы поддерживаются; сравнить playback lifecycle, состояние, retry и inline режим. |
| OfflineArchiveStore.swift | OfflineArchiveStore.kt | Частично: отдельное хранилище, владение общими файлами и безопасное удаление есть; проверить corruption recovery и целостность. |
| OfflineArchiveView.swift | OfflineArchiveManagementScreen.kt | Частично: управление архивами, поиск/фильтр и удаление есть; сверить сортировку, целостность и bulk workflows. |
| OfflineDownloadManager.swift | OfflineDownloadManager.kt | Частично: очередь, estimate, progress, pause/resume/cancel/retry и восстановление есть; проверить lifecycle и recovery edge cases. |
| OpenThreadStore.swift | — | Нет: отдельный реестр открытых тредов и их активности не перенесён. |
| OpenThreadsView.swift | — | Нет: раздел открытых тредов с сортировкой и секциями не перенесён. |
| Playback.swift | — | Нет: отдельное сохранение позиции воспроизведения и восстановление по media id не завершено. |
| PostContentViews.swift | ThreadReaderScreen.kt / PostCard | Частично: посты, вложения и markup есть; replies, context menu, selectable text, reactions и полный набор действий переносятся отдельно. |
| PostPreview.swift | — | Нет: точный предпросмотр поста до отправки не реализован. |
| PostingAPI.swift | PostingApi.kt | Частично: 2ch API, pass login, CAPTCHA и POST есть; нужны протокольные regression tests и проверка live-ответов. |
| PostingModels.swift | PostingApi.kt data models | Частично: основные типы есть; сравнить лимиты, этапы отправки и типы результатов. |
| Privacy.swift | PostingApi.kt, AppShellScreens.kt | Частично: очистка JPEG/PNG метаданных и часть privacy settings есть; app cover/capture shield и политика паранойи не завершены. |
| ReadStore.swift | ThreadLibraryStore.kt | Частично: last-read и scroll positions есть; проверить reset, persistence, throttling и миграции. |
| SavedMediaStore.swift | SavedMediaStore.kt | Частично: отдельные копии медиа и источники сохраняются; сверить дедупликацию, batch operations и missing-file reconciliation. |
| SavedThreadLibrary.swift | ThreadLibraryStore.kt, OfflineArchiveStore.kt | Частично: закладки/история/архивы есть; iOS metadata и связи коллекций нужно полностью сверить. |
| SelectableText.swift | Compose Text selection | Частично: нативное выделение Android доступно не во всех post surfaces; нужен полный UX с copy/link actions. |
| SettingsView.swift | SettingsHomeScreen, SettingsCategoryScreen и отдельные settings composables | Частично: backup теперь работает; app lock/security, help/about и часть controls остаются незавершёнными. |
| StorageManagementView.swift | OfflineArchiveManagementScreen.kt и storage settings | Частично: архивы доступны отдельно от медиатеки; общий dashboard объёмов и безопасная очистка категорий ещё отсутствуют. |
| TabBarHider.swift | AppNavigationStore.kt, MainActivity.kt | Частично: порядок/видимость вкладок и автоскрытие частично реализованы; сравнить поведение при прокрутке, системную/пользовательскую панель и back stack. |
| ThreadCollections.swift | — | Нет: коллекции сохранённых тредов iOS не эквивалентны Android объединённым каталогам досок; нужен отдельный перенос. |
| ThreadGalleryView.swift | ThreadGalleryScreen.kt, MediaGalleryFilter.kt, ThreadReaderScreen.kt | Частично: сетка/список, типовые фильтры, выбор, сохранение в app media library и MediaStore реализованы; share/Files export и все edge cases ещё нет. |
| ThreadView.swift | ThreadReaderScreen.kt, ThreadMediaViewer.kt, ThreadGalleryScreen.kt | Частично: чтение, поиск, медиа, branch/replies, контекстные действия и галерея есть; translation, share/Files export, часть scroll behavior и визуальная регрессия остаются. |
| ThreadViewModel.swift | ThreadReaderViewModel.kt | Частично: cache-first, refresh, lifecycle cancellation и read progress есть; сверить generation guards, activity и download semantics. |
| Translation.swift | — | Нет: перевод постов с сохранением ссылок/markup не перенесён. |
| VLCPlayer.swift | — | Нет: WebM/MKV и другие VLC-класс форматы пока не имеют полного эквивалента. |

## Проверка тестового покрытия

iOS содержит отдельные тесты на appearance, backup, bookmark migrations/folders, catalog quick filters/sorting, draft stores, disk/image cache, filters, network policy, offline recovery, playback memory, posting submission, privacy, refresh generation, saved media/thread library, collections и translation.

Android имеет тесты для парсеров, reducers отдельных хранилищ, фильтров, media URL policy, offline download manager, posting validation/4chan submission и markup. Покрытие пока существенно уже iOS: нет полноценного набора тестов на backup/migrations, named draft persistence, media cache/store, playback, privacy, refresh lifecycle, thread collections и translation.

## Следующий порядок переноса

1. Завершить и проверить replies/backlinks/branch navigation в reader, затем добавить контекстные действия поста.
2. Отдельно перенести пользовательские thread collections, Open Threads и полноценную gallery.
3. Довести media parity: GIF, VLC-class formats, gestures, export/share и сохранение playback position.
4. Завершить app lock/privacy shield и versioned backup/restore.
5. Перенести FAQ, about/licenses, build stamp и safe diagnostics log.
6. Провести регрессию настроек по категориям iOS, включая все side effects и хранение.
7. Добавить тесты по соответствующим iOS test files и выполнить полную проверку на физическом Android-устройстве.

Этот документ — инвентаризация, а не утверждение о завершённом переносе. Все элементы со статусом «Частично» или «Нет» остаются в плане.


## Все остальные файлы iOS-репозитория

Полный Git tree содержит 100 файлов: 63 Swift-исходника, 28 тестов и 9 файлов конфигурации/документации/ресурсов. Все 63 файла из Sources/ сопоставлены в таблице выше. Ниже — остальные 37.

### iOS tests/ → Android tests/

| iOS-тест | Android-покрытие | Статус |
|---|---|---|
| AppearanceTests.swift | — | Нет: тестов theme reducer/appearance metrics нет. |
| AttachmentLimitsTests.swift | PostingValidationTest.kt | Частично: лимиты и типы проверяются, нужна точная политика ресайза/качества. |
| BackupTests.swift | — | Нет: backup отсутствует. |
| BoardThreadCatalogTests.swift | BoardParserTest.kt, CatalogParserTest.kt, ThreadParserTest.kt | Частично: основные парсеры есть, полное соответствие фикстурам iOS проверить. |
| BookmarkFolderTests.swift | BoardLibraryReducerTest.kt, ThreadLibraryReducerTest.kt | Частично: базовые reducer-тесты есть, не все folder workflows покрыты. |
| BookmarkMigrationTests.swift | — | Нет: migration tests отсутствуют. |
| CatalogQuickFilterTests.swift | SavedCatalogSearchReducerTest.kt | Частично: сохранение поисков покрыто; сами фильтры и их persistence ещё не имеют отдельного reducer-теста. |
| CatalogSortTests.swift | — | Нет: отдельные sorter tests отсутствуют. |
| ComposeDraftStoreTests.swift | — | Нет: persistent named-draft store пока без unit tests. |
| ComposeDraftTests.swift | — | Нет: восстановление/миграция/ошибки черновиков не покрыты. |
| ContentFilterTests.swift | ContentFilterEvaluatorTest.kt | Частично: основные правила и regex покрыты, полный набор iOS fixtures ещё сверить. |
| DiskCacheTests.swift | — | Нет: atomic cache, eviction и corruption tests отсутствуют. |
| DownloadValidationTests.swift | MediaUrlResolverTest.kt, OfflineDownloadManagerTest.kt | Частично: URL policy и часть download state покрыты; archive path/MIME/redirect validation расширить. |
| FavoriteBoardGroupTests.swift | BoardLibraryReducerTest.kt | Частично: базовые группы есть, reorder/migration scenarios не покрыты. |
| FourChanDraftStoreTests.swift | — | Нет: тестов восстановления 4chan drafts нет. |
| FourChanSubmissionTests.swift | FourChanPostRequestPolicyTest.kt, FourChanSubmissionConfirmationParserTest.kt | Частично: request policy и confirmation parser покрыты, live WebView scenarios не автоматизированы. |
| HTMLTextTests.swift | ThreadMarkupParserTest.kt | Частично: common markup/entities/spoilers есть; расширить fixtures. |
| ImageCacheTests.swift | — | Нет: memory/disk cache tests отсутствуют. |
| MyPostReplyTrackingTests.swift | MyPostsReducerTest.kt | Частично: reducer покрывает часть сценариев; deep-link/reply discovery tests расширить. |
| NetworkPolicyTests.swift | MediaUrlResolverTest.kt | Частично: URL allowlist покрыт; request throttling, retry, cancellation и headers tests отсутствуют. |
| OfflineDownloadRecoveryTests.swift | OfflineDownloadManagerTest.kt | Частично: восстановление retryable jobs покрыто частично; process death и corruption tests нужны. |
| PlaybackMemoryTests.swift | — | Нет: playback lifecycle/memory tests отсутствуют. |
| PostingSubmissionTests.swift | PostingValidationTest.kt, FourChanSubmissionConfirmationParserTest.kt | Частично: validation/confirmation есть; 2ch result states и ambiguous network failure tests нужны. |
| PrivacyModeTests.swift | — | Нет: paranoia mode tests отсутствуют. |
| RefreshGenerationTests.swift | — | Нет: stale generation/cancellation race tests отсутствуют. |
| SavedMediaStoreTests.swift | — | Нет: сохранение, dedupe, reconcile и deletion tests отсутствуют. |
| SavedThreadLibraryTests.swift | ThreadLibraryReducerTest.kt | Частично: базовые reducer scenarios покрыты; persistence/migration tests нужны. |
| ThreadCollectionTests.swift | — | Нет: Android CombinedCatalogReducerTest проверяет объединение досок, а не iOS коллекции сохранённых тредов; это разные функции. |
| TranslationTests.swift | — | Нет: переводчик и сохранение markup не перенесены. |

### Конфигурация, CI, документация и ресурсы

| iOS-файл/ресурс | Android-аналог | Статус |
|---|---|---|
| project.yml | settings.gradle.kts, app/build.gradle.kts, gradle/libs.versions.toml | Есть: нативная Gradle-конфигурация Android; bundle/module ids отличаются согласно платформе. |
| Podfile (MobileVLCKit 3.7.5) | Gradle dependencies / AndroidX Media3 | Частично: Media3 закрывает системные форматы, VLC-class formats (WebM/MKV и др.) ещё не перенесены. |
| .github/workflows/build.yml | .github/workflows/android.yml | Есть: Android workflow выполняет unit tests, lint и debug APK assembly. |
| README.md | README.md | Частично: Android-инструкции и known limitations нужно регулярно сверять с iOS возможностями. |
| CHANGELOG.md | CHANGELOG.md / release notes | Проверить наличие и полноту Android changelog; не считать функциональным эквивалентом. |
| Resources/Assets.xcassets/AppIcon.appiconset | app/src/main/res/mipmap-* | Нет: в Android resource tree пока нет отдельного набора launcher icon, требуется перенести исходный значок. |
| Resources/Assets.xcassets/Contents.json | Android resource configuration | Платформенная разница: asset catalog iOS не переносится напрямую. |

## Полнота аудита

Проверено наличие и сопоставление всех 63 файлов Sources/, всех 28 iOS test files и всех 9 файлов конфигурации/документации/ресурсов вне Sources/. Это inventory pass: статусы «Частично» и «Нет» — конкретные оставшиеся задачи, а не заявка на полную функциональную эквивалентность.
