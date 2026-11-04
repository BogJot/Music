package dev.bogjot.music.domain

import dev.bogjot.music.sources.api.ExternalRef
import dev.bogjot.music.sources.api.RemoteTrack
import dev.bogjot.music.sources.api.ServiceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatcherTest {

    private fun candidate(title: String, artist: String, seconds: Long?) = RemoteTrack(
        ref = ExternalRef(ServiceId.YOUTUBE_MUSIC, title, "https://music.youtube.com/watch?v=x"),
        title = title,
        artist = artist,
        durationMs = seconds?.times(1000),
        artworkUrl = null,
    )

    @Test
    fun normalizesCyrillicAndCase() {
        assertEquals("ежик в тумане", TextNormalizer.normalize("Ёжик в Тумане!"))
    }

    @Test
    fun coreTitleDropsDecorations() {
        assertEquals("yesterday", TextNormalizer.coreTitle("Yesterday - Remastered 2009"))
        assertEquals("song", TextNormalizer.coreTitle("Song (feat. Someone)"))
    }

    @Test
    fun exactSongScoresHigh() {
        val score = TrackMatcher.score("Группа крови", "Кино", 286_000, candidate("Группа крови", "Кино", 287))
        assertTrue("score=$score", score >= TrackMatcher.CONFIDENT_SCORE)
    }

    @Test
    fun liveVersionIsPenalised() {
        val studio = TrackMatcher.score("Song", "Band", 200_000, candidate("Song", "Band", 200))
        val live = TrackMatcher.score("Song", "Band", 200_000, candidate("Song (Live)", "Band", 260))
        assertTrue("studio=$studio live=$live", studio > live + 0.3)
    }

    @Test
    fun artistInVideoTitleCounts() {
        val score = TrackMatcher.score("Song", "Band", 200_000, candidate("Band - Song", "BandVEVO", 201))
        assertTrue("score=$score", score >= TrackMatcher.CONFIDENT_SCORE)
    }

    @Test
    fun differentSongScoresLow() {
        val score = TrackMatcher.score("Song", "Band", 200_000, candidate("Other thing", "Somebody", 340))
        assertTrue("score=$score", score < TrackMatcher.MIN_SCORE)
    }
}
