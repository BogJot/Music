package dev.bogjot.music.desktop

import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * Через что программа выходит в интернет.
 *
 * Многие VPN-программы (v2rayN, Hiddify, Nekoray, Clash и т. п.) работают как «системный прокси» —
 * браузер его видит, а программы на Java по умолчанию нет и идут к YouTube напрямую (там, где
 * YouTube режут, соединение рвётся: «Remote host terminated the handshake»). Поэтому:
 * 1) берём прокси из настроек Windows;
 * 2) можно указать прокси вручную (адрес из настроек VPN-программы) — он важнее.
 * Меняется на лету, без перезапуска.
 */
object NetProxy {
    enum class Kind { HTTP, SOCKS }

    data class Manual(val kind: Kind, val host: String, val port: Int) {
        override fun toString() = "${if (kind == Kind.HTTP) "http" else "socks5"}://$host:$port"
    }

    @Volatile var manual: Manual? = null
        private set

    private var system: ProxySelector? = null
    private val file: File by lazy { File(AppDirs.data, "proxy.txt") }

    /** Вызывать первым делом в main — до любых сетевых запросов. */
    fun install() {
        System.setProperty("java.net.useSystemProxies", "true")
        system = ProxySelector.getDefault()
        manual = runCatching { parse(file.readText()) }.getOrNull()
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI): List<Proxy> {
                val host = uri.host.orEmpty()
                if (host == "localhost" || host.startsWith("127.") || host == "::1") return listOf(Proxy.NO_PROXY)
                manual?.let { return listOf(it.toProxy()) }
                return runCatching { system?.select(uri) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: listOf(Proxy.NO_PROXY)
            }

            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
                runCatching { system?.connectFailed(uri, sa, ioe) }
            }
        })
    }

    /** Сохранить ручной прокси (null — брать из Windows). */
    fun setManual(value: Manual?) {
        manual = value
        runCatching { if (value == null) file.delete() else file.writeText(value.toString()) }
    }

    /** Прокси из настроек Windows (для подсказки на экране) или null. */
    fun systemProxy(): String? = runCatching {
        system?.select(URI("https://www.youtube.com/"))?.firstOrNull { it.type() != Proxy.Type.DIRECT }?.let { p ->
            val a = p.address() as? InetSocketAddress
            "${if (p.type() == Proxy.Type.HTTP) "http" else "socks5"}://${a?.hostString}:${a?.port}"
        }
    }.getOrNull()

    /** Прокси для ffmpeg (он умеет только HTTP-прокси) или null. */
    fun forFfmpeg(): String? {
        val p = ProxySelector.getDefault().select(URI("https://www.youtube.com/")).firstOrNull() ?: return null
        if (p.type() != Proxy.Type.HTTP) return null
        val a = p.address() as? InetSocketAddress ?: return null
        return "http://${a.hostString}:${a.port}"
    }

    /** «127.0.0.1:10808», «socks5://127.0.0.1:10808», «http://127.0.0.1:2080». */
    fun parse(text: String): Manual? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val kind = when {
            t.startsWith("socks", ignoreCase = true) -> Kind.SOCKS
            t.startsWith("http", ignoreCase = true) -> Kind.HTTP
            else -> null
        }
        val rest = t.substringAfter("://")
        val host = rest.substringBeforeLast(':').trim().ifEmpty { return null }
        val port = rest.substringAfterLast(':').trim().trimEnd('/').toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        return Manual(kind ?: Kind.SOCKS, host, port)
    }

    private fun Manual.toProxy() = Proxy(if (kind == Kind.HTTP) Proxy.Type.HTTP else Proxy.Type.SOCKS, InetSocketAddress.createUnresolved(host, port))

    /** Понятное объяснение сетевой ошибки. */
    fun explain(message: String): String {
        val m = message.lowercase()
        val blocked = listOf("handshake", "connection reset", "timed out", "timeout", "unexpected end of stream", "failed to connect", "connection refused")
        return if (blocked.any { it in m }) {
            "YouTube не отвечает напрямую ($message). Если он у вас открывается только через VPN — нажмите «Подключение» слева"
        } else message
    }
}
