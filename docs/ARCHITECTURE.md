# Архитектура: личный музыкальный плеер (YouTube Music + Spotify + SoundCloud)

Статус: **согласовано, идёт этап 1** (ноябрь 2026).

> **Изменения после согласования:**
> - **Spotify убран** из проекта (нет Premium). Разделы про Spotify ниже оставлены как справка; модуль `sources:spotify` и этап «Spotify» не делаются.
> - **DI — вручную** (класс `AppGraph`), без Hilt: меньше рисков при сборке; при росте проекта можно перейти на Hilt.
> - Модули создаются по мере надобности: на этапе 1 есть `app`, `playback`, `sources:api`, `sources:newpipe`.
> - Ленивый резолв реализован не через `ResolvingDataSource`, а через свой `ResolvingMediaSource`: ссылка получается при подготовке трека, а тип источника (DASH / файл / HLS) выбирается после получения ссылки. Это сразу снимает вопрос с HLS у SoundCloud. Аудио YouTube играется через DASH-манифест — так же, как в приложении NewPipe.
> - Сборка — на GitHub Actions, APK публикуется на странице Releases («Свежая сборка»).

Обозначения:
- ⚠️ **ПРОВЕРИТЬ** — не уверен или данные могли устареть, сверяем с документацией перед реализацией этапа.
- 🔁 **ЗАМЕНЯЕМО** — место, спроектированное под быструю замену реализации.

---

## 1. Ключевые решения поверх уже принятых

| Вопрос | Решение | Почему |
|---|---|---|
| Структура проекта | Многомодульный Gradle-проект; NewPipeExtractor, Spotify, Last.fm, нейросеть лежат в отдельных модулях `sources:*` за интерфейсами | Требование «быстро заменить экстрактор»: остальной код физически не видит классов `org.schabi.newpipe.*` |
| DI | Hilt (KSP) | Стандарт для Android, хорошо дружит с WorkManager и сервисом плеера |
| Сеть | OkHttp + kotlinx.serialization (+ Retrofit для Spotify/Last.fm) | Один `OkHttpClient` на всё приложение, включая загрузчик для NewPipe |
| Картинки | Coil 3 | Compose-нативный |
| Фоновые задачи | WorkManager | Импорт, сопоставление, разметка, будущий опрос лайков; переживает перезапуск процесса |
| Настройки и токены | DataStore (токены зашифрованы ключом из Android Keystore) | ⚠️ `security-crypto` (EncryptedSharedPreferences) объявлен устаревшим, поэтому шифруем сами через Tink/Keystore. Проверим на этапе 4 |
| Воспроизведение | `MediaSessionService` + ExoPlayer; ссылка на аудио получается **лениво, в момент загрузки** через `ResolvingDataSource` | Ссылки живут часы: очередь хранит ID треков, а не URL |
| Перемешивание | Своя реализация `ShuffleOrder` (умный шаффл), а не случайный `DefaultShuffleOrder` | Кнопка шаффла в шторке и на экране блокировки будет работать по нашему алгоритму |
| Минимальный Android | Предлагаю `minSdk 26` (Android 8.0) | ⚠️ NewPipeExtractor при `minSdk < 33` требует `desugar_jdk_libs_nio`. Если телефон на Android 13+, можно поставить `minSdk 33` и обойтись без этого |

---

## 2. Модули

```
app/                     UI (Compose), навигация, Hilt-модули, ViewModel, WorkManager-воркеры
core/model/              доменные модели (чистый Kotlin/JVM, без Android)
core/domain/             чистая логика без Android: нормализация строк, MatchScorer,
                         SmartShuffle, TasteProfile, RadioEngine; интерфейсы репозиториев
core/data/               Room (entities, DAO, FTS, миграции), реализации репозиториев,
                         конвейеры импорта/сопоставления/разметки
playback/                PlaybackService (MediaSessionService), ExoPlayer, резолвер ссылок,
                         кэш аудио, очередь и её сохранение
sources/api/             интерфейсы внешних источников (чистый Kotlin/JVM)
sources/newpipe/         🔁 YouTube / YouTube Music / SoundCloud через NewPipeExtractor
sources/spotify/         Spotify Web API + OAuth (PKCE)
sources/lastfm/          Last.fm API (теги, похожие треки)
sources/youtube-data/    YouTube Data API v3 (разовый импорт лайков; позже — этап 7)
sources/classifier-llm/  🔁 разметка жанров/настроений нейросетью
```

Правило зависимостей: `app → core:* , playback, sources:api`; реализации `sources:*` подключаются только в `app` (в Hilt-модуле, через `implementation`). `core:domain` и `sources:api` — чистый JVM, поэтому алгоритмы (сопоставление, шаффл, рекомендации) покрываются обычными unit-тестами без эмулятора.

