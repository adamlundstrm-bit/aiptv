package se.aiptv.tv.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

class DartPlayer(val name: String, val country: String, val seed: Int?, val avg: String?) {
    val swedish get() = country == "SWE"
}

class DartMatch(
    val no: Int, val round: String, val session: String, val start: Long,
    val p1: DartPlayer, val p2: DartPlayer, val s1: Int?, val s2: Int?, val winner: Int, val sets: List<Pair<Int, Int>>,
) {
    val finished get() = winner != 0
    /** Spelarna är inte klara än (t.ex. andra omgången innan första är spelad). */
    val undecided get() = p1.name.isBlank() || p2.name.isBlank()
    val swedish get() = p1.swedish || p2.swedish
    val roundName get() = roundName(round)
}

fun roundName(r: String) = when (r) {
    "QF" -> "Kvartsfinal"; "SF" -> "Semifinal"; "F" -> "Final"; "" -> ""; else -> "Omgång $r"
}

/** En turnering i kalendern. [start] är dagens början och [end] dagens slut (lokal tid). */
class DartEvent(val name: String, val tour: String, val kind: String, val start: Long, val end: Long, val place: String, val country: String) {
    fun ongoing(now: Long = System.currentTimeMillis()) = now in start..end
    val swedish get() = country == "Sverige"
}

class DartTournament(val name: String, val matches: List<DartMatch>)

class DartFeed(val generated: Long, val source: String, val events: List<DartEvent>, val tournaments: List<DartTournament>)

/**
 * Dart-fliken: kalendern och spelschemat med resultat tas fram av GitHub (.github/workflows/darts.yml, från Wikipedia)
 * och läggs som darts.json i data-releasen. Sändningarna hittas i programguiden (Sports.dartsGuide).
 */
object Darts {
    var feed by mutableStateOf<DartFeed?>(null); private set
    var status by mutableStateOf(""); private set
    private val lock = Mutex()
    private var fetchedAt = 0L

    /** Visar förra gångens fil direkt och hämtar en ny om den senaste är äldre än tio minuter. */
    suspend fun load(force: Boolean = false) = lock.withLock {
        withContext(Dispatchers.IO) {
            val file = File(Net.cacheDir, "darts.json")
            if (feed == null && file.exists()) feed = try { parse(file.readText()) } catch (e: Exception) { Log.e(e); null }
            if (!force && System.currentTimeMillis() - fetchedAt < 10 * 60_000L) return@withContext
            val url = DataFeed.url("darts.json")
            if (url == null) { if (feed == null) status = "Dartdatan finns inte i den här versionen av appen."; return@withContext }
            try {
                val text = Net.text(url)
                val f = parse(text)
                file.writeText(text)
                feed = f; fetchedAt = System.currentTimeMillis(); status = ""
            } catch (e: Exception) {
                Log.e(e)
                if (feed == null) status = "Dartdatan kunde inte hämtas just nu. Sändningarna nedan kommer från programguiden."
            }
        }
    }

    fun parse(text: String, zone: ZoneId = ZoneId.systemDefault()): DartFeed {
        val j = JSONObject(text)
        val events = j.optJSONArray("events")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                try {
                    val s = LocalDate.parse(o.getString("start")); val e = LocalDate.parse(o.getString("end"))
                    DartEvent(o.optString("name"), o.optString("tour"), o.optString("kind"),
                        s.atStartOfDay(zone).toInstant().toEpochMilli(), e.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1,
                        o.optString("place"), o.optString("country"))
                } catch (_: Exception) { null }
            }
        } ?: emptyList()
        val tournaments = j.optJSONArray("tournaments")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val ms = o.optJSONArray("matches") ?: return@mapNotNull null
                DartTournament(o.optString("name"), (0 until ms.length()).mapNotNull { k -> ms.optJSONObject(k)?.let(::match) }.sortedBy { it.start })
            }
        } ?: emptyList()
        return DartFeed(j.optLong("generated") * 1000, j.optString("source"), events.sortedBy { it.start }, tournaments)
    }

    private fun player(o: JSONObject?) = DartPlayer(
        o?.optString("name").orEmpty(), o?.optString("country").orEmpty(),
        o?.takeIf { it.has("seed") && !it.isNull("seed") }?.optInt("seed"),
        o?.takeIf { it.has("avg") && !it.isNull("avg") }?.optString("avg"),
    )

    private fun match(o: JSONObject): DartMatch {
        fun int(k: String) = if (o.has(k) && !o.isNull(k)) o.optInt(k) else null
        val sets = o.optJSONArray("sets")?.let { a ->
            (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { it.optInt(0) to it.optInt(1) } }
        } ?: emptyList()
        return DartMatch(o.optInt("no"), o.optString("round"), o.optString("session"), o.optLong("start") * 1000,
            player(o.optJSONObject("p1")), player(o.optJSONObject("p2")), int("s1"), int("s2"), o.optInt("winner"), sets)
    }

    /** Turneringen som pågår (eller börjar snart) och har ett spelschema. */
    fun current(): DartTournament? = feed?.tournaments?.firstOrNull { it.matches.isNotEmpty() }

    /** Matcherna en viss dag (lokal tid), i spelordning. */
    fun matchesOn(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<DartMatch> {
        val t = current() ?: return emptyList()
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return t.matches.filter { it.start in from until to }
    }

    /** Nästa dag med matcher efter i dag, om i dag är speluppehåll (t.ex. julen). */
    fun nextPlayDay(after: LocalDate, zone: ZoneId = ZoneId.systemDefault()): LocalDate? {
        val from = after.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val m = current()?.matches?.firstOrNull { it.start >= from } ?: return null
        return java.time.Instant.ofEpochMilli(m.start).atZone(zone).toLocalDate()
    }
}
