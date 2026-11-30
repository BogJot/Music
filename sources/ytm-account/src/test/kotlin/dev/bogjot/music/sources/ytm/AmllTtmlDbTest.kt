package dev.bogjot.music.sources.ytm

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class AmllTtmlDbTest {
    private val index = """
        {"metadata":[["album",["Test"]],["artists",["Some Band"]],["musicName",["Hello World"]],["ttmlAuthorGithub",["1"]]],"rawLyricFile":"100-1-aaa.ttml"}
        {"metadata":[["artists",["Other Band"]],["musicName",["Another Song"]]],"rawLyricFile":"200-1-bbb.ttml"}
        {"metadata":[["artists",["Some Band"]],["musicName",["Long Song"]]],"rawLyricFile":"300-1-ccc.ttml"}
        broken line
    """.trimIndent()

    private val ttml = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:amll="http://www.example.com/ns/amll"><head><metadata>
        <amll:meta key="musicName" value="Hello World"/><amll:meta key="artists" value="Some Band"/></metadata></head>
        <body dur="3:20.000"><div><p begin="1.0" end="3.0"><span begin="1.0" end="2.0">Hel</span><span begin="2.0" end="3.0">lo</span> <span begin="3.5" end="4.0">world</span></p></div></body></tt>
    """.trimIndent()

    private val longTtml = ttml.replace("3:20.000", "9:59.000")

    /** Фальшивый «сервер»: отдаёт список и файлы из памяти и считает запросы. */
    private class Fake(val files: Map<String, String>) : Interceptor {
        val requests = ArrayList<String>()
        override fun intercept(chain: Interceptor.Chain): Response {
            val url = chain.request().url.toString()
            requests += url
            val path = url.removePrefix("http://fake/")
            val body = files[path]
            return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(if (body != null) 200 else 404).message("x")
                .body((body ?: "").toResponseBody("text/plain".toMediaType())).build()
        }
    }

    private fun db(fake: Fake, dir: java.io.File = Files.createTempDirectory("amll").toFile()) =
        AmllTtmlDb(OkHttpClient.Builder().addInterceptor(fake).build(), dir, "http://fake")

    private val server = mapOf(
        "metadata/raw-lyrics-index.jsonl" to index,
        "raw-lyrics/100-1-aaa.ttml" to ttml,
        "raw-lyrics/300-1-ccc.ttml" to longTtml,
    )

    @Test
    fun findsSongAndCachesFiles() = runBlocking {
        val fake = Fake(server)
        val dir = Files.createTempDirectory("amll").toFile()
        val found = db(fake, dir).find("Hello World (Remastered)", "Some Band", 200_000)
        assertNotNull(found)
        assertEquals(listOf("Hello world"), found!!.result.lines.map { it.text }.filter { it.isNotBlank() })
        assertTrue(found.result.syllables)
        // Второй раз — из кэша на диске, сети не нужно.
        val again = db(Fake(emptyMap()), dir).find("Hello World", "Some Band", 200_000)
        assertNotNull(again)
    }

    @Test
    fun differentLengthMeansAnotherVersion() = runBlocking {
        // «Long Song» в файле 9:59, а наша песня — 3:20: это другая версия, не берём.
        assertNull(db(Fake(server)).find("Long Song", "Some Band", 200_000))
        assertNotNull(db(Fake(server)).find("Long Song", "Some Band", 599_000))
        // Длина неизвестна — не проверяем.
        assertNotNull(db(Fake(server)).find("Long Song", "Some Band", null))
    }

    @Test
    fun notFoundOrOfflineGivesNull() = runBlocking {
        assertNull(db(Fake(server)).find("Unknown", "Nobody", 100_000))
        assertNull(db(Fake(emptyMap())).find("Hello World", "Some Band", 200_000))
    }
}