```mermaid
graph TD
  app --> coreData[core:data]
  app --> playback
  app --> srcApi[sources:api]
  app -.Hilt.-> newpipe[sources:newpipe]
  app -.Hilt.-> spotify[sources:spotify]
  app -.Hilt.-> lastfm[sources:lastfm]
  app -.Hilt.-> ytdata[sources:youtube-data]
  app -.Hilt.-> llm[sources:classifier-llm]
  playback --> coreData
  playback --> srcApi
  coreData --> coreDomain[core:domain]
  coreData --> srcApi
  coreDomain --> coreModel[core:model]
  srcApi --> coreModel
  newpipe --> srcApi
  spotify --> srcApi
  lastfm --> srcApi
  ytdata --> srcApi
  llm --> srcApi
```

> Если модулей покажется много — на старте можно слить `core:*` в один модуль. Граница `sources:api` / `sources:newpipe` обязательна в любом случае.

---

## 3. Слой источников (`sources:api`) — эскиз интерфейсов

Сигнатуры — эскиз, окончательные появятся в коде этапов.

```kotlin
enum class ServiceId { YOUTUBE, YOUTUBE_MUSIC, SOUNDCLOUD, SPOTIFY }

/** Ссылка на трек во внешнем сервисе: videoId, URL/ID трека SoundCloud, Spotify track id. */
data class ExternalRef(val service: ServiceId, val id: String)

data class RemoteTrack(
    val ref: ExternalRef,
    val title: String,
    val artists: List<String>,
    val album: String?,
    val durationMs: Long?,
    val artworkUrl: String?,
    val isrc: String? = null,            // есть у Spotify (external_ids), у YouTube нет
)

data class ResolvedStream(
    val url: String,
    val mimeType: String?,               // audio/mp4, audio/webm, application/x-mpegURL…
    val bitrate: Int?,
    val expiresAtMs: Long?,              // для googlevideo берём из параметра expire=
    val isHls: Boolean,
)

interface StreamResolver {               // 🔁 NewPipe сейчас; при поломке — второй резолвер
    fun supports(ref: ExternalRef): Boolean
    suspend fun resolve(ref: ExternalRef): ResolvedStream
}

interface MetadataProvider { suspend fun getTrack(ref: ExternalRef): RemoteTrack }   // обогащение по ID
interface SearchProvider {                                                           // YT, YTM, SC, Spotify
    val service: ServiceId
    suspend fun search(query: String, page: PageToken? = null): SearchPage<RemoteTrack>
}
interface RadioProvider { suspend fun radio(seed: ExternalRef, limit: Int): List<RemoteTrack> } // микс YTM
interface SimilarityProvider {                                                       // Last.fm
    suspend fun similarTracks(artist: String, title: String, limit: Int): List<RemoteTrack>
    suspend fun topTracksByTag(tag: String, limit: Int): List<RemoteTrack>
}
interface TagProvider {                                                              // Last.fm
    suspend fun trackTags(artist: String, title: String): List<WeightedTag>
    suspend fun artistTags(artist: String): List<WeightedTag>
}
interface LibraryProvider {               // Spotify; YouTube Data API (разово и для этапа 7)
    suspend fun playlists(): List<RemotePlaylist>
    fun playlistItems(id: String): Flow<RemoteTrack>
    fun likedTracks(): Flow<RemoteTrack>  // стабильные внешние ID → можно сравнивать со снимком
}
interface TrackClassifier {               // 🔁 нейросеть
    suspend fun classify(batch: List<TrackDescriptor>): List<Classification>
}

sealed class SourceError : Exception() {
    data object Network : SourceError()
    data object RateLimited : SourceError()
    data object AuthRequired : SourceError()
    data class Unavailable(val reason: String) : SourceError()      // удалено, регион, 18+
    data class ExtractorBroken(val detail: String) : SourceError()  // парсинг сломался → «обнови экстрактор»
}
```

Как устроена заменяемость NewPipe:
- Всё, что касается NewPipe (`Downloader` на OkHttp, инициализация `NewPipe.init`, выбор аудиоформата, поиск, миксы), живёт в `sources:newpipe`. Наружу торчат только реализации интерфейсов выше.
- `StreamResolverChain` в `playback` пробует резолверы по очереди. Вторым можно добавить, например, обращение к своему серверу с yt-dlp или к инстансу Piped — без изменений в остальном коде.
- Ошибки NewPipe переводятся в `SourceError`. Если пошли `ExtractorBroken` подряд, приложение показывает баннер «экстрактор сломан».
- На экране «Диагностика» — кнопка «проверить источники»: резолв эталонного видео, поиск, микс. Сразу видно, что именно отвалилось.
- Быстрое обновление: зависимость берётся с JitPack, где можно указать не только тег релиза, но и хэш коммита с исправлением, не дожидаясь релиза. ⚠️ Проверить на практике при первой поломке.

