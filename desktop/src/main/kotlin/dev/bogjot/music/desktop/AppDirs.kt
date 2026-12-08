package dev.bogjot.music.desktop

import java.io.File

/** Где версия для ПК хранит свои файлы. */
object AppDirs {
    private val windows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
    private val home = File(System.getProperty("user.home"))

    /** Библиотека и настройки: %APPDATA%\BogJot Music (на Linux — ~/.local/share/bogjot-music). */
    val data: File by lazy {
        val dir = if (windows) {
            File(System.getenv("APPDATA") ?: home.path, "BogJot Music")
        } else {
            File(home, ".local/share/bogjot-music")
        }
        dir.apply { mkdirs() }
    }

    /** Временные файлы и обложки: %LOCALAPPDATA%\BogJot Music\cache. */
    val cache: File by lazy {
        val dir = if (windows) {
            File(System.getenv("LOCALAPPDATA") ?: data.path, "BogJot Music/cache")
        } else {
            File(home, ".cache/bogjot-music")
        }
        dir.apply { mkdirs() }
    }

    /** Скачанные песни (MP3): папка «Музыка» пользователя → BogJot Music. */
    val music: File by lazy { File(File(home, "Music"), "BogJot Music").apply { mkdirs() } }

    val isWindows: Boolean get() = windows
}

/** Где лежит ffmpeg: рядом с программой (кладёт сборка) или в системе. */
object Ffmpeg {
    val path: String? by lazy {
        val name = if (AppDirs.isWindows) "ffmpeg.exe" else "ffmpeg"
        val bundled = System.getProperty("compose.application.resources.dir")?.let { File(it, name) }
        when {
            bundled != null && bundled.isFile -> bundled.path
            onPath(name) -> name
            else -> null
        }
    }

    private fun onPath(name: String): Boolean =
        System.getenv("PATH").orEmpty().split(File.pathSeparator).any { dir -> File(dir, name).let { it.isFile && it.canExecute() } }
}

/** Журнал ошибок звука (log.txt в папке программы) — по нему видно, почему песня не играла. */
object AppLog {
    private val file: File by lazy { File(AppDirs.data, "log.txt") }
    private val time = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    @Synchronized
    fun write(message: String) {
        runCatching {
            if (file.length() > MAX_BYTES) file.writeText(file.readLines().takeLast(200).joinToString("\n", postfix = "\n"))
            file.appendText("${java.time.LocalDateTime.now().format(time)}  $message\n")
        }
    }

    val path: String get() = file.path

    private const val MAX_BYTES = 256 * 1024
}
