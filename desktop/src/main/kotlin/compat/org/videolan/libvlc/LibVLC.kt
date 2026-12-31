package org.videolan.libvlc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.media.TrackType
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.nio.ByteBuffer
import javax.swing.SwingUtilities
import uk.co.caprica.vlcj.player.base.MediaPlayer as VMediaPlayer

/**
 * Samma VLC-gränssnitt som Android-versionen av libVLC (det som Player.kt använder), byggt på vlcj.
 * VLC körs i datorn och bildrutorna ritas i appens fönster (via VLCVideoLayout nedan).
 */
class LibVLC(@Suppress("UNUSED_PARAMETER") ctx: android.content.Context, options: ArrayList<String>) {
    // AIPTV_VLC_LOG=1 visar VLC:s egen logg (felsökning).
    val factory = MediaPlayerFactory(*(options + listOf("--no-video-title-show") + if (System.getenv("AIPTV_VLC_LOG") != null) listOf("-vv") else listOf("--quiet")).toTypedArray())
}

class Media(@Suppress("UNUSED_PARAMETER") vlc: LibVLC, val uri: android.net.Uri) {
    val options = mutableListOf<String>()
    fun setHWDecoderEnabled(enabled: Boolean, force: Boolean) { options += if (enabled) ":avcodec-hw=any" else ":avcodec-hw=none" }
    fun addOption(o: String) { options += o }
    fun release() {}
    // Statistik och spårlistor används för TV:ns avkodarvarning – på datorn hanterar VLC det själv.
    val stats: IMedia.Stats? get() = null
    val trackCount: Int get() = 0
    fun getTrack(@Suppress("UNUSED_PARAMETER") i: Int): IMedia.Track? = null
}

class MediaPlayer(vlc: LibVLC) {
    class Event(val type: Int, val buffering: Float = 0f, val timeChanged: Long = 0L, val lengthChanged: Long = 0L, val voutCount: Int = 0) {
        companion object {
            const val Playing = 260; const val Paused = 261; const val EndReached = 265; const val EncounteredError = 266
            const val Buffering = 259; const val ESAdded = 276; const val TimeChanged = 267; const val LengthChanged = 273; const val Vout = 274
        }
    }
    class TrackDescription(val id: Int, val name: String?)
    class VideoTrack(val width: Int, val height: Int, val codec: String?)

    private val p: EmbeddedMediaPlayer = vlc.factory.mediaPlayers().newEmbeddedMediaPlayer()
    private var listener: ((Event) -> Unit)? = null
    private var layout: VLCVideoLayout? = null
    var media: Media? = null
        set(m) { field = m; pending = m }
    private var pending: Media? = null