⚠️ **ПРОВЕРИТЬ (главный риск проекта).** Актуальная версия NewPipeExtractor — `v0.26.5` (август 2026; JitPack, координаты `com.github.teamnewpipe:newpipeextractor`). В 2026 году YouTube продолжает ужесточать выдачу потоков: в `v0.26.3` были обходные пути против принудительного SABR, открыты задачи про PO-токены и ограничение качества. Поэтому **этап 1 начинается с проверки, что аудио реально играет на твоём устройстве**, до вложений в базу и импорт.

---

## 4. Схема базы (Room)

Все даты хранятся как epoch-миллисекунды (`INTEGER`).

### `tracks` — логический трек (один на песню, сколько бы источников ни было)
| Колонка | Тип | Примечание |
|---|---|---|
| `id` | INTEGER PK | автоинкремент |
| `title`, `artist`, `album` | TEXT | для показа; `album` может быть NULL |
| `duration_ms` | INTEGER NULL | |
| `artwork_url` | TEXT NULL | |
| `origin_service`, `origin_id` | TEXT | откуда трек попал в библиотеку (требование «исходный сервис и ID») |
| `match_key` | TEXT, индекс | нормализованное `исполнитель|название` для поиска дублей |
| `artist_key` | TEXT, индекс | нормализованный основной исполнитель (шаффл, рекомендации) |
| `in_library` | INTEGER (bool) | 0 — трек известен (из радио, поиска), но не добавлен |
| `rating` | INTEGER | −1 / 0 / +1 (не нравится / нейтрально / нравится) |
| `added_at` | INTEGER NULL | дата добавления в библиотеку |
| `last_played_at` | INTEGER NULL | дата последнего прослушивания |
| `play_count`, `skip_count` | INTEGER | |
| `energy`, `valence` | REAL NULL | 0..1, от нейросети или внешнего анализа (для «карты настроений») |
| `tagging_state` | TEXT | NONE / LASTFM / LLM / MANUAL |
| `title_norm`, `artist_norm`, `tags_text` | TEXT | нормализованные поля для полнотекстового поиска (см. ниже) |

### `track_sources` — где трек можно взять/сыграть
| Колонка | Тип | Примечание |
|---|---|---|
| `id` | INTEGER PK | |
| `track_id` | FK → tracks, индекс | |
| `service` | TEXT | YOUTUBE / YOUTUBE_MUSIC / SOUNDCLOUD / SPOTIFY |
| `external_id` | TEXT | **UNIQUE(service, external_id)** — повторный импорт идемпотентен |
| `match_score` | REAL NULL | уверенность сопоставления (для Spotify → YouTube) |
| `match_status` | TEXT | ORIGIN / AUTO / NEEDS_REVIEW / CONFIRMED / REJECTED |
| `preferred` | INTEGER (bool) | какой источник играть первым |
| `fail_count`, `last_ok_at` | | если источник умер, переключаемся на запасной |

У трека из Spotify будет запись `SPOTIFY` (метаданные, играть нельзя) и одна или несколько записей `YOUTUBE_MUSIC`/`SOUNDCLOUD` для звука.

### Жанры и настроения
- `tags(id, name, kind[GENRE|MOOD], parent_id NULL)` — канонический словарь; `parent_id` задаёт иерархию («инди-рок» → «рок»).
- `track_tags(track_id, tag_id, weight REAL, source[LASTFM_TRACK|LASTFM_ARTIST|LLM|AUDIO|USER])`, PK `(track_id, tag_id, source)`. Итоговый тег считается с приоритетом USER > LLM ≈ LASTFM. Ручная правка всегда побеждает.
- `artist_profile(artist_key PK, display_name, affinity REAL, tags_fetched_at)` — кэш тегов исполнителя из Last.fm и «симпатия» к исполнителю.
- `tag_affinity(tag_id PK, score REAL, updated_at)` — как лайки и дизлайки сдвигают вкус.

### Плейлисты, история, очередь
- `playlists(id, name, source_service, external_id NULL, kind[IMPORTED|USER], snapshot_id NULL, created_at, updated_at)`; `snapshot_id` Spotify пригодится, чтобы понимать, менялся ли плейлист.
- `playlist_tracks(playlist_id, position, track_id, added_at)`, PK `(playlist_id, position)`.
- `play_events(id, track_id, started_at, listened_ms, end_reason[COMPLETED|SKIPPED|STOPPED], context[LIBRARY|PLAYLIST|RADIO|SEARCH])` — для «недавно играло», сигналов пропуска и статистики.
- `queue_items(position, track_id)` + индекс и позиция в DataStore. Очередь восстанавливается после убийства процесса.

### Импорт
- `import_jobs(id, kind[TAKEOUT|SPOTIFY|SPOTIFY_EXPORT|YT_DATA_API], status, started_at, finished_at, stats_json)`.
- `import_items(id, job_id, raw_title, raw_artist, raw_album, raw_duration_ms, raw_service, raw_external_id, raw_playlist, status[PENDING|ENRICHED|MATCHED|NEEDS_REVIEW|FAILED|DUPLICATE], track_id NULL, candidates_json NULL, error NULL)`.
  Импорт можно прервать и продолжить, а спорные сопоставления разобрать вручную на отдельном экране.

