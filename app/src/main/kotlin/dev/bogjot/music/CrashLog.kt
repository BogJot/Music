package dev.bogjot.music

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Запоминает, почему приложение закрылось с ошибкой, чтобы при следующем запуске показать это
 * пользователю (он может скопировать текст и прислать разработчику).
 *
 * Ошибки в коде приложения ловятся сразу и сохраняются целиком. Сбои внутри системы (видеочип,
 * кодеки), нехватку памяти и зависания Android запоминает сам — их берём из истории завершений.
 */
object CrashLog {
    private const val FILE = "last_crash.txt"
    private const val PREFS = "crash_log"
    private const val SEEN = "seen_exit_ms"

    /** Сбои старше этого не показываем (например, при первом запуске после обновления). */
    private const val MAX_AGE_MS = 3L * 24 * 60 * 60 * 1000

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                File(app.filesDir, FILE).writeText(
                    header(app, System.currentTimeMillis()) +
                        "Тип: ошибка в приложении (поток «${thread.name}»)\n\n" +
                        Log.getStackTraceString(error).take(MAX_TEXT),
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Отчёт о последнем сбое, если он ещё не показан (после вызова больше не вернётся). */
    fun takeReport(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seen = prefs.getLong(SEEN, 0L)
        val exits = runCatching {
            context.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(context.packageName, 0, 10)
        }.getOrDefault(emptyList())
        val latest = exits.maxOfOrNull { it.timestamp } ?: 0L
        if (latest > seen) prefs.edit().putLong(SEEN, latest).apply()

        val file = File(context.filesDir, FILE)
        if (file.exists()) {
            val text = runCatching { file.readText() }.getOrNull()
            file.delete()
            if (!text.isNullOrBlank()) return text
        }
        // Своя запись есть только у ошибок в коде; остальное — из истории Android.
        val now = System.currentTimeMillis()
        val exit = exits
            .filter { it.timestamp > seen && now - it.timestamp < MAX_AGE_MS && it.reason in REPORTED }
            // Выгрузку из памяти в фоне Android делает со всеми приложениями — это не сбой.
            .filter { it.reason !in MEMORY || it.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE }
            .maxByOrNull { it.timestamp }
            ?: return null
        return header(context, exit.timestamp) + describe(exit)
    }

    private val REPORTED = setOf(
        ApplicationExitInfo.REASON_CRASH,
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
    )

    private val MEMORY = setOf(
        ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
    )

    private fun describe(exit: ApplicationExitInfo): String {
        val kind = when (exit.reason) {
            ApplicationExitInfo.REASON_CRASH -> "ошибка в приложении"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "сбой внутри системы (нативный)"
            ApplicationExitInfo.REASON_ANR -> "приложение зависло"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "телефону не хватило памяти"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "слишком большая нагрузка"
            else -> "не запустилось"
        }
        val out = StringBuilder()
        out.append("Тип: ").append(kind).append(" (reason ").append(exit.reason).append(")\n")
        exit.description?.let { out.append("Описание: ").append(it).append('\n') }
        out.append("Память: ").append(exit.pss / 1024).append(" МБ (pss), ")
            .append(exit.rss / 1024).append(" МБ (rss)\n")
        val trace = runCatching { exit.traceInputStream?.use { it.readBytes() } }.getOrNull()
        if (trace != null && trace.isNotEmpty()) {
            out.append('\n')
            if (exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                // Отчёт о нативном сбое — двоичный; берём из него читаемые строки (сигнал, функции, библиотеки).
                out.append(readableStrings(trace))
            } else {
                out.append(String(trace, Charsets.UTF_8).take(MAX_TEXT))
            }
        }
        return out.toString().take(MAX_TEXT)
    }

    /** Читаемые куски двоичного отчёта: строки из букв, цифр и знаков длиной от 6 символов. */
    private fun readableStrings(bytes: ByteArray): String {
        val out = StringBuilder()
        val run = StringBuilder()
        var lines = 0
        fun flush() {
            if (run.length >= 6 && lines < MAX_LINES) {
                out.append(run).append('\n')
                lines++
            }
            run.setLength(0)
        }
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 0x20..0x7E) run.append(c.toChar()) else flush()
        }
        flush()
        return out.toString()
    }

    private fun header(context: Context, time: Long): String {
        val version = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.versionName} (${info.longVersionCode})"
        }.getOrDefault("?")
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(time))
        return "Музыка $version\n" +
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}\n" +
            "Когда: $date\n"
    }

    private const val MAX_TEXT = 12_000
    private const val MAX_LINES = 150
}
