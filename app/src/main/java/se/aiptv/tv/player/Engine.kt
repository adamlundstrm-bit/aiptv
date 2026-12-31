package se.aiptv.tv.player

/**
 * En spelarmotor. [Player] sköter allt runt omkring (återanslutning, reservkällor, fortsätt titta, meddelanden)
 * och är likadan för båda motorerna:
 *  - [VlcEngine]: klarar nästan alla format. Används på Windows, och som reserv på Android.
 *  - ExoEngine (bara Android): Googles spelare. Väljs i Inställningar.
 */
interface PlayerEngine {
    val name: String
    /** Spelar eller buffrar för att spela (inte pausad, stoppad eller klar). */
    val isPlaying: Boolean
    val timeMs: Long
    val lengthMs: Long
    /** Hur långt fram i strömmen som är hämtat, -1 om motorn inte vet. */
    val bufferedMs: Long
    /** Visade bilder och avkodat ljud hittills, null om okänt. */
    val frames: FrameStats?
    val video: VideoInfo?
    val subTracks: List<Track>
    val audioTracks: List<Track>
    val currentSub: Int
    val currentAudio: Int

    fun attach(layout: VideoLayout)
    fun detach()
    fun start(s: StartSpec)
    fun play()
    fun pause()
    fun stop()
    /** false om strömmen inte går att spola i den här motorn. */
    fun seekTo(ms: Long): Boolean
    fun setSub(id: Int)
    fun setAudio(id: Int)
    /** Förskjuter undertexten (mikrosekunder). false om motorn inte kan. */
    fun setSubDelay(us: Long): Boolean
}

class StartSpec(
    val url: String,
    val live: Boolean,
    val startAt: Double,      // sekunder
    val liveCaching: Int,     // ms
    val forceHw: Boolean,
)
class FrameStats(val shown: Int, val audio: Int)
class VideoInfo(val width: Int, val height: Int, val codec: String)

/** Det motorerna berättar för [Player]. Anropas alltid på gränssnittets tråd. */
interface EngineEvents {
    fun onPlaying()
    fun onPaused()
    fun onFirstFrame()
    fun onEnd(end: PlayEnd)
    fun onBuffering(percent: Float)
    fun onTracks()
    fun onTime(ms: Long)
    fun onLength(ms: Long)
}

/** Varför uppspelningen tog slut. */
enum class PlayEnd {
    /** Strömmen tog slut (eller bröts utan felmeddelande). */
    Ended,
    /** Nätet eller servern. En annan spelare hjälper troligen inte. */
    Error,
    /** Motorn klarar inte formatet: byt till VLC. */
    Unsupported,
}

/** ExoPlayers felkoder: 2xxx är nät/server och 1002 att vi hamnat efter i en livesändning. Resten beror på formatet eller TV:ns avkodare. */
internal fun exoErrorKind(code: Int): PlayEnd = if (code in 2000..2999 || code == 1002) PlayEnd.Error else PlayEnd.Unsupported

/** Ett spår i strömmen, så som ExoPlayer ser det. */
internal class ExoTrack(val playable: Boolean, val isDefault: Boolean, val lang: String?)

/**
 * Klarar enheten ljudet? Nej om inget spår går att spela, eller om huvudspåret (förvalt, annars första) inte gör det och
 * det inte finns något annat på samma språk – annars skulle filmen tyst börja på fel språk.
 */
internal fun exoAudioOk(tracks: List<ExoTrack>): Boolean {
    val main = tracks.firstOrNull { it.isDefault } ?: tracks.firstOrNull() ?: return true
    return main.playable || tracks.any { it.playable && it.lang == main.lang }
}

/** Hur mycket ExoPlayer får läsa i förväg. Ligger i appens eget minne (till skillnad från VLC), så högst en fjärdedel av det. */
internal fun exoBufferBytes(maxMemory: Long): Int = (maxMemory / 4).coerceIn(24L shl 20, 128L shl 20).toInt()