### Полнотекстовый поиск
- `tracks_fts` — `@Fts4(contentEntity = TrackEntity::class, tokenizer = unicode61)` по колонкам `title_norm`, `artist_norm`, `album`, `tags_text`.
- Нормализация (`core:domain`): нижний регистр, `ё → е`, снятие диакритики, удаление мусора вроде `(Official Video)` и `[Lyrics]`. Опционально — транслитерация, чтобы по `kino` находилось «Кино».
- Запрос пользователя нормализуется так же, к каждому слову добавляется `*` для поиска по префиксу.
- ⚠️ Room поддерживает только FTS3/FTS4 через аннотации (FTS5 — нет). Токенизатор `unicode61` проверим на кириллице на реальном устройстве.

### Задел под этап 7 (отслеживание лайков)
Отдельная таблица `sync_snapshots(service, collection, external_id, first_seen_at)` добавится миграцией на этапе 7. Уже сейчас для этого есть: `LibraryProvider.likedTracks()` со стабильными ID, `UNIQUE(service, external_id)` и конвейер импорта, который одинаково обрабатывает полный импорт и «дельту».

---

## 5. Плеер (`playback`)

**Компоненты.** `PlaybackService : MediaSessionService` владеет `ExoPlayer` и `MediaSession`. UI подключается через `MediaController`. Шторку, экран блокировки, Bluetooth и гарнитуру Media3 обслуживает сам, через `MediaSession` и `DefaultMediaNotificationProvider`.

**Настройки ExoPlayer:**
- `setAudioAttributes(USAGE_MEDIA / AUDIO_CONTENT_TYPE_MUSIC, handleAudioFocus = true)` — пауза при звонке и при чужом звуке;
- `setHandleAudioBecomingNoisy(true)` — пауза, когда выдернули наушники или отключился Bluetooth;
- `setWakeMode(C.WAKE_MODE_NETWORK)` — CPU и Wi-Fi не засыпают при выключенном экране во время стриминга.

**Как ссылка попадает в плеер (ленивый резолв):**
```
MediaItem(mediaId = trackId, uri = "app://track/<trackId>", metadata = название/исполнитель/обложка)
        │   (метаданные известны сразу → шторка показывает трек ещё до загрузки)
        ▼
CacheDataSource (ключ кэша = trackId + источник, а не URL)     ← повтор трека без сети и без резолва
        ▼ (только если байтов нет в кэше)
ResolvingDataSource ──► PlaybackUrlResolver
        │                 1. берёт preferred track_source из БД
        │                 2. смотрит in-memory кэш ссылок (с учётом expire=)
        │                 3. StreamResolverChain → NewPipe → лучший аудиопоток (m4a/opus)
        │                 4. неудача → следующий источник трека (например, SoundCloud)
        │                 5. у трека только Spotify → сопоставление на лету
        ▼
OkHttpDataSource → googlevideo / sndcdn
```
- `ResolvingDataSource.Resolver.resolveDataSpec` вызывается на потоке загрузки, поэтому блокирующий сетевой вызов (с таймаутом) там допустим.
- Протухшая ссылка (HTTP 403/410, например после долгой паузы): в `onPlayerError` сбрасываем кэш ссылки, делаем `prepare()` и возвращаемся на ту же позицию, один раз.
- Предзагрузка: когда начинается трек, в фоне резолвим ссылку следующего — меньше паузы между треками.
- ⚠️ **SoundCloud и HLS.** Тип источника (progressive или HLS) ExoPlayer выбирает при создании `MediaItem`, а мы узнаём его только после резолва. YouTube отдаёт progressive-аудио, тут проблем нет. Для SoundCloud, если останется только HLS, понадобится резолвить такие треки заранее (при постановке в очередь) или сделать свою обёртку `MediaSource`. Решим на этапе 3, когда появятся треки SoundCloud.

**Шторка и экран блокировки.** Обложка, название, ползунок, «назад / пауза / вперёд» — стандартно. Кнопки «нравится / не нравится» и «шаффл» добавляем как `CommandButton` с кастомными `SessionCommand`. ⚠️ API кастомных кнопок в Media3 менялся (`setCustomLayout` → `setMediaButtonPreferences`), сверимся с версией на этапе 1/6.

**Возобновление.** `MediaSession.Callback.onPlaybackResumption` позволяет кнопке Play на Bluetooth-гарнитуре запустить воспроизведение, даже когда приложение выгружено. ⚠️ Проверим на этапе 2, вместе с сохранением очереди.

