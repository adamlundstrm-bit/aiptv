package se.aiptv.tv.player

import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class StreamProxyTest {
    private val data = Random(1).nextBytes((13 shl 20) + 123)
    private val active = AtomicInteger()
    private val requests = AtomicInteger()
    private var mode = "range"
    // Liten HTTP-server med Range, byggd på ServerSocket (com.sun.net.httpserver finns inte i Android-testerna).
    private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                thread(isDaemon = true) { try { sock.use { handle(it) } } catch (_: Exception) {} }
            }
        }
    }

    private fun handle(sock: Socket) {
        val inp = sock.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        inp.readLine() ?: return
        var range: String? = null
        while (true) { val l = inp.readLine() ?: return; if (l.isEmpty()) break; if (l.startsWith("Range:", true)) range = l.substringAfter(':').trim() }
        val o = sock.getOutputStream()
        val n = requests.incrementAndGet()
        val busy = active.incrementAndGet()
        try {
            if (mode == "limit1" && busy > 1) { o.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); return }
            if (mode == "norange" || range == null) {
                o.write("HTTP/1.1 200 OK\r\nContent-Length: ${data.size}\r\nConnection: close\r\n\r\n".toByteArray()); o.write(data); return
            }
            val m = Regex("""bytes=(\d+)-(\d*)""").find(range)!!
            val from = m.groupValues[1].toInt(); val to = (m.groupValues[2].toIntOrNull() ?: (data.size - 1)).coerceAtMost(data.size - 1)
            val len = to - from + 1
            o.write("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $from-$to/${data.size}\r\nContent-Length: $len\r\nConnection: close\r\n\r\n".toByteArray())
            // "drop": var tredje begäran bryts halvvägs, som ett kort satellitavbrott.
            if (mode == "drop" && n % 3 == 0) { o.write(data, from, len / 2); o.flush(); return }
            o.write(data, from, len)
        } finally { o.flush(); active.decrementAndGet() }
    }
    private val url = "http://127.0.0.1:${server.localPort}/movie.mkv"
    private val client = OkHttpClient()

    @After fun stop() = server.close()

    private fun get(u: String, range: String? = null): Pair<Int, ByteArray> {
        val b = Request.Builder().url(u); if (range != null) b.header("Range", range)
        return client.newCall(b.build()).execute().use { it.code to it.body!!.bytes() }
    }

    @Test fun wholeFileOverSeveralConnections() {
        StreamProxy.workers = 3
        val (code, body) = get(StreamProxy.wrap(url))
        assertEquals(200, code); assertArrayEquals(data, body)
        assertEquals(data.size.toLong(), StreamProxy.totalBytes)
    }

    @Test fun seekWithRange() {
        StreamProxy.workers = 3
        val (code, body) = get(StreamProxy.wrap(url), "bytes=5000000-")
        assertEquals(206, code); assertArrayEquals(data.copyOfRange(5_000_000, data.size), body)
    }

    @Test fun fallsBackWhenServerAllowsOneConnection() {
        mode = "limit1"; StreamProxy.workers = 3
        val (_, body) = get(StreamProxy.wrap(url))
        assertArrayEquals(data, body)
        // Nekade anslutningar sänker gränsen (hur långt beror på vilka som råkade krocka).
        assertTrue(StreamProxy.workers < 3)
    }

    @Test fun serverWithoutRangeIsPassedThrough() {
        mode = "norange"; StreamProxy.workers = 3
        val (code, body) = get(StreamProxy.wrap(url))
        assertEquals(200, code); assertArrayEquals(data, body)
    }

    @Test fun resumesChunksAfterDropouts() {
        mode = "drop"; StreamProxy.workers = 3
        val (_, body) = get(StreamProxy.wrap(url))
        assertArrayEquals(data, body)
    }

    @Test fun workersFromAccountLimit() {
        assertEquals(2, proxyWorkers(null)); assertEquals(3, proxyWorkers(0)); assertEquals(1, proxyWorkers(1)); assertEquals(3, proxyWorkers(5))
        assertEquals(25_000_000L, neededBps(25_000_000L / 8 * 60, 60_000))
    }
}
