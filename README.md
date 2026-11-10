# Music

Личное Android-приложение, которое объединяет YouTube Music, Spotify и SoundCloud: одна библиотека, один фоновый плеер, умные подборки.

Kotlin · Jetpack Compose · Room · Media3 (ExoPlayer) · NewPipeExtractor.

- [Архитектура](docs/ARCHITECTURE.md)
- [План работ по этапам](docs/ROADMAP.md)

Статус: этап 1 — фоновый плеер. Готовая сборка: страница **Releases → «Свежая сборка»** (файл Music.apk).

## Версия для ПК (Windows)

Там же, на странице «Свежая сборка»: **Music-PC-Setup.msi** (установщик) или **Music-PC.zip**
(распакуйте и запустите `Music.exe`). Модуль `desktop`: Compose Multiplatform, те же источники
(`sources:*`) и подбор пар (`core:domain`), что у телефона. Своё — интерфейс, библиотека в JSON
(`%APPDATA%\BogJot Music\library.json`) и плеер: звук разбирает ffmpeg (лежит рядом с программой),
играет Java Sound; к YouTube ffmpeg ходит через локальный сервер `StreamProxy` (запросы, как у телефона).
Скачанные песни — MP3 с обложкой в «Музыка\BogJot Music».

Снимки экранов без Windows: `./gradlew :desktop:test -Pscreenshots=true` (картинки в `desktop/build/screenshots`).