**Манифест (ориентировочно, сверим на этапе 1):** `INTERNET`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK`, `POST_NOTIFICATIONS` (Android 13+); сервис с `android:foregroundServiceType="mediaPlayback"` и intent-filter `androidx.media3.session.MediaSessionService`.

**Версия Media3.** По найденным данным последняя — 1.10.x (1.10.0 вышла 25.03.2026, 1.10.1 — 12.05.2026). ⚠️ Сверим с релиз-нотами androidx/media на этапе 1.

---

## 6. Импорт YouTube Music (функция 1): Takeout против YouTube Data API

> **Что сделано на деле (ноябрь 2026):** ни Takeout, ни Data API. «Понравившаяся музыка» читается
> так же, как это делает сайт music.youtube.com и открытые приложения (Metrolist): вход в Google в
> WebView → cookie сайта (SAPISID) и `ytcfg` (VISITOR_DATA, DATASYNC_ID, SESSION_INDEX,
> INNERTUBE_CLIENT_VERSION) → `POST youtubei/v1/browse` с `browseId=VLLM`, клиент `WEB_REMIX`,
> заголовок `Authorization: SAPISIDHASH <время>_<sha1("время SAPISID https://music.youtube.com")>`,
> далее страницы по continuation-токенам. Google Cloud не нужен. Код: `:sources:ytm-account`
> (`YtmAccount`, `LikedParser`), вход — `ui/LoginScreen.kt`, хранение — `account/AccountStore.kt`.
> Повторная загрузка дополняет тот же плейлист (`LinkedCollection.canonicalUrl`), новые лайки — сверху.
> Ниже — исходный разбор вариантов.

| | Google Takeout (CSV) | YouTube Data API + OAuth |
|---|---|---|
| Что даёт | «Музыка (библиотека и загрузки)» → `music library songs.csv`: ID видео, название, альбом, исполнитель (⚠️ по сторонним описаниям). Плейлисты → CSV с **ID видео** и временем добавления | Плейлисты, элементы плейлистов, лайкнутые видео (`videos.list?myRating=like`), длительность и названия пачками по 50 ID |
| Лайки («Понравившаяся музыка») | ⚠️ **Скорее всего, нет**: по сторонним источникам «Liked music» в выгрузку не попадает. Проверим на твоём архиве | Да: лайки YouTube Music — это лайкнутые видео |
| Библиотека YTM (добавленное без лайка) | Да | **Нет**, Data API этого не видит |
| Настройка | Ничего не нужно, только дождаться архива (от часов до суток) | Проект в Google Cloud, экран согласия OAuth, тестовый пользователь, чувствительный scope `youtube.readonly` |
| Сопоставление | Не нужно: в CSV уже есть ID видео. Нужно только дозаполнить метаданные (название/исполнитель/длительность) через NewPipe по ID | Не нужно, метаданные приходят сразу |
| Подводные камни | Названия папок и, возможно, заголовков CSV **локализуются** под язык аккаунта; формат может меняться | Квота 10 000 единиц/сутки (импорту хватит с запасом); в режиме Testing refresh-токен живёт 7 дней (важно для этапа 7) |

**Предложение: гибрид.**
1. Основной путь — Takeout. Он без ключей, с ID видео, и только он содержит «библиотеку» YouTube Music. Парсер ищет CSV по **заголовкам столбцов**, а не по именам папок, и знает русские и английские варианты.
2. Обогащение метаданных — через NewPipe по ID (без ключей; примерно 1–2 с на трек, идёт в фоне с ограничением частоты). Ускоритель на будущее: `videos.list` с обычным API-ключом, 50 ID за запрос.
3. Если в архиве нет лайков — одна кнопка «Импорт лайков через Google» (Data API + OAuth, один раз). Этот код не пропадёт: он же понадобится на этапе 7.

Разбор названий: у треков YouTube Music с «Topic»-каналов исполнитель берётся из канала `Исполнитель - Topic`. У клипов парсим `Исполнитель - Название (Official Video)`; если не вышло, оставляем как есть и даём поправить вручную.

**Что нужно от тебя уже сейчас:** заказать Takeout (YouTube и YouTube Music → «плейлисты» и «музыка (библиотека и загрузки)», формат CSV) и прислать список файлов в архиве плюс **строку заголовков** каждого CSV (без личных данных). Тогда парсер будет написан под реальный формат, а не по догадкам.

---

## 7. Spotify (функции 3 и 4) — что изменилось в 2026

⚠️ **ПРОВЕРИТЬ по официальной документации перед этапом 4** (из этой облачной среды developer.spotify.com недоступен; ниже — то, что удалось подтвердить через поиск).

- **С 11.02.2026** у новых приложений в Development Mode **владелец приложения должен иметь Spotify Premium**, а лимит пользователей снижен до 5 (нам хватит одного). Подтверждено TechCrunch и форумом Spotify.
- Удалены (по описаниям разработчиков и трекеру rspotify): пакетные `GET /tracks?ids=`, `/artists?ids=`, топ-треки исполнителя, browse/категории/новые релизы, **плейлисты и профили других пользователей**. У треков пропали `popularity` и `available_markets`. **`external_ids` (ISRC) в марте 2026 вернули.**
- Эндпоинты элементов плейлиста переименованы: `/playlists/{id}/tracks` → `/playlists/{id}/items`, поле `track` → `item`.
- ⚠️ По сообщениям на форуме Spotify, `GET /playlists/{id}/items` в Dev Mode отдаёт треки **только плейлистов, которые ты создал сам или в которых ты соавтор**. На чужие (в том числе сохранённые подборки) приходит 403. Обход: в приложении Spotify скопировать такой плейлист в свой («Добавить в плейлист»).
- ⚠️ Поиск в Dev Mode: `limit` максимум 10 (по умолчанию 5). Для нашего поиска хватит, листаем через `offset`.
- Ещё с ноября 2024 для новых приложений закрыты `recommendations`, `audio-features`, `audio-analysis`, `related-artists`. Поэтому рекомендации и настроения строим без Spotify.
- **Июль 2026:** квота считается на аккаунт разработчика, а не на приложение. При превышении приходит 429 с `"reason": "QUOTA_EXCEEDED"`.
- **Redirect URI (с апреля 2025):** `localhost` запрещён; `http` разрешён только для loopback-IP (`http://127.0.0.1:PORT/...`), иначе только HTTPS. Про кастомные схемы (`mymusic://callback`) источники противоречат друг другу. План: сначала пробуем кастомную схему; если Spotify её отвергнет — loopback-редирект с крошечным HTTP-сервером внутри приложения на время входа (вариант для нативных приложений по RFC 8252).
- Авторизация: Authorization Code + **PKCE** (без client secret в APK). Scopes: `user-library-read`, `playlist-read-private`, `playlist-read-collaborative`.
- Остаются нужные нам (⚠️ сверить): `GET /me/playlists`, `GET /playlists/{id}/items`, `GET /me/tracks` (лайки), `GET /search?type=track`.

