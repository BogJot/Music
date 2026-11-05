package dev.bogjot.music.sources.ytm

import dev.bogjot.music.sources.api.SourceException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.MessageDigest

/**
 * Запросы к внутреннему API сайта music.youtube.com (`youtubei/v1/…`, клиент WEB_REMIX) —
 * как у самого сайта и открытых приложений (Metrolist, ytmusicapi).
 * С [auth] = true запрос идёт от имени вошедшего пользователя, иначе — как у гостя.
 */
class InnerTube(
    private val client: OkHttpClient,
    private val session: () -> YtmSession?,
    private val hl: String = "ru",
    private val gl: String = "RU",
) {
    /** Данные «гостя» со страницы сайта: без них часть ответов бывает пустой. */
    @Volatile private var guest: Pair<String?, String?>? = null

    fun signedInSession(): YtmSession? = session()?.takeIf { it.sapisid != null }

    /** Выполняется в фоновом потоке. Бросает [SourceException]. */
    fun post(endpoint: String, auth: Boolean, fill: JsonObjectBuilder.() -> Unit): JsonElement {
        val s = if (auth) signedInSession() ?: throw SourceException.Account(YtmAccount.NOT_SIGNED_IN) else null
        val (guestVisitor, guestVersion) = if (s == null) guestData() else (null to null)
        val version = s?.clientVersion?.takeIf { it.isNotBlank() } ?: guestVersion ?: DEFAULT_CLIENT_VERSION
        val visitor = s?.visitorData ?: guestVisitor

        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", version)
                    put("hl", hl)
                    put("gl", gl)
                    visitor?.let { put("visitorData", it) }
                }
                putJsonObject("user") {
                    s?.dataSyncId?.takeIf { it.isNotBlank() }?.let { put("onBehalfOfUser", it) }
                }
            }
            fill()
        }
        val request = Request.Builder()
            .url("$ORIGIN/youtubei/v1/$endpoint?prettyPrint=false")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "$hl-$gl,$hl;q=0.9")
            .header("Origin", ORIGIN)
            .header("X-Origin", ORIGIN)
            .header("Referer", "$ORIGIN/")
            .header("X-Goog-Api-Format-Version", "1")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", version)
            .apply { visitor?.let { header("X-Goog-Visitor-Id", it) } }
            .apply {
                if (s != null) {
                    header("X-Goog-AuthUser", s.authUser)
                    header("Cookie", s.cookie)
                    header("Authorization", sapisidHash(s.sapisid!!))
                }
            }
            .build()

        val text = try {
            client.newCall(request).execute().use { response ->
                if (auth && (response.code == 401 || response.code == 403)) {
                    throw SourceException.Account(YtmAccount.SESSION_EXPIRED)
                }
                if (!response.isSuccessful) throw IOException("YouTube Music ответил ${response.code}")
                response.body?.string().orEmpty()
            }
        } catch (e: SourceException) {
            throw e
        } catch (e: IOException) {
            throw SourceException.Network(e)
        }
        return runCatching { json.parseToJsonElement(text) }
            .getOrElse { throw SourceException.ExtractorBroken("непонятный ответ YouTube Music", it) }
    }

    /** VISITOR_DATA и версия клиента с главной страницы сайта (один раз; при ошибке — без них). */
    private fun guestData(): Pair<String?, String?> {
        guest?.let { return it }
        val result = runCatching {
            val request = Request.Builder()
                .url("$ORIGIN/")
                .header("User-Agent", USER_AGENT)
                .header("Accept-Language", "$hl-$gl,$hl;q=0.9")
                // Согласие на cookie (иначе в Европе вместо сайта открывается страница согласия).
                .header("Cookie", "SOCS=CAI")
                .build()
            client.newCall(request).execute().use { r -> r.body?.string().orEmpty() }
        }.getOrNull().orEmpty()
        val visitor = Regex(""""VISITOR_DATA":"([^"]+)"""").find(result)?.groupValues?.get(1)
        val version = Regex(""""INNERTUBE_CLIENT_VERSION":"([^"]+)"""").find(result)?.groupValues?.get(1)
        val data = visitor to version
        if (visitor != null) guest = data
        return data
    }

    companion object {
        const val ORIGIN = "https://music.youtube.com"

        /** Как у сайта; обычно берётся точная версия со страницы, это — запасная. */
        const val DEFAULT_CLIENT_VERSION = "1.20260707.12.00"
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

        private val json = Json { ignoreUnknownKeys = true }

        /** Заголовок авторизации, как его считает сайт: SHA-1 от «время SAPISID origin». */
        fun sapisidHash(sapisid: String, nowSeconds: Long = System.currentTimeMillis() / 1000): String {
            val digest = MessageDigest.getInstance("SHA-1").digest("$nowSeconds $sapisid $ORIGIN".toByteArray())
            return "SAPISIDHASH ${nowSeconds}_" + digest.joinToString("") { "%02x".format(it) }
        }
    }
}
