package dev.bogjot.music.domain

import kotlin.random.Random

/**
 * «Умное» перемешивание:
 * - текущий трек остаётся первым;
 * - один исполнитель не играет два раза подряд (если это вообще возможно);
 * - недавно игравшие треки уходят в конец.
 */
object SmartShuffle {

    /**
     * Порядок индексов (перестановка 0 until artists.size), начиная с [current].
     * [artists] — исполнитель каждого трека, [recent] — индексы недавно игравших.
     */
    fun order(artists: List<String>, current: Int, recent: Set<Int>, random: Random = Random.Default): IntArray {
        val n = artists.size
        if (n == 0) return IntArray(0)
        val start = current.coerceIn(0, n - 1)
        val keys = artists.map { TextNormalizer.normalize(TextNormalizer.primaryArtist(it)) }
        val others = (0 until n).filter { it != start }.shuffled(random)
        val (old, fresh) = others.partition { it in recent }

        val result = ArrayList<Int>(n)
        result += start
        spread(fresh, keys, result, random)
        spread(old, keys, result, random)
        return result.toIntArray()
    }

    /**
     * Раскладывает [items] так, чтобы исполнители не шли подряд: каждый раз берём исполнителя,
     * у которого осталось больше всего треков (но не того, кто играл только что).
     */
    private fun spread(items: List<Int>, keys: List<String>, out: MutableList<Int>, random: Random) {
        val byArtist = items.groupBy { keys[it] }.mapValues { it.value.toMutableList() }.toMutableMap()
        while (byArtist.isNotEmpty()) {
            val last = out.lastOrNull()?.let { keys[it] }
            val candidates = byArtist.keys.filter { it != last || it.isEmpty() }.ifEmpty { byArtist.keys.toList() }
            val most = candidates.maxOf { byArtist.getValue(it).size }
            val artist = candidates.filter { byArtist.getValue(it).size == most }.random(random)
            val list = byArtist.getValue(artist)
            out += list.removeAt(random.nextInt(list.size))
            if (list.isEmpty()) byArtist.remove(artist)
        }
    }
}