**План Б (без Premium или если API снова урежут):** выгрузка данных Spotify («Конфиденциальность» → «Скачать данные»). В архиве `YourLibrary.json` (лайки) и `Playlist*.json` (все твои плейлисты). Импорт идёт тем же конвейером, что и Takeout, без API вообще. ⚠️ Формат JSON сверим на твоём архиве. Поиск по Spotify в плане Б недоступен, но для добавления треков хватает поиска по YouTube Music и SoundCloud.

### Сопоставление Spotify → YouTube Music / SoundCloud (`core:domain` → `TrackMatcher`)
1. Запрос: `исполнитель + название` после очистки (`- Remastered 2011`, `(feat. X)` и т.п.).
2. Кандидаты: поиск YouTube Music с фильтром «песни» через NewPipe (топ 5–10). Если слабо — «клипы», затем SoundCloud.
3. Оценка: `0.45·сходство_названия + 0.35·сходство_исполнителя + 0.20·совпадение_длительности`.
   - Длительность: |Δ| ≤ 2 с → 1.0; ≤ 5 с → 0.8; ≤ 10 с → 0.5; > 15 с → 0.
   - Штраф за `live`, `cover`, `remix`, `karaoke`, `instrumental`, `sped up`, `nightcore`, `8D`, если этих слов нет в исходном названии. Бонус за «Topic»-каналы и официальные аудио.
4. Пороги: ≥ 0.85 — принимаем автоматически; 0.65–0.85 — играем лучшего кандидата, но помечаем `NEEDS_REVIEW` (экран «проверить сопоставления»); < 0.65 — «не найдено».
5. Результат кэшируется в `track_sources`, повторно не ищем. Частота запросов ограничена (2 потока, пауза 0,3–0,8 с), чтобы YouTube не включил «подтвердите, что вы не бот».
6. Тот же `TrackMatcher` используется для треков из Last.fm в бесконечном плейлисте.

Пороги и веса подберём на твоих реальных данных. Unit-тесты на наборе пар «Spotify-трек ↔ правильное видео» входят в этап 4.

---

## 8. Поиск (функция 4)
- **Локально:** FTS по `tracks_fts`, результаты мгновенно, по мере набора.
- **Онлайн:** параллельно опрашиваем источники (`SearchProvider`): YouTube Music (песни), YouTube (видео), SoundCloud — через NewPipe; Spotify — через API. Результаты по вкладкам; ошибка одного источника не ломает остальные.
- **«Добавить в библиотеку»:** upsert в `tracks` + `track_sources` (дубли ловятся по `UNIQUE(service, external_id)` и `match_key`). Для результата из Spotify сразу запускается сопоставление. Новый трек ставится в очередь на разметку жанров и настроений.

---

