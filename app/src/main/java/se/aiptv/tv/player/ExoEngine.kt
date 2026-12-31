package se.aiptv.tv.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.PlayerView
import org.videolan.libvlc.util.VLCVideoLayout
import se.aiptv.tv.data.Net
import java.util.Locale
import java.util.concurrent.TimeUnit
import androidx.media3.common.Player as Media3Player

// Bara Android. Datorversionen har egna, tomma varianter i desktop/src/main/kotlin/se/aiptv/tv/player/DesktopEngine.kt.

/** Videoytan. VLC och ExoPlayer ritar i var sin egen yta; bara den som används syns. */
class VideoLayout(ctx: Context) : FrameLayout(ctx) {
    val vlc = VLCVideoLayout(ctx)
    init { addView(vlc, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
}

internal fun createExoEngine(ctx: Context, ev: EngineEvents): PlayerEngine? = ExoEngine(ctx, ev)

@OptIn(UnstableApi::class)
internal class ExoEngine(private val ctx: Context, private val ev: EngineEvents) : PlayerEngine {
    override val name = "ExoPlayer"

    private var exo: ExoPlayer? = null
    private var exoFor: Pair<Boolean, Int>? = null   // vad buffertarna är inställda för: live?, buffert
    private var layout: VideoLayout? = null
    private var view: PlayerView? = null
    private var spec: StartSpec? = null
    private var announced = false
    private var lastLength = 0L
    private val main = Handler(Looper.getMainLooper())

    // ExoPlayer meddelar inte tid och buffert själv: läs av dem två gånger i sekunden.
    private val tick = object : Runnable {
        override fun run() {
            val p = exo ?: return
            if (spec == null) return
            report(p)
            if (spec != null) main.postDelayed(this, 500)
        }
    }

    private fun report(p: ExoPlayer) {
        val s = spec ?: return
        if (p.playbackState == Media3Player.STATE_BUFFERING) {
            val need = if (s.live) s.liveCaching else if (announced) VOD_REBUFFER_MS else VOD_START_MS
            ev.onBuffering((p.totalBufferedDuration * 100f / need).coerceIn(0f, 99f))
        }
        if (!announced) return
        val d = lengthMs
        if (d > 0 && d != lastLength) { lastLength = d; ev.onLength(d) }
        if (p.playbackState == Media3Player.STATE_READY) ev.onTime(p.currentPosition)
    }

    private val listener = object : Media3Player.Listener {
        override fun onTracksChanged(tracks: Tracks) {
            val s = spec ?: return
            if (tracks.isEmpty) return
            if (!supported(tracks)) { fail(PlayEnd.Unsupported); return }
            if (!announced) {
                // Filen går inte att spola i, men vi ska börja mitt i: ExoPlayer skulle börja från början.
                if (s.startAt > 1 && exo?.isCurrentMediaItemSeekable == false) { fail(PlayEnd.Unsupported); return }
                announced = true
                ev.onPlaying()
            }
            ev.onTracks()
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (spec == null) return
            when (state) {
                Media3Player.STATE_READY -> { ev.onBuffering(100f); exo?.let { report(it) } }
                Media3Player.STATE_ENDED -> ev.onEnd(PlayEnd.Ended)
                else -> {}
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (spec == null || !announced) return
            if (playWhenReady) ev.onPlaying() else ev.onPaused()
        }

        override fun onRenderedFirstFrame() { if (spec != null) ev.onFirstFrame() }

        override fun onPlayerError(error: PlaybackException) {
            if (spec == null) return
            // Bara koden: felet kan innehålla adressen, och där finns kontots lösenord.
            se.aiptv.tv.data.Log.i("ExoPlayer: ${error.errorCodeName}")
            fail(exoErrorKind(error.errorCode))
        }
    }

    private fun fail(why: PlayEnd) { stop(); ev.onEnd(why) }

    private fun supported(t: Tracks): Boolean {
        val video = t.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
        // Även video som är tyngre än TV:n uppger att den klarar får försöka (stämmer ofta inte).
        if (video.isNotEmpty() && video.none { it.isSupported(true) }) return false
        return exoAudioOk(t.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.map { g ->
            ExoTrack(g.isSupported, (0 until g.length).any { g.getTrackFormat(it).selectionFlags and C.SELECTION_FLAG_DEFAULT != 0 }, g.getTrackFormat(0).language)
        })
    }

    private fun player(s: StartSpec): ExoPlayer {
        val key = s.live to (if (s.live) s.liveCaching else 0)
        exo?.let { if (exoFor == key) return it; it.release() }
        val load = DefaultLoadControl.Builder()
            .setTargetBufferBytes(exoBufferBytes(Runtime.getRuntime().maxMemory()))
            .apply {
                if (s.live) setBufferDurationsMs(60_000, 60_000, s.liveCaching, s.liveCaching)
                else setBufferDurationsMs(180_000, 180_000, VOD_START_MS, VOD_REBUFFER_MS)
            }.build()
        // Samma nätklient som resten av appen: identiteten (User-Agent), omdirigeringar och certifikat hanteras där.
        // Live: 15 s tystnad = trasig anslutning. Film kan komma via StreamProxy, som själv väntar ut längre avbrott.
        val http = Net.client.newBuilder().readTimeout(if (s.live) 15L else 120L, TimeUnit.SECONDS).build()
        val extractors = DefaultExtractorsFactory().setTsExtractorFlags(
            // Många TV-kanaler saknar rena startbilder (IDR); utan detta blir det svart bild.
            DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS or
                DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS)
        val p = ExoPlayer.Builder(ctx, DefaultRenderersFactory(ctx).setEnableDecoderFallback(true))
            .setLoadControl(load)
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(http), extractors).setLoadErrorHandlingPolicy(Retries))
            .build()
        p.addListener(listener)
        exo = p; exoFor = key
        view?.player = p
        return p
    }

    override fun attach(layout: VideoLayout) {
        detach()
        this.layout = layout
        layout.vlc.visibility = View.GONE
        view = PlayerView(layout.context).apply {
            useController = false
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setShutterBackgroundColor(android.graphics.Color.BLACK)
            player = exo
            layout.addView(this, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
    }

    override fun detach() {
        val v = view ?: return
        v.player = null
        layout?.let { it.removeView(v); it.vlc.visibility = View.VISIBLE }
        view = null; layout = null
    }

    override fun start(s: StartSpec) {
        stop()
        val p = player(s)
        spec = s; announced = false; lastLength = 0
        // Undertexter väljs av Player (samma regler som med VLC), så ExoPlayers eget val stängs av.
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverrides().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        p.setMediaItem(MediaItem.fromUri(s.url), if (s.startAt > 1) (s.startAt * 1000).toLong() else C.TIME_UNSET)
        p.playWhenReady = true
        p.prepare()
        main.post(tick)
    }

    override fun play() {
        val p = exo ?: return
        if (p.playbackState == Media3Player.STATE_ENDED) p.seekTo(0)
        p.play()
    }
    override fun pause() { exo?.pause() }
    override fun stop() {
        spec = null
        main.removeCallbacks(tick)
        exo?.let { it.stop(); it.clearMediaItems() }
    }

    override fun seekTo(ms: Long): Boolean {
        val p = exo ?: return false
        if (ms > 0 && !p.isCurrentMediaItemSeekable) return false
        p.seekTo(ms)
        return true
    }

    override val isPlaying: Boolean get() = exo?.let {
        it.playWhenReady && (it.playbackState == Media3Player.STATE_READY || it.playbackState == Media3Player.STATE_BUFFERING)
    } ?: false
    override val timeMs get() = exo?.currentPosition ?: 0L
    override val lengthMs get() = exo?.duration?.takeIf { it != C.TIME_UNSET && it > 0 && spec?.live == false } ?: 0L
    override val bufferedMs get() = exo?.bufferedPosition ?: 0L

    override val frames: FrameStats? get() {
        val v = exo?.videoDecoderCounters ?: return null
        val a = exo?.audioDecoderCounters ?: return null
        v.ensureUpdated(); a.ensureUpdated()
        return FrameStats(v.renderedOutputBufferCount, a.renderedOutputBufferCount)
    }

    override val video: VideoInfo? get() = exo?.videoFormat?.let { VideoInfo(it.width, it.height, codecName(it.sampleMimeType)) }

    private fun codecName(mime: String?) = when (mime) {
        MimeTypes.VIDEO_H265 -> "hevc"; MimeTypes.VIDEO_H264 -> "h264"; MimeTypes.VIDEO_AV1 -> "av1"
        MimeTypes.VIDEO_VP9 -> "vp9"; MimeTypes.VIDEO_MPEG2 -> "mpgv"; else -> mime?.substringAfter('/') ?: ""
    }

    // ---------- Spår: numret är gruppens plats i strömmen × 100 + spårets plats i gruppen ----------
    private fun tracks(type: Int): List<Track> {
        val out = mutableListOf<Track>()
        exo?.currentTracks?.groups?.forEachIndexed { g, group ->
            if (group.type == type) for (i in 0 until group.length) if (group.isTrackSupported(i)) {
                val f = group.getTrackFormat(i)
                out += Track(g * 100 + i, trackName(f, out.size + 1), "${f.language ?: ""} ${f.label ?: ""}")
            }
        }
        return out
    }

    /** Samma form som VLC:s namn ("Spår 2 - [Swedish]"), så att menyerna och språkvalet fungerar likadant. */
    private fun trackName(f: Format, n: Int): String {
        val lang = f.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.ENGLISH) }?.ifBlank { null }
        val kind = when (f.sampleMimeType) { MimeTypes.AUDIO_AC3 -> " AC3"; MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> " EAC3"; MimeTypes.AUDIO_DTS -> " DTS"; else -> "" }
        val ch = when (f.channelCount) { 6 -> " 5.1"; 8 -> " 7.1"; else -> "" }
        return (f.label ?: "Track $n") + kind + ch + (lang?.let { " - [$it]" } ?: "")
    }

    private fun current(type: Int): Int {
        exo?.currentTracks?.groups?.forEachIndexed { g, group ->
            if (group.type == type) for (i in 0 until group.length) if (group.isTrackSelected(i)) return g * 100 + i
        }
        return -1
    }

    private fun select(type: Int, id: Int) {
        val p = exo ?: return
        val b = p.trackSelectionParameters.buildUpon().clearOverridesOfType(type)
        val g = if (id >= 0) p.currentTracks.groups.getOrNull(id / 100) else null
        if (g == null) b.setTrackTypeDisabled(type, true)
        else b.setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, id % 100))
        p.trackSelectionParameters = b.build()
    }

    override val subTracks get() = tracks(C.TRACK_TYPE_TEXT)
    override val audioTracks get() = tracks(C.TRACK_TYPE_AUDIO)
    override val currentSub get() = current(C.TRACK_TYPE_TEXT)
    override val currentAudio get() = current(C.TRACK_TYPE_AUDIO)
    override fun setSub(id: Int) = select(C.TRACK_TYPE_TEXT, id)
    override fun setAudio(id: Int) = select(C.TRACK_TYPE_AUDIO, id)
    override fun setSubDelay(us: Long) = false

    /** Nekar servern (t.ex. 403) hjälper det inte att vänta: låt Player prova nästa källa direkt. Annars tar ExoPlayers egna försök 15 s på live. */
    private object Retries : DefaultLoadErrorHandlingPolicy(3) {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
            if (info.exception is HttpDataSource.InvalidResponseCodeException) C.TIME_UNSET else super.getRetryDelayMsFor(info)
    }

    private companion object {
        const val VOD_START_MS = 2500
        const val VOD_REBUFFER_MS = 5000
    }
}
