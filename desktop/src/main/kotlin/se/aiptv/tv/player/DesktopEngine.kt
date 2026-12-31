package se.aiptv.tv.player

import org.videolan.libvlc.util.VLCVideoLayout

// Datorversionen har bara VLC (ExoPlayer finns inte för Windows). Motsvarar app/.../player/ExoEngine.kt.
typealias VideoLayout = VLCVideoLayout
val VideoLayout.vlc: VLCVideoLayout get() = this

@Suppress("UNUSED_PARAMETER")
internal fun createExoEngine(ctx: android.content.Context, ev: EngineEvents): PlayerEngine? = null
