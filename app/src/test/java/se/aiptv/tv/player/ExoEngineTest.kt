package se.aiptv.tv.player

import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Looper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodecList
import java.net.InetAddress
import java.net.ServerSocket
import java.time.Duration
import kotlin.concurrent.thread

class ExoRulesTest {
    @Test fun networkErrorsAreNotBlamedOnTheFormat() {
        listOf(2001, 2002, 2004, 1002).forEach { assertEquals(PlayEnd.Error, exoErrorKind(it)) }
        listOf(3001, 3003, 4001, 4003, 5001, 1004).forEach { assertEquals(PlayEnd.Unsupported, exoErrorKind(it)) }
    }
    @Test fun audioRules() {
        fun t(ok: Boolean, lang: String?, def: Boolean = false) = ExoTrack(ok, def, lang)
        assertTrue(exoAudioOk(emptyList()))
        assertFalse(exoAudioOk(listOf(t(false, "en"))))
        assertTrue(exoAudioOk(listOf(t(false, "en"), t(true, "en"))))    // DTS + AC3 på samma språk
        assertFalse(exoAudioOk(listOf(t(false, "en"), t(true, "fr"))))   // annars skulle filmen bli på franska
        assertTrue(exoAudioOk(listOf(t(false, "fr"), t(true, "en", def = true))))
    }
    @Test fun bufferStaysWithinTheAppsMemory() {
        assertEquals(128 shl 20, exoBufferBytes(512L shl 20))
        assertEquals(48 shl 20, exoBufferBytes(192L shl 20))
    }
}

/** Den riktiga ExoPlayer mot en liten lokal server. Avkodarna är låtsade: H.264 och AAC finns, MP2 saknas (som på många TV-apparater). */
@RunWith(RobolectricTestRunner::class)
class ExoEngineTest {
    private val log = mutableListOf<String>()
    private var ends = mutableListOf<PlayEnd>()
    private val ev = object : EngineEvents {
        override fun onPlaying() { log += "playing" }
        override fun onPaused() { log += "paused" }
        override fun onFirstFrame() {}
        override fun onEnd(end: PlayEnd) { ends += end }
        override fun onBuffering(percent: Float) {}
        override fun onTracks() { log += "tracks" }
        override fun onTime(ms: Long) {}
        override fun onLength(ms: Long) {}
    }
    private var body: ByteArray? = null
    private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private lateinit var exo: PlayerEngine

    @Before fun setUp() {
        thread(isDaemon = true) {
            while (!server.isClosed) try {
                server.accept().use { s ->
                    val i = s.getInputStream().bufferedReader(); while (!i.readLine().isNullOrEmpty()) {}
                    val b = body
                    s.getOutputStream().write((if (b == null) "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        else "HTTP/1.1 200 OK\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n").toByteArray() + (b ?: ByteArray(0)))
                }
            } catch (_: Exception) {}
        }
        listOf("video/avc", "audio/mp4a-latm").forEach { mime ->
            val f = if (mime.startsWith("video")) MediaFormat.createVideoFormat(mime, 1920, 1080) else MediaFormat.createAudioFormat(mime, 48_000, 2)
            val caps = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder().setMediaFormat(f)
                .setProfileLevels(arrayOf(MediaCodecInfo.CodecProfileLevel().apply { profile = 8; level = 0x4000 }))
            if (mime.startsWith("video")) caps.setColorFormats(intArrayOf(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible))
            ShadowMediaCodecList.addCodec(MediaCodecInfoBuilder.newBuilder().setName("test.$mime").setCapabilities(caps.build()).build())
        }
        exo = createExoEngine(RuntimeEnvironment.getApplication(), ev)!!
    }

    @After fun tearDown() { exo.stop(); server.close() }

    private fun run(resource: String?) {
        body = resource?.let { r -> if (r == "skräp") ByteArray(200_000) { (it * 31).toByte() } else javaClass.getResourceAsStream("/player/$r")!!.readBytes() }
        exo.start(StartSpec("http://127.0.0.1:${server.localPort}/a.ts", true, 0.0, 1500, false))
        val until = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < until && ends.isEmpty() && "tracks" !in log) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)); Thread.sleep(10) }
    }

    @Test fun commonTvFormatPlays() {
        run("h264-aac.ts")
        assertEquals(emptyList<PlayEnd>(), ends)
        assertEquals("playing", log.first())
        assertEquals(1, exo.audioTracks.size)
    }
    @Test fun missingAudioDecoderIsReportedAsUnsupported() { run("h264-mp2.ts"); assertEquals(listOf(PlayEnd.Unsupported), ends) }
    @Test fun garbageIsUnsupported() { run("skräp"); assertEquals(listOf(PlayEnd.Unsupported), ends) }
    @Test fun refusedByServerIsANetworkError() { run(null); assertEquals(listOf(PlayEnd.Error), ends) }
}
