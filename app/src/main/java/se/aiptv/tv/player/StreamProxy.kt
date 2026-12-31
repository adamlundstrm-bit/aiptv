package se.aiptv.tv.player

import okhttp3.Call
import okhttp3.Request
import se.aiptv.tv.data.Log
import se.aiptv.tv.data.Net
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * Lokal "nedladdningsaccelerator" för film/serier.
 *
 * Över satellit (lång svarstid) hinner en enda anslutning inte fylla linan, så en 4K-film kommer långsammare
 * än den spelas – den går några sekunder och buffrar igen. Hastighetstest använder många anslutningar och visar
 * ändå full fart. Här hämtar vi filmen i bitar över flera anslutningar samtidigt (HTTP Range) och lämnar den i
 * ordning till VLC, som läser från 127.0.0.1. Bryts en anslutning fortsätter biten där den slutade.
 *
 * Servrar som inte klarar Range eller nekar fler anslutningar (kontots anslutningsgräns) faller tillbaka till en.
 */
object StreamProxy {
    private const val CHUNK = 4 shl 20       // 4 MiB per begäran
    private const val AHEAD = 8              // bitar i minnet före VLC (32 MiB); VLC:s egen förläsning tar resten
    const val MAX_WORKERS = 3

    /** Hur många anslutningar vi får använda. Sänks automatiskt om servern nekar fler. */
    @Volatile var workers = MAX_WORKERS
    /** Uppmätt nedladdningsfart (bit/s) för pågående film, 0 = okänt. */
    @Volatile var speedBps = 0L; private set
    /** Filmens storlek i byte, 0 = okänd. */
    @Volatile var totalBytes = 0L; private set
    /** Antal anslutningar som faktiskt används just nu. */
    @Volatile var activeWorkers = 0; private set

    private val urls = ConcurrentHashMap<String, String>()
    private val seq = AtomicInteger()
    private var server: ServerSocket? = null
    private var acceptThread: Thread? = null

    /** Ger en lokal adress som VLC kan spela; vid fel den ursprungliga. */
    @Synchronized fun wrap(url: String): String {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return url
        return try {
            // Har servern dött (t.ex. efter dagar i bakgrunden) startas en ny – annars pekar alla filmer på en stängd port.
            if (server?.isClosed == true || acceptThread?.isAlive == false) { try { server?.close() } catch (_: Exception) {}; server = null }
            val s = server ?: ServerSocket(0, 16, InetAddress.getByName("127.0.0.1")).also { srv ->
                server = srv
                acceptThread = thread(name = "stream-proxy", isDaemon = true) { accept(srv) }
            }
            val token = "s" + seq.incrementAndGet()
            if (urls.size > 8) urls.keys.sortedBy { it.drop(1).toIntOrNull() ?: 0 }.take(urls.size - 8).forEach { urls.remove(it) }
            urls[token] = url
            speedBps = 0; totalBytes = 0
            "http://127.0.0.1:${s.localPort}/v/$token"
        } catch (e: Exception) { Log.e(e); url }
    }

    private fun accept(srv: ServerSocket) {
        while (true) {
            val sock = try { srv.accept() } catch (e: Exception) {
                Log.e(e)
                if (srv.isClosed) return
                // Tillfälligt fel (t.ex. för många öppna filer): vänta och fortsätt i stället för att ge upp för gott.
                try { Thread.sleep(200) } catch (_: InterruptedException) { return }
                continue
            }
            thread(name = "stream-proxy-conn", isDaemon = true) { try { sock.use { serve(it) } } catch (_: Exception) {} }
        }
    }

