package se.aiptv.tv.player

import android.content.Context
import android.net.Uri
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import se.aiptv.tv.data.Log
import se.aiptv.tv.data.USER_AGENT

/** Förläsning för film/serier i KiB (VLC:s prefetch, standard 16 MiB). */
internal const val VOD_READ_AHEAD_KIB = 128 * 1024

/**
 * VLC. Motorn är tung att starta (laddar stora inbyggda bibliotek). Den startas därför i bakgrunden
 * efter att appen visats, och skapas direkt bara om man hinner trycka på Spela innan dess.
 */
class VlcEngine(private val ctx: Context, private val ev: EngineEvents) : PlayerEngine {
    @Volatile private var _vlc: LibVLC? = null
    private var _mp: MediaPlayer? = null
    private val vlc: LibVLC get() = _vlc ?: createVlc()
    private val mp: MediaPlayer get() = _mp ?: createMp()

    override val name = "VLC"

    fun warmUp() {
        Thread({
            try { createVlc() } catch (e: Throwable) { Log.e(e); return@Thread }
            android.os.Handler(android.os.Looper.getMainLooper()).post { try { createMp() } catch (e: Throwable) { Log.e(e) } }
        }, "vlc-init").start()
    }

    @Synchronized private fun createVlc(): LibVLC =
        _vlc ?: LibVLC(ctx, arrayListOf("--http-reconnect", "--avcodec-threads=0")).also { _vlc = it }

    @Synchronized private fun createMp(): MediaPlayer {
        _mp?.let { return it }
        val p = MediaPlayer(vlc)
        p.setEventListener { e ->
            when (e.type) {
                MediaPlayer.Event.Playing -> ev.onPlaying()
                MediaPlayer.Event.Paused -> ev.onPaused()
                MediaPlayer.Event.EndReached -> ev.onEnd(PlayEnd.Ended)
                MediaPlayer.Event.EncounteredError -> ev.onEnd(PlayEnd.Error)
                MediaPlayer.Event.Buffering -> ev.onBuffering(e.buffering)
                MediaPlayer.Event.ESAdded -> ev.onTracks()
                MediaPlayer.Event.TimeChanged -> ev.onTime(e.timeChanged)
                MediaPlayer.Event.LengthChanged -> ev.onLength(e.lengthChanged)
                MediaPlayer.Event.Vout -> if (e.voutCount > 0) ev.onFirstFrame()
            }
        }
        _mp = p
        return p
    }

    override fun attach(layout: VideoLayout) {
        try { mp.attachViews(layout.vlc, null, true, false) } catch (e: Exception) { Log.e(e) }
    }

    override fun detach() {
        try { _mp?.detachViews() } catch (e: Exception) { Log.e(e) }
    }

    override fun start(s: StartSpec) {
        val m = Media(vlc, Uri.parse(s.url))
        m.setHWDecoderEnabled(true, s.forceHw)
        // Om TV:n ändå avkodar i mjukvara: hoppa över det tyngsta steget så att bilden hänger med bättre.
        m.addOption(":avcodec-skiploopfilter=4")
        m.addOption(":avcodec-hurry-up")
        m.addOption(":avcodec-fast")
        m.addOption(":network-caching=" + if (s.live) s.liveCaching else 5000)
        // Film/serier: läs i förväg så mycket nätet hinner (128 MiB ≈ 1–2 min HD) så att korta avbrott inte märks.
        // Startar inte långsammare – start väntar bara på network-caching, resten fylls på i bakgrunden.
        if (!s.live) m.addOption(":prefetch-buffer-size=$VOD_READ_AHEAD_KIB")
        m.addOption(":http-user-agent=$USER_AGENT")
        m.addOption(":http-reconnect")
        if (s.startAt > 1) m.addOption(":start-time=" + String.format(java.util.Locale.US, "%.1f", s.startAt))
        mp.media = m
        m.release()
        mp.play()
    }

    override fun play() { mp.play() }
    override fun pause() { mp.pause() }
    override fun stop() { try { _mp?.stop() } catch (e: Exception) { Log.e(e) } }
    override fun seekTo(ms: Long): Boolean { mp.setTime(ms); return true }

    override val isPlaying get() = _mp?.isPlaying ?: false
    override val timeMs get() = _mp?.time ?: 0L
    override val lengthMs get() = _mp?.length ?: 0L
    override val bufferedMs get() = -1L
    override val frames: FrameStats? get() = try { mp.media?.stats?.let { FrameStats(it.displayedPictures, it.decodedAudio) } } catch (_: Exception) { null }
    override val video: VideoInfo? get() = try { mp.currentVideoTrack?.let { VideoInfo(it.width, it.height, it.codec ?: "") } } catch (_: Exception) { null }

    override val subTracks: List<Track> get() {
        val info = HashMap<Int, String>()
        try {
            val m = mp.media
            if (m != null) for (i in 0 until m.trackCount) {
                val t = m.getTrack(i) ?: continue
                if (t.type == IMedia.Track.Type.Text) info[t.id] = "${t.language ?: ""} ${t.description ?: ""}"
            }
        } catch (e: Exception) { Log.e(e) }
        return (mp.spuTracks ?: emptyArray()).filter { it.id >= 0 }.map { Track(it.id, it.name ?: "Spår ${it.id}", info[it.id] ?: "") }
    }
    override val audioTracks: List<Track> get() = (mp.audioTracks ?: emptyArray()).filter { it.id >= 0 }.map { Track(it.id, it.name ?: "Spår ${it.id}", "") }
    override val currentSub get() = try { mp.spuTrack } catch (_: Exception) { -1 }
    override val currentAudio get() = try { mp.audioTrack } catch (_: Exception) { -1 }
    override fun setSub(id: Int) { mp.setSpuTrack(id) }
    override fun setAudio(id: Int) { mp.setAudioTrack(id) }
    override fun setSubDelay(us: Long): Boolean { mp.setSpuDelay(us); return true }
}
