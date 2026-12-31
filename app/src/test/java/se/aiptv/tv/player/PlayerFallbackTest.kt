package se.aiptv.tv.player

import android.content.Context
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
import org.robolectric.annotation.Config
import se.aiptv.tv.data.Store
import java.time.Duration

/** Låtsasmotor: minns vad den ombetts göra. */
private class FakeEngine(override val name: String, val ev: EngineEvents, val canDelay: Boolean) : PlayerEngine {
    val starts = mutableListOf<StartSpec>()
    var seekable = true
    var running = false
    var delay = 0L
    override val isPlaying get() = running
    override var timeMs = 0L
    override var lengthMs = 0L
    override val bufferedMs = -1L
    override val frames: FrameStats? = null
    override val video: VideoInfo? = null
    override val subTracks = emptyList<Track>()
    override val audioTracks = emptyList<Track>()
    override val currentSub = -1
    override val currentAudio = -1
    override fun attach(layout: VideoLayout) {}
    override fun detach() {}
    override fun start(s: StartSpec) { starts += s; running = true }
    override fun play() { running = true }
    override fun pause() { running = false }
    override fun stop() { running = false }
    override fun seekTo(ms: Long) = seekable
    override fun setSub(id: Int) {}
    override fun setAudio(id: Int) {}
    override fun setSubDelay(us: Long): Boolean { delay = us; return canDelay }
}

/** När tar VLC över efter ExoPlayer, och var fortsätter uppspelningen? */
@RunWith(RobolectricTestRunner::class)
@Config(instrumentedPackages = ["se.aiptv.tv.player"]) // så att även System.currentTimeMillis() följer testets klocka
class PlayerFallbackTest {
    private val vlc get() = vlcs.last()
    private val exo get() = exos.last()

    @Before fun setUp() {
        val ctx: Context = RuntimeEnvironment.getApplication()
        Store.init(ctx)
        Player.makeVlc = { _, ev -> FakeEngine("VLC", ev, true).also { vlcs += it } }
        Player.makeExo = { _, ev -> FakeEngine("ExoPlayer", ev, false).also { exos += it } }
        if (vlcs.isEmpty()) Player.init(ctx)
        Store.settings.player = "exo"; Store.settings.multiConn = false; Store.settings.uaIdx = 0
        (vlcs + exos).forEach { it.starts.clear(); it.seekable = true; it.delay = 0 }
    }

    @After fun tearDown() { Player.stop(); idle(5_000) }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun film(at: Double = 0.0) = PlayRequest("movie", "Film", urls = listOf("http://x/film${n++}.mkv"), startAt = at).also { Player.play(it) }
    private fun live(vararg u: String = arrayOf("http://x/live${n++}.ts")) = PlayRequest("live", "Kanal", urls = u.toList()).also { Player.play(it) }

    @Test fun vlcIsUsedWhenTestIsOff() { Store.settings.player = "vlc"; film(); assertEquals(1, vlc.starts.size); assertTrue(exos.all { it.starts.isEmpty() }) }

    @Test fun exoStartsFirst() { film(at = 90.0); assertEquals(90.0, exo.starts.single().startAt, 0.0); assertTrue(vlcs.all { it.starts.isEmpty() }) }

    @Test fun unsupportedFormatContinuesInVlcAtSamePlaceAndIsRemembered() {
        val r = film(at = 90.0)
        exo.ev.onEnd(PlayEnd.Unsupported); idle(400)
        assertEquals(90.0, vlc.starts.single().startAt, 0.0)
        assertEquals(1, exo.starts.size)
        Player.play(r)
        assertEquals(1, exo.starts.size); assertEquals(2, vlc.starts.size)
        film() // nästa film börjar med ExoPlayer igen
        assertEquals(2, exo.starts.size)
    }

    @Test fun unsupportedMidFilmKeepsTheTime() {
        film(); exo.ev.onPlaying(); exo.ev.onLength(7_200_000); exo.ev.onTime(600_000)
        exo.ev.onEnd(PlayEnd.Unsupported); idle(400)
        assertEquals(600.0, vlc.starts.single().startAt, 0.0)
    }

    @Test fun networkDropMidFilmResumesInExo() {
        film(); exo.ev.onPlaying(); exo.ev.onLength(7_200_000); exo.ev.onTime(600_000)
        exo.ev.onEnd(PlayEnd.Error); idle(1_500)
        assertEquals(2, exo.starts.size); assertEquals(600.0, exo.starts.last().startAt, 0.0)
        assertTrue(vlc.starts.isEmpty())
    }

    @Test fun refusedFilmTriesAllIdentitiesThenVlcThenGivesUp() {
        film()
        repeat(3) { exo.ev.onEnd(PlayEnd.Error); idle(400) }
        assertEquals(3, exo.starts.size); assertEquals(1, vlc.starts.size)
        vlc.ev.onEnd(PlayEnd.Error); idle(400)
        assertEquals(Msg.Error, Player.msg); assertEquals(1, vlc.starts.size)
    }

    @Test fun liveTriesBackupSourceBeforeVlc() {
        live("http://x/a${n++}.ts", "http://x/b${n++}.ts")
        idle(3_000)
        exo.ev.onEnd(PlayEnd.Error)
        assertEquals(2, exo.starts.size); assertTrue(vlc.starts.isEmpty())
    }

    @Test fun liveThatNeverStartsEndsUpInVlc() {
        live()
        idle(29_000)
        assertEquals(1, exo.starts.size); assertEquals(1, vlc.starts.size)
    }

    @Test fun longNetworkOutageOnAPlayingChannelStaysInExo() {
        live(); exo.ev.onPlaying()
        repeat(5) { exo.ev.onEnd(PlayEnd.Error); idle(2_100) }
        assertEquals(6, exo.starts.size); assertTrue(vlc.starts.isEmpty())
    }

    @Test fun eventsFromTheOldEngineAreIgnored() {
        film(); exo.ev.onEnd(PlayEnd.Unsupported); idle(400)
        exo.ev.onEnd(PlayEnd.Error); exo.ev.onTime(5_000); idle(400)
        assertEquals(1, vlc.starts.size); assertEquals(0L, Player.timeMs)
    }

    @Test fun seekingInUnseekableFileMovesToVlc() {
        film(); exo.ev.onPlaying(); exo.lengthMs = 7_200_000; exo.ev.onLength(7_200_000); exo.seekable = false
        Player.seekTo(0.5f); idle(400)
        assertEquals(3600.0, vlc.starts.single().startAt, 0.0)
    }

    @Test fun subtitleSyncMovesToVlcAndKeepsTheDelay() {
        film(); exo.ev.onPlaying(); exo.ev.onLength(7_200_000); exo.ev.onTime(60_000)
        Player.subDelay(0.1); Player.subDelay(0.1); idle(400)
        assertEquals(60.0, vlc.starts.single().startAt, 0.0)
        vlc.ev.onPlaying()
        assertEquals(200_000L, vlc.delay)
        assertFalse(Player.canSwitchToVlc)
    }

    companion object {
        // Player är en enda instans för hela appen, så motorerna skapas bara en gång per testkörning.
        private val vlcs = mutableListOf<FakeEngine>()
        private val exos = mutableListOf<FakeEngine>()
        private var n = 0
    }
}
