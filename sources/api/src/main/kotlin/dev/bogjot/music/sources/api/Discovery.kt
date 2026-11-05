package dev.bogjot.music.sources.api

/** Где искать музыку. */
enum class SearchSource(val title: String) {
    YOUTUBE_MUSIC("YouTube Music"),
    YOUTUBE("YouTube"),
    SOUNDCLOUD("SoundCloud"),

    /** Клипы в YouTube Music (для подбора версий; в поиске отдельной вкладкой не показываем). */
    YOUTUBE_MUSIC_VIDEOS("Клипы YouTube Music"),
}

/** Поиск треков во внешнем сервисе. Результаты сразу можно играть: url = адрес трека. */
interface SearchProvider {
    suspend fun search(query: String, source: SearchSource): List<RemoteTrack>
}

/** Похожие треки (то, что сервис советует после этого трека). */
interface RelatedProvider {
    suspend fun related(url: String): List<RemoteTrack>

    /** «Радио» YouTube Music по треку — бесконечная подборка похожего. */
    suspend fun radio(url: String): List<RemoteTrack>
}

/** Трек, полученный по ссылке. Spotify-треки нельзя играть напрямую — для них ищется пара на YouTube. */
data class LinkedTrack(
    val origin: ExternalRef,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long?,
    val artworkUrl: String?,
    /** true — [origin].url можно сразу отдать плееру (YouTube, SoundCloud). */
    val playable: Boolean,
)

/** Что лежит по ссылке: один трек, плейлист или альбом. */
data class LinkedCollection(
    val kind: Kind,
    /** Название плейлиста или альбома; для одиночного трека — null. */
    val title: String?,
    val tracks: List<LinkedTrack>,
    /** Сервис отдал не все треки (например, Spotify без входа показывает только первые 100). */
    val truncated: Boolean = false,
    /**
     * Постоянный адрес плейлиста. Если плейлист с таким адресом уже есть в библиотеке,
     * повторное добавление дополняет его новыми треками, а не создаёт копию.
     */
    val canonicalUrl: String? = null,
) {
    enum class Kind { TRACK, PLAYLIST, ALBUM }
}

/** Открывает ссылки на треки, плейлисты и альбомы. */
interface LinkResolver {
    fun supportsLink(input: String): Boolean
    suspend fun resolveLink(input: String): LinkedCollection
}
