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

    /** Spotify: id картинки начинается с кода размера (64, 300 и 640 px). */
    private const val SPOTIFY_640 = "ab67616d0000b273"
    private val spotifySmall = listOf("ab67616d00004851", "ab67616d00001e02")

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
