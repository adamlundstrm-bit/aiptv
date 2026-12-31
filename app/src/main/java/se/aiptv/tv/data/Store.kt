package se.aiptv.tv.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class Account(val id: String, val name: String, val server: String, val user: String, val pass: String)

@Serializable
data class Viewer(val id: String, var name: String, var kids: Boolean = false, var color: Int = 0, var icon: String = "")

@Serializable
data class Resume(val t: Double, val d: Double, val at: Long, val title: String = "", val image: String = "", val ref: String = "")

@Serializable
data class SrcStat(var h: Int = 0, var fails: Int = 0, var at: Long = 0)

@Serializable
data class HistItem(val type: String, val id: String, val at: Long)

/** Något du följer: ett lag (via sport-API), F1 (via Jolpica) eller en serie/sport via programguiden. */
@Serializable
data class Follow(
    val id: String,
    val kind: String,            // "team", "f1", "keyword"
    val name: String,
    val keywords: List<String>,
    val sport: String = "",      // t.ex. "hockey" eller "motorsport"
    val leagueId: Int = 0,
    val leagueName: String = "",
    val season: Int = 0,
    val teamId: Int = 0,
    val logo: String = "",
)

@Serializable
data class Reminder(val id: String, val title: String, val start: Long, val channelKey: String, val channelName: String)

@Serializable
data class ViewerData(
    val favLive: MutableSet<String> = mutableSetOf(),
    val favVod: MutableSet<String> = mutableSetOf(),
    val favSeries: MutableSet<String> = mutableSetOf(),
    var hist: MutableList<HistItem> = mutableListOf(),
    val resume: MutableMap<String, Resume> = mutableMapOf(),
    val watched: MutableSet<String> = mutableSetOf(),
    val subPref: MutableMap<String, String> = mutableMapOf(),
    val srcPref: MutableMap<String, String> = mutableMapOf(),
    val follows: MutableList<Follow> = mutableListOf(),
    val reminders: MutableList<Reminder> = mutableListOf(),
)

@Serializable
data class Settings(
    var subMode: String = "auto",          // "auto" = som på TV:n, "off" = av som standard
    var subLangs: String = "sv,en",
    var liveCaching: Int = 1500,
    var multiConn: Boolean = true,
    var player: String = "vlc",           // "exo" = ExoPlayer först med VLC som reserv (test, bara Android)
    var uaIdx: Int = 0,                    // vilken identitet (USER_AGENTS) servern godtar         // film/serier hämtas över flera anslutningar (snabbare över satellit)
    var autoNext: Boolean = true,
    var mergeDupes: Boolean = true,
    var maxQ: Int = 0,                     // 0 = ingen gräns, 3 = FHD, 2 = HD
    var catOrder: String = "SE,SCA,NORDIC,NO,DK,FI,EN,UK,US",
    var spoilerFree: Boolean = false,
    var liveSweOnly: Boolean = true,
    var sportSweOnly: Boolean = true,      // Sport: visa bara sändningar på svenska kanaler       // Live-TV: visa bara svenska kategorier (sök letar alltid i allt)
    var tmdbKey: String = "",
    var sportsKey: String = "",
    val hiddenCats: MutableSet<String> = mutableSetOf(),
    var pin: String = "",                  // PIN för att lämna barnprofil
    var lastUpdateCheck: Long = 0,
) {
    /** Egen nyckel om den finns, annars den som är inbyggd i appen. */
    val tmdb: String get() = tmdbKey.trim().ifBlank { se.aiptv.tv.BuildConfig.TMDB_KEY }
    val sports: String get() = sportsKey.trim().ifBlank { se.aiptv.tv.BuildConfig.SPORTS_KEY }
}

@Serializable
data class AppState(
    val accounts: MutableList<Account> = mutableListOf(),
    var activeAccount: String? = null,
    val viewers: MutableList<Viewer> = mutableListOf(Viewer("v1", "Jag")),
    var activeViewer: String = "v1",
    val data: MutableMap<String, ViewerData> = mutableMapOf(),
    val srcStats: MutableMap<String, SrcStat> = mutableMapOf(),
    val settings: Settings = Settings(),
    val watchNextIds: MutableMap<String, Long> = mutableMapOf(),
)

/**
 * All sparad data. Ändra alltid via [edit] så att skärmarna ritas om och allt sparas.
 * Skärmar läser [rev] för att veta när något ändrats.
 */
object Store {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
    private lateinit var file: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null

    var state = AppState(); private set
    var rev by mutableIntStateOf(0); private set

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "state.json")
        state = try {
            if (file.exists()) json.decodeFromString(AppState.serializer(), file.readText()) else AppState()
        } catch (e: Exception) { Log.e(e); AppState() }
        if (state.viewers.isEmpty()) state.viewers.add(Viewer("v1", "Jag"))
        if (state.viewers.none { it.id == state.activeViewer }) state.activeViewer = state.viewers.first().id
    }

    val account: Account? get() = state.accounts.firstOrNull { it.id == state.activeAccount } ?: state.accounts.firstOrNull()
    val viewer: Viewer get() = state.viewers.firstOrNull { it.id == state.activeViewer } ?: state.viewers.first()
    val settings: Settings get() = state.settings

    /** Data för aktiv tittare och aktivt konto. */
    val d: ViewerData
        get() {
            val key = viewer.id + "@" + (account?.id ?: "_")
            return state.data.getOrPut(key) { ViewerData() }
        }

    fun edit(block: AppState.() -> Unit) {
        state.block()
        rev++
        scheduleSave()
    }

    fun touch() { rev++; scheduleSave() }

    /** Byt aktiv profil. Ritar om allt (även ikonen uppe till höger) och sparar direkt. */
    fun switchViewer(id: String) {
        if (state.viewers.none { it.id == id }) return
        edit { activeViewer = id }
    }

    /** Ta bort en profil och allt den sparat (favoriter, fortsätt titta, historik …). Den aktiva profilen kan inte tas bort. */
    fun removeViewer(id: String) {
        if (state.viewers.size <= 1 || id == state.activeViewer) return
        edit {
            viewers.removeAll { it.id == id }
            data.keys.removeAll { it.startsWith("$id@") }
        }
    }

    /** Första färgen som ingen annan profil använder (annars nästa i ordningen). */
    fun freeColor(): Int = (0 until 6).firstOrNull { c -> state.viewers.none { it.color % 6 == c } } ?: state.viewers.size

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch { delay(600); saveNow() }
    }

    @Synchronized
    fun saveNow() {
        try {
            val tmp = File(file.parentFile, "state.json.tmp")
            tmp.writeText(json.encodeToString(AppState.serializer(), state))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        } catch (e: Exception) { Log.e(e) }
    }
}

object Log {
    fun e(t: Throwable) = android.util.Log.e("AIPTV", t.message ?: t.toString(), t)
    fun i(msg: String) = android.util.Log.i("AIPTV", msg)
}