    // ---------- En begäran från VLC ----------
    private fun serve(sock: Socket) {
        sock.tcpNoDelay = true
        val inp = BufferedInputStream(sock.getInputStream())
        val reqLine = readLine(inp) ?: return
        val headers = HashMap<String, String>()
        while (true) { val l = readLine(inp) ?: return; if (l.isEmpty()) break; val i = l.indexOf(':'); if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim() }
        val parts = reqLine.split(' ')
        val method = parts.getOrNull(0) ?: return
        val token = parts.getOrNull(1)?.substringAfterLast('/') ?: return
        val out = sock.getOutputStream()
        val url = urls[token] ?: run { out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); return }
        val range = parseRange(headers["range"])
        Session(url, range?.first ?: 0L, range?.second, range != null, method == "HEAD", out).run()
    }

    private class Session(val url: String, val start: Long, val endIncl: Long?, val ranged: Boolean, val head: Boolean, val out: OutputStream) {
        @Volatile var closed = false
        @Volatile var refused = false
        val calls = ConcurrentHashMap.newKeySet<Call>()

        fun run() {
            // Första biten visar om servern klarar Range och hur stor filen är.
            val firstEnd = start + CHUNK - 1
            val probe = try { open(start, endIncl?.coerceAtMost(firstEnd) ?: firstEnd) } catch (e: IOException) {
                Log.e(e); out.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); return
            }
            probe.use { r ->
                val type = r.header("Content-Type") ?: "application/octet-stream"
                val cr = r.header("Content-Range")
                val total = cr?.substringAfter('/')?.toLongOrNull()
                if (r.code != 206 || total == null || total <= 0) {
                    // Ingen Range: skicka vidare som den är, en anslutning.
                    val len = r.header("Content-Length")
                    out.write(("HTTP/1.1 ${if (r.code == 206) 200 else r.code} OK\r\nContent-Type: $type\r\n" + (len?.let { "Content-Length: $it\r\n" } ?: "") + "Connection: close\r\n\r\n").toByteArray())
                    if (!head && r.isSuccessful) r.body?.byteStream()?.copyTo(out, 1 shl 16)
                    return
                }
                totalBytes = total
                val last = (endIncl ?: (total - 1)).coerceAtMost(total - 1)
                if (start > last) { out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$total\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); return }
                val len = last - start + 1
                out.write(((if (ranged) "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $start-$last/$total\r\n" else "HTTP/1.1 200 OK\r\n") +
                    "Content-Type: $type\r\nContent-Length: $len\r\nAccept-Ranges: bytes\r\nConnection: close\r\n\r\n").toByteArray())
                if (head) return
                pump(r.body!!.byteStream(), (minOf(firstEnd, last) - start + 1).toInt(), last)
            }
        }

        /** Hämtar resten parallellt och skriver bitarna i ordning till VLC. */
        private fun pump(first: InputStream, firstSize: Int, last: Long) {
            val n = ((last - start) / CHUNK + 1).toInt()
            val done = ConcurrentHashMap<Int, ByteArray>()
            val failed = ConcurrentHashMap.newKeySet<Int>()
            val retry = java.util.concurrent.ConcurrentLinkedQueue<Int>()
            val next = AtomicInteger(1)
            val written = AtomicInteger(0)
            val lock = Object()
            val meter = Meter()
            // Första bitens anslutning räknas som anslutning 1: den första hämtaren startar när den är klar.
            var firstDone = false
            val count = workers.coerceIn(1, MAX_WORKERS)
            activeWorkers = count
            val threads = (0 until count).map { id ->
                thread(name = "stream-proxy-w$id", isDaemon = true) {
                    if (id == 0) synchronized(lock) { while (!closed && !firstDone) lock.wait(500) }
                    while (!closed) {
                        if (id >= workers) break // servern nekade fler anslutningar: bara de första fortsätter
                        val i = retry.poll() ?: run {
                            synchronized(lock) { while (!closed && retry.isEmpty() && next.get() < n && next.get() > written.get() + AHEAD) lock.wait(500) }
                            retry.poll() ?: next.getAndIncrement().takeIf { it < n }
                        } ?: break
                        val from = start + i.toLong() * CHUNK
                        val to = minOf(from + CHUNK - 1, last)
                        val data = try { fetch(from, to, id, meter) } catch (e: Exception) { if (!closed) Log.e(e); null }
                        if (data == null) { if (closed) break; if (id >= workers) { retry.add(i); break }; failed.add(i); synchronized(lock) { lock.notifyAll() }; break }
                        done[i] = data
                        synchronized(lock) { lock.notifyAll() }
                    }
                }
            }
            try {
                // Första biten skickas vidare direkt medan den kommer, så att VLC kan börja utan att vänta på hela biten.
                streamFirst(first, firstSize, meter)
                synchronized(lock) { firstDone = true; written.set(0); lock.notifyAll() }
                for (i in 1 until n) {
                    var data: ByteArray? = null
                    synchronized(lock) {
                        while (!closed) {
                            data = done.remove(i); if (data != null) break
                            if (i in failed) break
                            // Alla som kunde hämta biten har gett upp (t.ex. efter sänkt gräns): ta den själv.
                            if (threads.none { it.isAlive }) break
                            lock.wait(500)
                        }
                    }
                    val d = data ?: (if (closed) null else fetch(start + i.toLong() * CHUNK, minOf(start + i.toLong() * CHUNK + CHUNK - 1, last), 0, meter)) ?: break
                    out.write(d)
                    written.set(i)
                    synchronized(lock) { lock.notifyAll() }
                }
                out.flush()
            } catch (_: IOException) {
                // VLC stängde (spolning eller stopp) – helt normalt.
            } finally {
                closed = true
                calls.forEach { it.cancel() }
                synchronized(lock) { lock.notifyAll() }
                activeWorkers = 0
            }
        }

        /** Hämtar en bit; tappas nätet fortsätter den där den slutade, i upp till ~60 s. */
        private fun fetch(from: Long, to: Long, id: Int, meter: Meter): ByteArray? {
            val buf = ByteArray((to - from + 1).toInt())
            var got = 0
            var fails = 0
            while (got < buf.size && !closed) {
                try {
                    open(from + got, to).use { r ->
                        if (r.code != 206) {
                            // Nekad extra anslutning (kontots gräns, 403/429/503/509 …): kör med färre.
                            if (id > 0 || workers > 1) { workers = maxOf(1, minOf(workers - 1, id)); activeWorkers = workers; Log.i("Strömmen: servern nekade anslutning ${id + 1} (${r.code}), kör med $workers") }
                            if (id > 0) return null
                            // Nekad av servern: försök inte igen (fler försök kan ge en längre spärr).
                            if (isRefusal(r.code)) { refused = true; closed = true; return null }
                            throw IOException("Servern svarade ${r.code}")
                        }
                        val s = r.body!!.byteStream()
                        while (got < buf.size) {
                            val k = s.read(buf, got, buf.size - got)
                            if (k < 0) throw IOException("Strömmen tog slut i förtid")
                            got += k; meter.add(k)
                            fails = 0
                        }
                    }
                } catch (e: IOException) {
                    if (closed) return null
                    if (++fails > 8) throw e
                    Thread.sleep(minOf(500L shl (fails - 1), 8000L))
                }
            }
            return if (closed) null else buf
        }

        private fun open(from: Long, to: Long): okhttp3.Response {
            val call = Net.client.newCall(Request.Builder().url(url).header("Range", "bytes=$from-$to").build())
            calls.add(call)
            try { return call.execute() } finally { calls.remove(call) }
        }

        private fun streamFirst(s: InputStream, size: Int, meter: Meter) {
            val buf = ByteArray(1 shl 16); var got = 0
            while (got < size) {
                val k = try { s.read(buf, 0, minOf(buf.size, size - got)) } catch (_: IOException) { -1 }
                if (k < 0) break
                out.write(buf, 0, k); got += k; meter.add(k) // kastar om VLC stängde
            }
            if (got < size) {
                // Bröts mitt i: hämta resten (out.write kastar om VLC själv stängde).
                val rest = fetch(start + got, start + size - 1, 0, meter) ?: throw IOException("avbruten")
                out.write(rest)
            }
        }
    }

    /** Fart över de senaste ~4 sekunderna. */
    private class Meter {
        private val bytes = AtomicLong(); private var t0 = System.currentTimeMillis(); private var b0 = 0L
        fun add(k: Int) {
            val b = bytes.addAndGet(k.toLong()); val now = System.currentTimeMillis()
            synchronized(this) { if (now - t0 >= 4000) { speedBps = (b - b0) * 8000 / (now - t0); t0 = now; b0 = b } }
        }
    }

    internal fun parseRange(h: String?): Pair<Long, Long?>? {
        val m = Regex("""bytes=(\d+)-(\d*)""").find(h ?: return null) ?: return null
        return m.groupValues[1].toLong() to m.groupValues[2].toLongOrNull()
    }

    private fun readLine(inp: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = inp.read(); if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(c.toChar()); if (sb.length > 8192) return null
        }
    }
}