## 9. Умный рандомайзер (функция 5) — `SmartShuffle`
1. **Вес трека:** играл за последние 24 ч → 0.1; за неделю → 0.5; давно или никогда → 1.0. Лайк → ×1.5. Дизлайк → исключить (или ×0.1 — настройка).
2. **Взвешенная случайная перестановка** (Efraimidis–Spirakis: ключ `u^(1/w)`, сортировка по убыванию): свежее и давно не игравшее чаще оказывается в начале.
3. **Разнесение исполнителей:** жадный проход — берём лучший оставшийся трек, чей исполнитель не встречался среди последних K (K = min(5, число_исполнителей − 1)). Если такого нет, берём лучший доступный.
4. После этапа 5 — опционально «плавность»: не прыгать из спокойного в агрессивное подряд.
5. «Память» между сессиями даёт `last_played_at`: после прослушивания трек уходит в конец следующих перемешиваний.

Реализован как `ShuffleOrder` для ExoPlayer, поэтому исходный порядок сохраняется, а кнопка шаффла в шторке работает по этому алгоритму. Метод `cloneAndInsert` (добавление треков в очередь) распределяет новые треки по тем же правилам.

---

## 10. Жанры и настроения (функция 6)

### Словарь
- **Жанры:** ~25 канонических верхнего уровня (rock, pop, hip-hop, electronic, dance, r&b/soul, jazz, classical, metal, punk, indie/alternative, folk, country, blues, reggae, latin, soundtrack, ambient, lo-fi…) и поджанры с `parent_id`. Таблица соответствий для тегов Last.fm: `hip hop`, `rap`, `trap` → hip-hop и т.д.
- **Настроения (8):** энергичное, весёлое, спокойное/чилл, грустное/меланхоличное, мрачное/агрессивное, романтичное, мечтательное/атмосферное, эпичное. Плюс числа `energy` и `valence` (0..1): двумерная «карта настроений» точнее восьми ярлыков, и по ней удобно строить фильтры («спокойно, но не грустно»).

### Сравнение подходов
| Подход | Жанр | Настроение | Покрытие | Цена | Сложность |
|---|---|---|---|---|---|
| **Теги Last.fm** (`track.getTopTags` → `artist.getTopTags`) | хорошо для известной музыки | слабо: мало и шумно (`seen live`, `favorites`…) | плохо для нишевого, русскоязычного, SoundCloud | бесплатно (API-ключ) | низкая |
| **Нейросеть по названию и исполнителю** (+ теги Last.fm как подсказка) | хорошо для известного; для неизвестного — догадки | средне-хорошо, по знаниям о песне и артисте | любое, но может выдумывать — просим `confidence` и разрешаем «не знаю» | ≈ $2–5 разово за 3000 треков на Claude Opus 5.5; ≈ $0,1 на Claude Haiku 5.5 (расчёт ниже) | низкая-средняя |
| **ReccoBeats** (energy/valence/tempo по Spotify ID, без ключа) | нет | хорошо, если сервис работает | только треки, найденные в Spotify | бесплатно | низкая; ⚠️ надёжность под вопросом (жалобы разработчиков) |
| **Локальный анализ звука** (модели Essentia → TFLite) | средне-хорошо | лучший «объективный» сигнал по звуку | всё, что играет | бесплатно, но трафик (≈0,5–1 МБ/трек) и батарея | **высокая**: декодирование, точная копия препроцессинга Essentia, модели ~десятки МБ; лицензия моделей некоммерческая (для личного приложения допустимо) |

**Расчёт для нейросети** (цены Claude API на ноябрь 2026: Opus 5.5 — $4 / $20 за 1M входных/выходных токенов; Haiku 5.5 — $0,10 / $0,50). Пачка из 50 треков ≈ 4 тыс. входных токенов (словарь + треки) и ≈ 3 тыс. выходных (JSON + размышления модели). 3000 треков = 60 запросов ≈ 240 тыс. входных и 180 тыс. выходных токенов: **Opus 5.5 ≈ $4,6** (через Batch API со скидкой 50% — ≈ $2,3), **Haiku 5.5 ≈ $0,11**. Дальше — копейки за новые треки. Ответ строго по JSON-схеме (structured outputs), чтобы не было ошибок разбора. Модель выберешь ты на этапе 5. ⚠️ Подход к вызову из Android (официальный Java SDK или чистый HTTP) уточним там же.

**Рекомендация:** конвейер «Last.fm → нейросеть (с тегами Last.fm как подсказкой) → ручная правка». Анализ звука в план не включаю: самый дорогой по сложности, а прирост для личной библиотеки небольшой. ReccoBeats можно подключить экспериментом на этапе 5 для `energy/valence`, если сервис окажется живым.

⚠️ **ПРОВЕРИТЬ:** открыта ли регистрация API-ключей Last.fm в 2026 и какие лимиты (раньше в условиях было «не более 5 запросов в секунду с IP в среднем за 5 минут»). Из этой среды last.fm недоступен.

---

## 11. Бесконечный плейлист (функция 7) — `RadioEngine`

