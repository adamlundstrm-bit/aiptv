package se.aiptv.tv.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * TheIntroDB (theintrodb.org) – gratis, gemenskapsdriven databas med tider för intro, sammanfattning
 * och eftertexter, uppslagna på TMDB-id. Används för att visa "Nästa avsnitt" när eftertexterna börjar.
 * Svaret tolkas tåligt (sekunder eller millisekunder, lista eller objekt), och saknas avsnittet används
 * appens reservregel (60 s före slutet).
 */
object IntroDb {
    private val mem = HashMap<String, Long?>()

    suspend fun creditsStart(tmdbId: String, season: Int, episode: Int): Long? {
        val key = "$tmdbId:$season:$episode"
        synchronized(mem) { if (mem.containsKey(key)) return mem[key] }
        val urls = listOf(
            "https://api.theintrodb.org/v2/media?tmdb_id=$tmdbId&season=$season&episode=$episode",
            "https://api.theintrodb.org/v1/media?tmdb_id=$tmdbId&season=$season&episode=$episode",
        )
        var result: Long? = null
        for (u in urls) {
            result = try { findCredits(Net.obj(u)) } catch (_: Exception) { null }
            if (result != null) break
        }
        synchronized(mem) { mem[key] = result }
        return result
    }

    /** Letar upp eftertexternas start i svaret, var den än ligger. */
    private fun findCredits(j: JSONObject): Long? {
        // Direkt: {"credits": [...]} eller {"credits": {...}}, eventuellt inne i "data"/"segments"/"media".
        for (k in listOf("credits", "outro", "ending")) {
            j.opt(k)?.let { v -> startOf(v)?.let { return it } }
        }
        for (k in listOf("data", "segments", "media", "result")) {
            when (val v = j.opt(k)) {
                is JSONObject -> findCredits(v)?.let { return it }
                is JSONArray -> for (i in 0 until v.length()) {
                    val o = v.optJSONObject(i) ?: continue
                    val type = (o.optString("segment").ifBlank { o.optString("type") }).lowercase()
                    if (type == "credits" || type == "outro") startOf(o)?.let { return it }
                    findCredits(o)?.let { return it }
                }
            }
        }
        return null
    }

    private fun startOf(v: Any?): Long? = when (v) {
        is JSONArray -> (0 until v.length()).mapNotNull { startOf(v.opt(it)) }.minOrNull()
        is JSONObject -> when {
            v.has("start_ms") && !v.isNull("start_ms") -> v.optLong("start_ms")
            v.has("startMs") && !v.isNull("startMs") -> v.optLong("startMs")
            v.has("start_sec") && !v.isNull("start_sec") -> (v.optDouble("start_sec") * 1000).toLong()
            v.has("start") && !v.isNull("start") -> v.optDouble("start").let { if (it > 100_000) it.toLong() else (it * 1000).toLong() }
            else -> null
        }?.takeIf { it > 60_000 }   // eftertexter börjar inte första minuten – skydd mot felaktig data
        else -> null
    }
}