    init {
        // Händelserna kommer från VLC:s egna trådar – skicka dem till gränssnittets tråd, som på Android.
        fun emit(e: Event) = SwingUtilities.invokeLater { listener?.invoke(e) }
        p.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun playing(mp: VMediaPlayer) = emit(Event(Event.Playing))
            override fun paused(mp: VMediaPlayer) = emit(Event(Event.Paused))
            override fun finished(mp: VMediaPlayer) = emit(Event(Event.EndReached))
            override fun error(mp: VMediaPlayer) = emit(Event(Event.EncounteredError))
            override fun buffering(mp: VMediaPlayer, newCache: Float) = emit(Event(Event.Buffering, buffering = newCache))
            override fun timeChanged(mp: VMediaPlayer, newTime: Long) = emit(Event(Event.TimeChanged, timeChanged = newTime))
            override fun lengthChanged(mp: VMediaPlayer, newLength: Long) = emit(Event(Event.LengthChanged, lengthChanged = newLength))
            override fun elementaryStreamAdded(mp: VMediaPlayer, type: TrackType, id: Int) = emit(Event(Event.ESAdded))
        })
        p.videoSurface().set(vlc.factory.videoSurfaces().newVideoSurface(Formats(), Renderer(), true))
    }

    fun setEventListener(l: (Event) -> Unit) { listener = l }

    fun attachViews(l: VLCVideoLayout, @Suppress("UNUSED_PARAMETER") a: Any?, @Suppress("UNUSED_PARAMETER") b: Boolean, @Suppress("UNUSED_PARAMETER") c: Boolean) { layout = l }
    fun detachViews() { layout?.frame = null; layout = null }

    fun play() {
        val m = pending
        if (m != null) { pending = null; p.media().play(m.uri.toString(), *m.options.toTypedArray()) } else p.controls().play()
    }
    fun pause() = p.controls().setPause(true)
    fun stop() { pending = null; p.controls().stop() }
    val isPlaying: Boolean get() = p.status().isPlaying
    val time: Long get() = p.status().time()
    val length: Long get() = p.status().length()
    fun setTime(t: Long) = p.controls().setTime(t)

    val currentVideoTrack: VideoTrack? get() = p.video().videoDimension()?.let { VideoTrack(it.width, it.height, null) }
    val spuTracks: Array<TrackDescription>? get() = p.subpictures().trackDescriptions().map { TrackDescription(it.id(), it.description()) }.toTypedArray()
    val audioTracks: Array<TrackDescription>? get() = p.audio().trackDescriptions().map { TrackDescription(it.id(), it.description()) }.toTypedArray()
    val spuTrack: Int get() = p.subpictures().track()
    val audioTrack: Int get() = p.audio().track()
    fun setSpuTrack(id: Int): Boolean { p.subpictures().setTrack(id); return true }
    fun setAudioTrack(id: Int): Boolean { p.audio().setTrack(id); return true }
    val spuDelay: Long get() = p.subpictures().delay()
    fun setSpuDelay(d: Long): Boolean { p.subpictures().setDelay(d); return true }

    // ---------- Bildrutor: VLC skriver BGRA-pixlar som visas i Compose ----------
    // VLC:s tråd kopierar bara pixlarna till en ledig byte-buffert. Bitmapparna ändras och ritas enbart på
    // gränssnittets tråd. Förut skrev VLC-tråden direkt i en bitmapp som gränssnittet kunde läsa samtidigt
    // (t.ex. medan fönstret gick till helskärm), och då kraschade hela appen utan felmeddelande.
    @Volatile private var w = 0
    @Volatile private var h = 0
    @Volatile private var gen = 0
    private val bitmaps = arrayOfNulls<Bitmap>(2); private var flip = 0; private var bmpGen = -1
    private val free = java.util.concurrent.ConcurrentLinkedQueue<ByteArray>()

    private inner class Formats : BufferFormatCallback {
        override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
            // Högst 1920 bredd: VLC skalar ner 4K, så att datorn inte behöver flytta fyra gånger så många pixlar.
            val scale = minOf(1.0, 1920.0 / sourceWidth.coerceAtLeast(1))
            w = (sourceWidth * scale).toInt().coerceAtLeast(2); h = (sourceHeight * scale).toInt().coerceAtLeast(2)
            free.clear(); repeat(3) { free.add(ByteArray(w * h * 4)) }
            gen++
            return RV32BufferFormat(w, h)
        }
        override fun allocatedBuffers(buffers: Array<out ByteBuffer>) {}
    }

    private inner class Renderer : RenderCallback {
        override fun display(mp: VMediaPlayer, nativeBuffers: Array<out ByteBuffer>, format: BufferFormat) {
            if (layout == null) return
            val fw = w; val fh = h; val g = gen
            // Ingen ledig buffert = gränssnittet hänger inte med just nu: hoppa över bildrutan.
            val bytes = free.poll() ?: return
            if (bytes.size != fw * fh * 4) return
            val buf = nativeBuffers[0]; buf.rewind(); buf.get(bytes, 0, minOf(bytes.size, buf.remaining()))
            SwingUtilities.invokeLater {
                try {
                    val l = layout
                    if (l != null && g == gen) {
                        if (bmpGen != g) {
                            for (i in 0..1) { bitmaps[i] = Bitmap().apply { allocPixels(ImageInfo(fw, fh, ColorType.BGRA_8888, ColorAlphaType.PREMUL)) } }
                            bmpGen = g
                        }
                        val bmp = bitmaps[flip]!!
                        flip = 1 - flip
                        bmp.installPixels(bytes)
                        l.frame = bmp.asComposeImageBitmap()
                    }
                } finally { if (g == gen) free.add(bytes) }
            }
        }
    }
}