```
TasteProfile (веса тегов и исполнителей из библиотеки × частота прослушиваний × лайки + tag_affinity)
      │
      ├─ выбор «семян»: треки библиотеки из топ-тегов (или выбранного настроения/жанра), лайкнутые,
      │                 текущий трек
      ▼
Источники кандидатов (каждый — CandidateSource):
  1. Микс YouTube Music для семени (NewPipe, плейлист вида RDAMVM<videoId>)    ← основной
  2. Last.fm track.getSimilar(семя)                                             ← нужен TrackMatcher
  3. Last.fm tag.getTopTracks(топ-тег)                                          ← «разведка»
  4. Last.fm artist.getSimilar → популярные треки похожих исполнителей
      ▼
Фильтр: уже в библиотеке (по track_sources и match_key) · играло за последние N дней (play_events)
        · rating = −1 · исполнитель с affinity ниже порога · уже есть в текущей очереди/сессии
      ▼
Скоринг: вес источника + совпадение с тегами профиля + симпатия к исполнителю + новизна;
         разнообразие: не больше 2 треков одного исполнителя на порцию; ~70% «в точку», ~30% «разведка»
      ▼
Порция 10–15 треков → сопоставление (если нужно) → QueueManager.append
```

- **Подгрузка:** `Player.Listener.onMediaItemTransition` — если осталось ≤ 3 трека, в фоне собирается следующая порция.
- **«Нравится»:** `rating = +1`, симпатия к исполнителю +1, к его тегам +0,2; трек становится семенем следующей порции (эффект сразу). Опция «и добавить в библиотеку».
- **«Не нравится»:** `rating = −1`, мгновенный пропуск, исполнитель −1 (после двух дизлайков фактически в бане), теги −0,2. Ещё не сыгранные треки этого исполнителя и того же семени убираются из очереди.
- **Неявные сигналы:** пропуск в первые 30 с — слабый минус; дослушал — слабый плюс. Симпатии со временем затухают (множитель ~0,98 в день), чтобы вкус мог меняться.
- ⚠️ **ПРОВЕРИТЬ:** микс YouTube Music поддерживается в NewPipeExtractor (`YoutubeMixPlaylistExtractor`, префиксы `RDAMVM`/`RDCLAK` — видно в коде), но стабильность в текущей версии проверим на этапе 6. Запасной вариант — `relatedItems` из информации о треке.

---

## 12. Потоки данных (сводно)

```
[Takeout ZIP] ─SAF─► TakeoutParser ─► import_items ─► Enricher(NewPipe по videoId) ─► tracks + track_sources
                                                                                     └─► TaggingWorker
[Spotify API / выгрузка] ─► LibraryProvider ─► import_items ─► MatchWorker(TrackMatcher) ─► tracks + track_sources
[UI] ─MediaController─► PlaybackService/ExoPlayer ─► CacheDataSource ─► ResolvingDataSource
                                                      └─► PlaybackUrlResolver ─► StreamResolverChain ─► NewPipe
[Плеер] ─события─► play_events, last_played_at, rating ─► TasteProfile ─► RadioEngine ─► очередь
[Этап 7] WorkManager(периодически) ─► LibraryProvider.likedTracks() ─► diff со снимком ─► import_items
```

---

## 13. Ключи и секреты
- Хранятся в `local.properties` (не в git) → `BuildConfig`: `SPOTIFY_CLIENT_ID`, `LASTFM_API_KEY`, `ANTHROPIC_API_KEY`; для Google — OAuth client типа Android (по имени пакета и SHA-1, без секрета).
- Ключ внутри APK можно извлечь. Для личного приложения это допустимо, но в консоли Anthropic стоит поставить лимит расходов.
- Пошаговые инструкции (Google Cloud, Spotify Developer, Last.fm, Anthropic Console) — в тех этапах, где ключ впервые понадобится.

---

## 14. Сводка неопределённостей ⚠️
1. **NewPipeExtractor в ноябре 2026** — отдаёт ли аудио без PO-токена на твоём устройстве (проверка на этапе 1).
2. **Формат Takeout** (имена и заголовки CSV, локализация, есть ли лайки) — нужен твой архив.
3. **Spotify Dev Mode** — точный список доступных эндпоинтов, ограничения на чужие плейлисты, кастомная схема redirect URI, наличие Premium.
4. **Формат выгрузки данных Spotify** (для плана Б).
5. **Media3:** точная последняя версия и API кастомных кнопок в шторке; `onPlaybackResumption`.
6. **HLS у SoundCloud** и ленивый резолв.
7. **Last.fm:** статус регистрации ключей и лимиты в 2026.
8. **ReccoBeats:** живой ли сервис.
9. **Google OAuth:** refresh-токен в режиме Testing живёт 7 дней. Для этапа 7 нужен статус «In production» (с предупреждением «приложение не проверено» для неверифицированного приложения) — проверим на этапе 7.
