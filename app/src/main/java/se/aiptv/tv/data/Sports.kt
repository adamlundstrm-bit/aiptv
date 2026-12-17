package se.aiptv.tv.data

import android.util.Xml
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class Fixture(
    val id: String, val start: Long, val home: String, val away: String, val homeLogo: String?, val awayLogo: String?,
    val status: String, val scoreHome: Int?, val scoreAway: Int?, val league: String,
) {
    val live get() = status in setOf("P1", "P2", "P3", "OT", "PT", "BT", "LIVE", "1H", "2H", "HT")
    val finished get() = status in setOf("FT", "AOT", "AP", "AET", "PEN")
}

class StandingRow(val pos: Int, val team: String, val teamId: Int, val logo: String?, val played: Int, val win: Int, val lose: Int, val diff: Int, val points: Int, val form: String)

class Broadcast(val title: String, val start: Long, val end: Long, val channel: Channel?, val channelName: String, val followId: String) {
    val liveNow get() = System.currentTimeMillis() in start until end
}

class F1Session(val name: String, val start: Long)
class F1Weekend(val round: Int, val name: String, val circuit: String, val place: String, val sessions: List<F1Session>) {
    val raceStart get() = sessions.lastOrNull()?.start ?: 0L
}
class DriverRow(val pos: Int, val name: String, val team: String, val points: String)

class LeaguePreset(val name: String, val slug: String, val sport: String)

object Sports {
    // Ligor som kan följas via sport-API:t (hockey).
    val leaguePresets = listOf(
        LeaguePreset("SHL", "shl", "hockey"),
        LeaguePreset("NHL", "nhl", "hockey"),
        LeaguePreset("SDHL", "sdhl", "hockey"),
        LeaguePreset("Liiga", "liiga", "hockey"),
    )

    // Motorsport och annat som följs via programguiden (ingen nyckel behövs).
    val motorPresets: List<Pair<String, List<String>>> = listOf(
        "MotoGP" to listOf("MotoGP", "Moto GP"),
        "WEC och Le Mans" to listOf("WEC", "Le Mans", "World Endurance"),
        "WRC rally" to listOf("WRC", "Rally"),
        "IndyCar" to listOf("IndyCar", "Indy 500"),
        "NASCAR" to listOf("NASCAR"),
        "Formel E" to listOf("Formel E", "Formula E"),
        "Speedway" to listOf("Speedway", "SGP"),
        "STCC och TCR" to listOf("STCC", "TCR"),
        "DTM" to listOf("DTM"),
        "Rallycross" to listOf("Rallycross", "World RX"),
    )
    val f1Keywords = listOf("Formel 1", "Formula 1", "F1")

    /** Vintersport – hittas i programguidens titlar (svenska och engelska namn). */
    val winterPresets: List<Pair<String, List<String>>> = listOf(
        "Vinterstudion" to listOf("Vinterstudion"),
        "Längdskidor" to listOf("Längdskidor", "Längdåkning", "Längdskidåkning", "Cross-Country", "Cross Country Skiing", "Tour de Ski", "Langlauf"),
        "Skidskytte" to listOf("Skidskytte", "Biathlon"),
        "Alpint" to listOf("Alpint", "Alpine Skiing", "Störtlopp", "Slalom", "Storslalom", "Super-G", "Downhill"),
        "Backhoppning" to listOf("Backhoppning", "Ski Jumping", "Nordisk kombination", "Nordic Combined"),
        "Vasaloppet" to listOf("Vasaloppet"),
        "Freestyle och snowboard" to listOf("Freestyle", "Snowboard", "Puckelpist", "Skicross", "Slopestyle"),
        "Konståkning" to listOf("Konståkning", "Figure Skating"),
        "Skridsko" to listOf("Skridsko", "Hastighetsåkning på skridsko", "Speed Skating"),
        "Bandy" to listOf("Bandy"),
        "Curling" to listOf("Curling"),
    )
    /** "All vintersport" = alla ovan i en bevakning. */
    val allWinterKeywords: List<String> get() = winterPresets.flatMap { it.second }.distinct()

