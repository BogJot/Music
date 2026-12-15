package dev.bogjot.music.domain

/**
 * Сколько реально звучал каждый трек — для честных «минут с музыкой» (пропущенная через 5 секунд
 * песня не должна считаться за все свои 3 минуты).
 *
 * Время идёт по часам [now], пока плеер играет. Когда трек сменился (или плеер закрывается —
 * [finish]), набранное время отдаётся в [report]. Замена того же трека (свежая ссылка на звук,
 * ключ тот же) — продолжение того же прослушивания; повтор трека — новое.
 */
class ListenTimer<T : Any>(
    private val key: (T) -> String,
    private val now: () -> Long,
    private val report: (item: T, listenedMs: Long) -> Unit,
) {
    private var item: T? = null
    private var playingSince: Long? = null
    private var accumulated = 0L

    /** Плеер начал или перестал играть [current]. */
    fun setPlaying(current: T?, isPlaying: Boolean) {
        if (current != null && (item == null || key(current) != key(item!!))) switchTo(current, newListen = false)
        val t = now()
        if (isPlaying) {
            if (playingSince == null) playingSince = t
        } else {
            playingSince?.let { accumulated += (t - it).coerceAtLeast(0) }
            playingSince = null
        }
    }

    /**
     * Теперь текущий — [next]. [newListen] — тот же трек начался заново (повтор), а не просто
     * заменили ссылку на звук.
     */
    fun switchTo(next: T?, newListen: Boolean) {
        val old = item
        if (old != null && next != null && key(old) == key(next) && !newListen) {
            item = next
            return
        }
        val wasPlaying = playingSince != null
        flush()
        item = next
        if (wasPlaying && next != null) playingSince = now()
    }

    /** Плеер закрывается: отдать то, что набралось. */
    fun finish() {
        flush()
        item = null
    }

    private fun flush() {
        val t = now()
        playingSince?.let { accumulated += (t - it).coerceAtLeast(0) }
        playingSince = null
        val done = item
        val ms = accumulated
        accumulated = 0
        if (done != null && ms >= MIN_REPORT_MS) report(done, ms)
    }

    companion object {
        /** Меньше секунды — случайное нажатие, не считаем. */
        const val MIN_REPORT_MS = 1_000L
    }
}
