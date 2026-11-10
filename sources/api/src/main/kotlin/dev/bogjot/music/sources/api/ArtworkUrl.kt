package dev.bogjot.music.sources.api

/**
 * Ссылки на обложки нужного размера.
 *
 * Сервисы отдают обложки маленькими (YouTube Music — 60×60 или 120×120), но размер у всех
 * задаётся прямо в адресе картинки. Меняем его на нужный, вместо того чтобы растягивать
 * маленькую картинку.
 */
object ArtworkUrl {

    /** Размер для больших обложек (экран плеера, уведомление). */
    const val LARGE = 1200

    private val googleSize = Regex("""=([swh]\d+[^/=]*)$""")
    private val soundCloudSize = Regex("""-(large|small|tiny|badge|crop|t\d+x\d+)\.(jpg|jpeg|png)$""")
    private val ytimgSmall = Regex("""/(default|mqdefault|hqdefault|sddefault)\.jpg$""")

    /** Spotify: id картинки начинается с кода размера (64, 300, 640 и 1000 px). */
    private const val SPOTIFY_640 = "ab67616d0000b273"
    private const val SPOTIFY_1000 = "ab67616d000082c1"

    /** Самый большой размер, который просим для видео. */
    private const val HUGE = 2048
    private val spotifySmall = listOf("ab67616d00004851", "ab67616d00001e02")

    private val ytimgId = Regex("""ytimg\.com/vi(?:_webp)?/([A-Za-z0-9_-]{6,})/""")
    private val spotifyAny = Regex("""ab67616d0000[0-9a-f]{4}""")

    /** Обложка — кадр из видео YouTube (бывает с чёрными полосами сверху и снизу). */
    fun isVideoFrame(url: String?): Boolean = url != null && "ytimg.com" in url

    /**
     * Адреса той же обложки — от самой большой к меньшим. Самых больших у сервиса может не
     * оказаться (например, maxresdefault у старых видео YouTube), поэтому пробовать по порядку.
     * Для видео: обложка в кадре должна быть чёткой, даже если на экране телефона хватило бы меньшей.
     */
    fun candidates(url: String?): List<String> {
        if (url.isNullOrBlank()) return emptyList()
        val list = ArrayList<String>()
        when {
            ("googleusercontent.com" in url || "ggpht.com" in url) && googleSize.containsMatchIn(url) ->
                list += url.replace(googleSize, "=w$HUGE-h$HUGE-l90-rj")
            "sndcdn.com" in url && soundCloudSize.containsMatchIn(url) -> {
                list += url.replace(soundCloudSize, "-original.$2")
                list += url.replace(soundCloudSize, "-t500x500.$2")
            }
            "ytimg.com" in url -> ytimgId.find(url)?.groupValues?.get(1)?.let { id ->
                list += "https://i.ytimg.com/vi/$id/maxresdefault.jpg"
                list += "https://i.ytimg.com/vi/$id/hq720.jpg"
                list += "https://i.ytimg.com/vi/$id/sddefault.jpg"
            }
            "i.scdn.co" in url && spotifyAny.containsMatchIn(url) -> {
                list += url.replaceFirst(spotifyAny, SPOTIFY_1000)
                list += url.replaceFirst(spotifyAny, SPOTIFY_640)
            }
        }
        sized(url, LARGE)?.let { list += it }
        list += url
        if ("ytimg.com" in url) ytimgId.find(url)?.groupValues?.get(1)?.let { list += "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
        return list.distinct()
    }

    /** Адрес той же обложки размером примерно [px]×[px] (или больше, если меньше сервис не даёт). */
    fun sized(url: String?, px: Int): String? {
        if (url.isNullOrBlank()) return url
        val size = px.coerceIn(60, LARGE)
        return when {
            // lh3.googleusercontent.com, yt3.ggpht.com: «…=w60-h60-l90-rj».
            "googleusercontent.com" in url || "ggpht.com" in url ->
                if (googleSize.containsMatchIn(url)) url.replace(googleSize, "=w$size-h$size-l90-rj") else url
            // SoundCloud: «…-large.jpg» (100 px) → «…-t500x500.jpg» (больше SoundCloud не даёт).
            "sndcdn.com" in url -> url.replace(soundCloudSize, "-t500x500.$2")
            // YouTube-видео: hqdefault (480 px) есть всегда, maxresdefault — не всегда.
            "ytimg.com" in url && '?' !in url && size > 200 -> url.replace(ytimgSmall, "/hqdefault.jpg")
            "i.scdn.co" in url && size > 300 -> spotifySmall.fold(url) { u, small -> u.replace(small, SPOTIFY_640) }
            else -> url
        }
    }
}
