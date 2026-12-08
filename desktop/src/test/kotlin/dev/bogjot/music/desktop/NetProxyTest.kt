package dev.bogjot.music.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

class NetProxyTest {
    @Test
    fun parsesAddresses() {
        assertEquals(NetProxy.Manual(NetProxy.Kind.SOCKS, "127.0.0.1", 10808), NetProxy.parse("127.0.0.1:10808"))
        assertEquals(NetProxy.Manual(NetProxy.Kind.SOCKS, "127.0.0.1", 10808), NetProxy.parse(" socks5://127.0.0.1:10808 "))
        assertEquals(NetProxy.Manual(NetProxy.Kind.HTTP, "127.0.0.1", 2080), NetProxy.parse("http://127.0.0.1:2080/"))
        assertNull(NetProxy.parse("127.0.0.1"))
        assertNull(NetProxy.parse("127.0.0.1:99999"))
        assertNull(NetProxy.parse(""))
    }

    @Test
    fun explainsBlockedConnection() {
        assertTrue("Подключение" in NetProxy.explain("Проблема с сетью: Remote host terminated the handshake"))
        assertEquals("Звук не найден (404)", NetProxy.explain("Звук не найден (404)"))
    }

    @Test
    fun manualProxyCarriesRequestsButNotLocalhost() {
        val server = ServerSocket(0)
        var firstLine: String? = null
        val t = thread {
            server.accept().use { c -> firstLine = c.getInputStream().bufferedReader().readLine() }
        }
        NetProxy.install()
        try {
            NetProxy.setManual(NetProxy.Manual(NetProxy.Kind.HTTP, "127.0.0.1", server.localPort))
            val client = okhttp3.OkHttpClient.Builder().callTimeout(5, java.util.concurrent.TimeUnit.SECONDS).build()
            runCatching { client.newCall(okhttp3.Request.Builder().url("https://www.youtube.com/").build()).execute().close() }
            t.join(5_000)
            assertEquals("CONNECT www.youtube.com:443 HTTP/1.1", firstLine)
            // Свой сервер для ffmpeg (127.0.0.1) — всегда напрямую.
            assertEquals(listOf(java.net.Proxy.NO_PROXY), java.net.ProxySelector.getDefault().select(java.net.URI("http://127.0.0.1:5555/s/x")))
            assertEquals("http://127.0.0.1:${server.localPort}", NetProxy.forFfmpeg())
        } finally {
            NetProxy.setManual(null)
            server.close()
        }
    }
}