    private val mem = HashMap<String, Pair<Long, Any>>()
    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> memo(key: String, ttlMs: Long, load: suspend () -> T): T {
        synchronized(mem) { mem[key]?.let { if (System.currentTimeMillis() - it.first < ttlMs) return it.second as T } }
        val v = load()
        synchronized(mem) { mem[key] = System.currentTimeMillis() to (v as Any) }
        return v
    }

    // ---------- Hockey via SportAPI.ai (https://sportapi.ai/docs) ----------
    val hasKey get() = Store.settings.sports.isNotBlank()
    private const val SPORTAPI = "https://sportapi.ai/api/hockey"

    /**
     * Gratisnivån ger 1 000 anrop per dag och nyckel, och den inbyggda nyckeln delas av alla TV:ar.
     * Därför sparas varje svar på disk (ligor 7 dagar, övrigt 2 timmar) och vid fel används senast sparade svar.
     */
    private suspend fun hockey(path: String): JSONObject {
        if (!hasKey) throw IOException("Ingen sport-nyckel – lägg in den under Inställningar")
        val f = File(File(Net.cacheDir, "sport2").apply { mkdirs() }, path.replace(Regex("[^A-Za-z0-9]"), "_") + ".json")
        val ttl = if (path.startsWith("/leagues/") && !path.endsWith("/games")) 7 * 86_400_000L else 2 * 3_600_000L
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < ttl) {
            try { return JSONObject(f.readText()) } catch (_: Exception) {}
        }
        return try {
            val j = Net.obj(SPORTAPI + path, mapOf("X-Api-Key" to Store.settings.sports, "Accept" to "application/json"))
            (j.opt("error") ?: j.opt("errors"))?.let { e -> if (e is String && e.isNotBlank()) throw IOException(e) }
            try { f.writeText(j.toString()) } catch (_: Exception) {}
            j
        } catch (e: Exception) {
            if (f.exists()) JSONObject(f.readText()) else throw e
        }
    }

    class LeagueRef(val id: Int, val name: String, val season: Int, val logo: String?, val slug: String = "")

    /** "2026-27" -> 2026. Säsong saknas: hösten räknas som ny säsong. */
    private fun seasonStart(s: String?): Int = s?.take(4)?.toIntOrNull() ?: run {
        val c = java.util.Calendar.getInstance()
        val y = c.get(java.util.Calendar.YEAR); if (c.get(java.util.Calendar.MONTH) >= 7) y else y - 1
    }
    private fun seasonStr(start: Int) = "$start-${((start + 1) % 100).toString().padStart(2, '0')}"

    private fun logoOf(o: JSONObject?): String? =
        o?.let { listOf("logo_url", "logo", "image").firstNotNullOfOrNull { k -> it.optString(k).takeIf { v -> v.isNotBlank() && v != "null" } } }

    suspend fun league(p: LeaguePreset): LeagueRef = memo("league:${p.slug}", 24 * 3_600_000L) {
        val j = hockey("/leagues/${p.slug}")
        val d = j.optJSONObject("data") ?: j
        var cur = d.optString("current_season").takeIf { it.isNotBlank() && it != "null" }
        if (cur == null) d.optJSONArray("seasons")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i)
                val name = o?.optString("season")?.ifBlank { o.optString("name") } ?: arr.optString(i)
                if (o?.optBoolean("current") == true || i == arr.length() - 1) cur = name
                if (o?.optBoolean("current") == true) break
            }
        }
        LeagueRef(d.optInt("id"), d.optString("name").ifBlank { p.name }, seasonStart(cur), logoOf(d), p.slug)
    }

    suspend fun standings(leagueId: Int, season: Int): List<StandingRow> = memo("st:$leagueId:$season", 3_600_000L) {
        val j = hockey("/standings/$leagueId?season=${seasonStr(season)}")
        val groups = j.optJSONArray("data") ?: return@memo emptyList<StandingRow>()
        // Flera grupper (t.ex. NHL:s divisioner): visa den största, för SHL finns bara en.
        var table: org.json.JSONArray? = null
        for (i in 0 until groups.length()) {
            val t = groups.optJSONObject(i)?.optJSONArray("table") ?: continue
            if (table == null || t.length() > table.length()) table = t
        }
        val rows = table ?: return@memo emptyList<StandingRow>()
        (0 until rows.length()).mapNotNull { i ->
            val o = rows.optJSONObject(i) ?: return@mapNotNull null
            val t = o.optJSONObject("team")
            val name = t?.optString("name")?.ifBlank { null } ?: o.optString("team").ifBlank { "?" }
            val won = o.optInt("won") + o.optInt("ot_won") + o.optInt("so_won")
            val lost = o.optInt("lost") + o.optInt("ot_lost") + o.optInt("so_lost")
            val form = listOf("last10", "streak").firstNotNullOfOrNull { k -> o.optString(k).takeIf { it.isNotBlank() && it != "null" } } ?: ""
            StandingRow(o.optInt("position", i + 1), name, t?.optInt("id") ?: o.optInt("team_id"), logoOf(t),
                o.optInt("played"), won, lost, o.optInt("goal_diff", o.optInt("goals_for") - o.optInt("goals_against")), o.optInt("points"), form)
        }.sortedBy { it.pos }
    }

    private fun parseStart(v: Any?): Long? = when (v) {
        is Number -> v.toLong().let { if (it < 10_000_000_000L) it * 1000 else it }
        is String -> listOf("yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mmXXX", "yyyy-MM-dd HH:mm:ss")
            .firstNotNullOfOrNull { f -> try { SimpleDateFormat(f, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(v)?.time } catch (_: Exception) { null } }
        else -> null
    }

    private fun gameOf(o: JSONObject): Fixture? {
        val start = parseStart(o.opt("start") ?: o.opt("date")) ?: return null
        val h = o.optJSONObject("home"); val a = o.optJSONObject("away")
        val st = o.optString("status").lowercase()
        val status = when {
            o.optBoolean("live") || st.contains("live") || st.contains("progress") -> "LIVE"
            st.contains("finish") || st.contains("final") || st.contains("ended") || st == "ft" -> "FT"
            else -> "NS"
        }
        fun score(t: JSONObject?) = t?.opt("score")?.toString()?.toIntOrNull()
        val league = o.optJSONObject("league")?.optString("name") ?: o.optString("league")
        return Fixture(o.optString("id"), start, h?.optString("name") ?: "?", a?.optString("name") ?: "?", logoOf(h), logoOf(a),
            status, if (status == "NS") null else score(h), if (status == "NS") null else score(a), league)
    }

    suspend fun fixtures(teamId: Int, season: Int): List<Fixture> = memo("fx:$teamId:$season", 2 * 3_600_000L) {
        val j = hockey("/teams/$teamId/games?season=${seasonStr(season)}&limit=200")
        val arr = j.optJSONArray("data") ?: return@memo emptyList<Fixture>()
        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { gameOf(it) } }.sortedBy { it.start }
    }

    /** Sökord för ett lag: hela namnet och ortsnamnet ("Luleå Hockey" -> "Luleå Hockey", "Luleå"). */
    fun teamKeywords(name: String): List<String> {
        val words = name.split(' ').filter { it.length > 2 }
        val stop = setOf("Hockey", "HC", "IF", "IK", "BK", "AIK", "HK", "Lakers", "Redhawks", "SK")
        val city = words.firstOrNull { it !in stop }
        return listOfNotNull(name, city).distinct()
    }

    // ---------- Formel 1 via Jolpica (ingen nyckel) ----------
    suspend fun f1Calendar(): List<F1Weekend> = memo("f1cal", 12 * 3_600_000L) {
        val j = Net.obj("https://api.jolpi.ca/ergast/f1/current.json?limit=40")
        val races = j.optJSONObject("MRData")?.optJSONObject("RaceTable")?.optJSONArray("Races") ?: return@memo emptyList<F1Weekend>()
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        fun at(o: JSONObject?): Long? {
            if (o == null) return null
            val d = o.optString("date"); val t = o.optString("time", "12:00:00Z").ifBlank { "12:00:00Z" }
            return try { fmt.parse(d + "T" + (if (t.endsWith("Z")) t else t + "Z"))?.time } catch (_: Exception) { null }
        }
        (0 until races.length()).mapNotNull { i ->
            val r = races.optJSONObject(i) ?: return@mapNotNull null
            val sessions = listOf(
                "Träning 1" to "FirstPractice", "Träning 2" to "SecondPractice", "Träning 3" to "ThirdPractice",
                "Sprintkval" to "SprintQualifying", "Sprintkval" to "SprintShootout", "Sprint" to "Sprint", "Kval" to "Qualifying",
            ).mapNotNull { (n, k) -> at(r.optJSONObject(k))?.let { F1Session(n, it) } }.toMutableList()
            at(r)?.let { sessions += F1Session("Race", it) }
            val c = r.optJSONObject("Circuit")
            F1Weekend(r.optInt("round"), r.optString("raceName"), c?.optString("circuitName") ?: "",
                listOfNotNull(c?.optJSONObject("Location")?.optString("locality"), c?.optJSONObject("Location")?.optString("country")).joinToString(", "),
                sessions.sortedBy { it.start })
        }
    }

    suspend fun f1Drivers(): List<DriverRow> = memo("f1drv", 6 * 3_600_000L) {
        val j = Net.obj("https://api.jolpi.ca/ergast/f1/current/driverStandings.json")
        val list = j.optJSONObject("MRData")?.optJSONObject("StandingsTable")?.optJSONArray("StandingsLists")?.optJSONObject(0)?.optJSONArray("DriverStandings")
            ?: return@memo emptyList<DriverRow>()
        (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val d = o.optJSONObject("Driver")
            DriverRow(o.optInt("position"), "${d?.optString("givenName")} ${d?.optString("familyName")}",
                o.optJSONArray("Constructors")?.optJSONObject(0)?.optString("name") ?: "", o.optString("points"))
        }
    }

    // ---------- Programguiden: hitta sändningar av det du följer ----------
    var broadcasts by mutableStateOf<List<Broadcast>>(emptyList()); private set
    var epgStatus by mutableStateOf(""); private set
    private val epgLock = Mutex()

    private fun followMatchers(): List<Pair<Follow, List<Regex>>> = Store.d.follows.map { f ->
        val kws = if (f.kind == "f1") f1Keywords else f.keywords
        f to kws.map { Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(it) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE) }
    }

    private val SPORT_HINT = Regex("hockey|shl|allsvenskan|nhl|ishockey|\\s[–-]\\s|\\svs\\.?\\s", RegexOption.IGNORE_CASE)

    /** Laddar ner hela programguiden (högst var 6:e timme) och plockar ut det som matchar det du följer. */
    suspend fun refreshBroadcasts(force: Boolean = false) = epgLock.withLock {
        val a = Store.account ?: return@withLock
        val matchers = followMatchers()   // tom lista går bra – programguiden läses ändå för "Sport just nu"
        epgStatus = "Söker i programguiden…"
        try {
            val f = withContext(Dispatchers.IO) {
                val file = File(Net.cacheDir, "${a.id}_xmltv.xml")
                if (force || !file.exists() || System.currentTimeMillis() - file.lastModified() > 6 * 3_600_000L) {
                    try { Net.download(Xtream.xmltvUrl(a), file) } catch (e: Exception) { if (!file.exists()) throw e }
                }
                file
            }
            val (b, sg, dg) = withContext(Dispatchers.Default) { parseXmltv(f, matchers) }
            broadcasts = b; sportGuide = sg; dartsGuide = dg
            epgStatus = ""
        } catch (e: Exception) {
            Log.e(e); epgStatus = "Programguiden kunde inte hämtas: ${e.message}"
        }
    }

    /** Alla dartsändningar i programguiden de närmaste 8 dagarna (för Dart-fliken), oavsett kanal. */
    var dartsGuide by mutableStateOf<List<Broadcast>>(emptyList()); private set

    /** Dart i programtiteln: "Dart", "Darts", "Dart-VM", "PDC", "Premier League Darts" … men inte "Dartmouth". */
    val DARTS = Regex("(?<![\\p{L}])(darts?|dart-vm|pdc)(?![\\p{L}])|world matchplay|grand slam of darts|alexandra palace", RegexOption.IGNORE_CASE)

    /** Dartsändningarna som visas: bara svenska kanaler om "Kanaler: Sverige" gäller och leverantören har sådana. */
    fun dartsVisible(): List<Broadcast> {
        if (!Store.settings.sportSweOnly || !Library.hasSwedish()) return dartsGuide
        return dartsGuide.filter { b -> b.channel != null && Library.isSwedish(b.channel) }
    }

    /** Allt som sänds på svenska sportkanaler det närmaste dygnet (för "Sport just nu" på startsidan). */
    var sportGuide by mutableStateOf<List<Broadcast>>(emptyList()); private set

    private val SPORT_CH = Regex("sport|eurosport|v sport|viasat|c more|tv4 fotboll|tv4 hockey|hockey|fotboll|golf|motor|sportkanalen|dazn", RegexOption.IGNORE_CASE)

    /** Sportkanaler i listan: kategori eller namn med sport i, och svenska om "bara svenska kanaler" gäller. */
    private fun sportChannels(): Map<String, Channel> {
        val l = Library.live ?: return emptyMap()
        val sportCats = l.cats.filter { SPORT_CH.containsMatchIn(it.name) }.map { it.id }.toSet()
        val sweOnly = Store.settings.sportSweOnly && Library.hasSwedish()
        val out = HashMap<String, Channel>()
        for (ch in l.channels) {
            val epg = ch.epgId?.lowercase() ?: continue
            if (!(ch.cats.any { it in sportCats } || SPORT_CH.containsMatchIn(ch.name))) continue
            if (sweOnly && !Library.isSwedish(ch)) continue
            if (!out.containsKey(epg)) out[epg] = ch
        }
        return out
    }

    private fun parseXmltv(file: File, matchers: List<Pair<Follow, List<Regex>>>): Triple<List<Broadcast>, List<Broadcast>, List<Broadcast>> {
        val now = System.currentTimeMillis()
        val sportCh = sportChannels()
        val guide = ArrayList<Broadcast>()
        val fmt = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
        val names = HashMap<String, String>()
        val found = ArrayList<Broadcast>()
        val darts = ArrayList<Broadcast>()
        val live = Library.live
        file.inputStream().buffered(1 shl 16).use { input ->
            val p = Xml.newPullParser()
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            p.setInput(input, null)
            var ev = p.eventType
            var curChan: String? = null
            var progChan = ""; var start = 0L; var stop = 0L; var title = ""; var desc = ""
            var inProg = false; var tag = ""
            while (ev != XmlPullParser.END_DOCUMENT) {
                when (ev) {
                    XmlPullParser.START_TAG -> {
                        tag = p.name
                        when (tag) {
                            "channel" -> curChan = p.getAttributeValue(null, "id")
                            "programme" -> {
                                inProg = true; title = ""; desc = ""
                                progChan = p.getAttributeValue(null, "channel") ?: ""
                                start = parseTime(fmt, p.getAttributeValue(null, "start"))
                                stop = parseTime(fmt, p.getAttributeValue(null, "stop"))
                            }
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (inProg && tag == "title" && title.isEmpty()) title = p.text.trim()
                        else if (inProg && tag == "desc" && desc.isEmpty()) desc = p.text.trim()
                        else if (curChan != null && tag == "display-name" && !names.containsKey(curChan!!)) names[curChan!!] = p.text.trim()
                    }
                    XmlPullParser.END_TAG -> {
                        when (p.name) {
                            "channel" -> curChan = null
                            "programme" -> {
                                inProg = false
                                if (title.length > 2 && stop > now && start < now + 86_400_000L) sportCh[progChan.lowercase()]?.let { ch ->
                                    guide += Broadcast(title, start, stop, ch, ch.name, "")
                                }
                                if (stop > now && start < now + 8 * 86_400_000L && title.isNotEmpty() && DARTS.containsMatchIn(title)) {
                                    // Samma programguide-id kan finnas på flera länders kanaler – välj den svenska om den finns.
                                    val cands = live?.byEpgId?.get(progChan.lowercase())
                                    val ch = cands?.firstOrNull { Library.isSwedish(it) } ?: cands?.firstOrNull()
                                    if (ch != null) darts += Broadcast(title, start, stop, ch, ch.name, "darts")
                                }
                                if (stop > now - 3_600_000L && start < now + 8 * 86_400_000L && title.isNotEmpty()) {
                                    for ((f, regs) in matchers) {
                                        if (regs.none { it.containsMatchIn(title) }) continue
                                        // Lag: kräver att det ser ut som en match, så att nyheter om orten inte räknas.
                                        if (f.kind == "team" && !SPORT_HINT.containsMatchIn("$title $desc")) continue
                                        // Samma programguide-id kan finnas på flera länders kanaler – välj den svenska om den finns.
                                        val cands = live?.byEpgId?.get(progChan.lowercase())
                                        val ch = cands?.firstOrNull { Library.isSwedish(it) } ?: cands?.firstOrNull()
                                        found += Broadcast(title, start, stop, ch, ch?.name ?: names[progChan] ?: progChan, f.id)
                                    }
                                }
                            }
                        }
                        tag = ""
                    }
                }
                ev = p.next()
            }
        }
        // Samma sändning på flera kanaler: behåll kanaler som finns i listan först.
        val sorted = found.sortedWith(compareBy<Broadcast> { it.start }.thenBy { if (it.channel != null) 0 else 1 })
            .distinctBy { it.followId + it.title + it.start + (it.channel?.key ?: it.channelName) }
        return Triple(sorted, guide.sortedBy { it.start }, darts.sortedBy { it.start }.distinctBy { it.title + it.start + it.channel?.key })
    }

    private fun parseTime(fmt: SimpleDateFormat, s: String?): Long {
        if (s.isNullOrBlank()) return 0
        val t = s.trim()
        return try { fmt.parse(if (t.length > 14 && t[14] == ' ') t else t.take(14) + " +0000")?.time ?: 0 } catch (_: Exception) { 0 }
    }

    /** Sändningar som hör till en viss match (samma tid ±3 h och något av lagens namn i titeln). */
    fun broadcastsFor(fx: Fixture): List<Broadcast> {
        val words = (teamKeywords(fx.home) + teamKeywords(fx.away)).map { norm(it) }
        return visible().filter { b -> kotlin.math.abs(b.start - fx.start) < 3 * 3_600_000L && words.any { w -> norm(b.title).contains(w) } }
    }

    fun broadcastsFor(followId: String) = visible().filter { it.followId == followId }

    /** Sändningar som visas: bara på svenska kanaler i listan (om inställningen är på och leverantören har svenska kanaler). */
    fun visible(): List<Broadcast> {
        if (!Store.settings.sportSweOnly || !Library.hasSwedish()) return broadcasts
        return broadcasts.filter { b -> b.channel != null && Library.isSwedish(b.channel) }
    }
}
