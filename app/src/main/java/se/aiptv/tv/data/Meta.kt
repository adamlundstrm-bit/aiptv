package se.aiptv.tv.data

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.URLEncoder
import java.util.zip.GZIPInputStream

class CastMember(val name: String, val role: String, val photo: String?)

class Meta(
    val title: String, val overview: String, val backdrop: String?, val poster: String?, val year: String,
    val runtime: String, val genres: String, val cast: List<CastMember>, val director: String,
    val imdbId: String?, val trailer: String?, val tmdbRating: Float,
    val tmdbId: String? = null,
)

/** Betyg från IMDb (laddas ner som fil en gång i veckan) + beskrivning, bilder och skådespelare från TMDB. */
object MetaRepo {
    private const val IMG = "https://image.tmdb.org/t/p/"
    private val mem = HashMap<String, Meta?>()
    private val dir by lazy { File(Net.cacheDir, "meta").apply { mkdirs() } }

    val hasTmdb get() = Store.settings.tmdb.isNotBlank()

    /** Filen där filmfakta för ett TMDB-id sparas (samma som [get] använder). key = "movie:123" eller "tv:123". */
    internal fun cacheFile(key: String) = File(dir, key.hashCode().toString() + ".json")

    private fun tmdbUrl(path: String, extra: String = ""): Pair<String, Map<String, String>> {
        val key = Store.settings.tmdb
        return if (key.length > 40) ("https://api.themoviedb.org/3$path?language=sv-SE$extra" to mapOf("Authorization" to "Bearer $key"))
        else ("https://api.themoviedb.org/3$path?api_key=$key&language=sv-SE$extra" to emptyMap())
    }

    suspend fun tmdb(path: String, extra: String = ""): JSONObject {
        val (u, h) = tmdbUrl(path, extra)
        return Net.obj(u, h)
    }

    private val CLEAN = Regex("^\\s*[\\[|(]?\\s*[A-Za-z]{2,6}\\s*[\\]|):\\-]+\\s*|\\[[^\\]]*]|\\([^)]*\\)|\\b(19|20)\\d{2}\\b|\\b(4K|UHD|FHD|HD|SD|MULTI|SUB|DUB|HEVC)\\b", RegexOption.IGNORE_CASE)
    fun cleanTitle(s: String) = s.replace(CLEAN, " ").replace(Regex("[._]+"), " ").replace(Regex("\\s{2,}"), " ").trim()

    /** kind = "movie" eller "tv". */
    suspend fun get(kind: String, title: String, year: String, tmdbId: String?): Meta? {
        if (!hasTmdb) return null
        val key = "$kind:${tmdbId ?: (cleanTitle(title) + "|" + year)}"
        synchronized(mem) { if (mem.containsKey(key)) return mem[key] }
        val m = withContext(Dispatchers.IO) {
            val f = File(dir, key.hashCode().toString() + ".json")
            try {
                val j = if (f.exists() && System.currentTimeMillis() - f.lastModified() < 30L * 86_400_000) JSONObject(f.readText())
                else {
                    var id = tmdbId
                    if (id == null) {
                        val q = URLEncoder.encode(cleanTitle(title), "UTF-8")
                        val yr = if (year.isNotBlank()) (if (kind == "movie") "&year=$year" else "&first_air_date_year=$year") else ""
                        var res = tmdb("/search/$kind", "&query=$q$yr").optJSONArray("results")
                        if ((res == null || res.length() == 0) && yr.isNotEmpty()) res = tmdb("/search/$kind", "&query=$q").optJSONArray("results")
                        id = res?.optJSONObject(0)?.optInt("id")?.takeIf { it > 0 }?.toString()
                    }
                    val fetched = if (id == null) JSONObject().put("none", true)
                    else {
                        val d = tmdb("/$kind/$id", "&append_to_response=credits,external_ids,videos")
                        if (d.optString("overview").isBlank()) {
                            // Ingen svensk text: ta den engelska.
                            try {
                                val (u2, h2) = tmdbUrl("/$kind/$id")
                                d.put("overview", Net.obj(u2.replace("language=sv-SE", "language=en-US"), h2).optString("overview"))
                            } catch (_: Exception) {}
                        }
                        d
                    }
                    f.writeText(fetched.toString())
                    fetched
                }
                if (j.optBoolean("none")) null else parse(kind, j)
            } catch (e: Exception) { Log.e(e); null }
        }
        synchronized(mem) { mem[key] = m }
        return m
    }

    private fun parse(kind: String, j: JSONObject): Meta {
        val credits = j.optJSONObject("credits")
        val castArr = credits?.optJSONArray("cast")
        val cast = (0 until minOf(castArr?.length() ?: 0, 16)).mapNotNull { i ->
            castArr!!.optJSONObject(i)?.let { c -> CastMember(c.optString("name"), c.optString("character"), c.optString("profile_path").takeIf { it.isNotBlank() && it != "null" }?.let { IMG + "w185" + it }) }
        }
        val crew = credits?.optJSONArray("crew")
        var director = ""
        if (crew != null) for (i in 0 until crew.length()) { val c = crew.optJSONObject(i); if (c?.optString("job") == "Director") { director = c.optString("name"); break } }
        if (director.isEmpty()) {
            val cb = j.optJSONArray("created_by")
            if (cb != null && cb.length() > 0) director = (0 until cb.length()).joinToString(", ") { cb.optJSONObject(it)?.optString("name") ?: "" }
        }
        val genresArr = j.optJSONArray("genres")
        val genres = (0 until (genresArr?.length() ?: 0)).joinToString(", ") { genresArr!!.optJSONObject(it).optString("name") }
        val runtime = if (kind == "movie") j.optInt("runtime").let { if (it > 0) "${it / 60} h ${it % 60} min" else "" }
        else j.optInt("number_of_seasons").let { if (it > 0) "$it säsong" + (if (it > 1) "er" else "") else "" }
        val vids = j.optJSONObject("videos")?.optJSONArray("results")
        var trailer: String? = null
        if (vids != null) for (i in 0 until vids.length()) { val v = vids.optJSONObject(i); if (v?.optString("site") == "YouTube" && v.optString("type") == "Trailer") { trailer = v.optString("key"); break } }
        val imdb = j.optString("imdb_id").ifBlank { j.optJSONObject("external_ids")?.optString("imdb_id") ?: "" }.takeIf { it.startsWith("tt") }
        val date = j.optString(if (kind == "movie") "release_date" else "first_air_date")
        fun img(p: String?, size: String) = p?.takeIf { it.isNotBlank() && it != "null" }?.let { IMG + size + it }
        return Meta(
            title = j.optString(if (kind == "movie") "title" else "name"), overview = j.optString("overview"),
            backdrop = img(j.optString("backdrop_path"), "w1280"), poster = img(j.optString("poster_path"), "w500"),
            year = date.take(4), runtime = runtime, genres = genres, cast = cast, director = director,
            imdbId = imdb, trailer = trailer, tmdbRating = j.optDouble("vote_average", 0.0).toFloat(),
            tmdbId = j.optInt("id").takeIf { it > 0 }?.toString(),
        )
    }
}

/**
 * IMDb-betyg från IMDb:s egna datafiler (för personligt, icke-kommersiellt bruk).
 * Lagras kompakt: id, betyg och antal röster packat i en Long per titel, sorterat för snabb sökning.
 */
object Imdb {
    private const val URL = "https://datasets.imdbws.com/title.ratings.tsv.gz"
    private var data: LongArray? = null
        set(v) { field = v; readyState = v != null }
    private val lock = Mutex()
    private val file by lazy { File(Net.cacheDir, "imdb_ratings.bin") }

    /** Blir sant när betygen är inlästa – skärmar som läser den ritas om då. */
    private var readyState by androidx.compose.runtime.mutableStateOf(false)
    val ready get() = readyState

    /** Läser redan nedladdade betyg från disk direkt vid start (utan att hämta nytt). */
    suspend fun loadQuick() = lock.withLock {
        withContext(Dispatchers.IO) { if (data == null && file.exists()) data = try { load() } catch (_: Throwable) { null } }
    }

    suspend fun ensure() = lock.withLock {
        withContext(Dispatchers.IO) {
            try {
                val old = !file.exists() || System.currentTimeMillis() - file.lastModified() > 7L * 86_400_000
                if (old) build()
                if (data == null && file.exists()) data = load()
            } catch (e: OutOfMemoryError) {
                data = null; System.gc()   // IMDb-betyg hoppas över hellre än att appen kraschar
            } catch (e: Exception) {
                Log.e(e)
                if (data == null && file.exists()) data = try { load() } catch (_: Throwable) { null }
            }
        }
    }

    private suspend fun build() {
        // Färdig fil från GitHub (byggs varje natt) – annars räknar TV:n fram den själv som förut.
        if (DataFeed.imdb(file)) { data = load(); return }
        val gz = File(Net.cacheDir, "imdb_ratings.tsv.gz")
        Net.download(URL, gz)
        var arr = LongArray(1_600_000)
        var n = 0
        GZIPInputStream(gz.inputStream().buffered(1 shl 16)).bufferedReader().useLines { lines ->
            for (line in lines) {
                if (!line.startsWith("tt")) continue
                val t1 = line.indexOf('\t'); val t2 = line.indexOf('\t', t1 + 1)
                if (t1 < 0 || t2 < 0) continue
                val votes = line.substring(t2 + 1).trim().toIntOrNull() ?: continue
                if (votes < 50) continue
                val id = line.substring(2, t1).toIntOrNull() ?: continue
                val r = ((line.substring(t1 + 1, t2).toFloatOrNull() ?: continue) * 10).toLong()
                if (n == arr.size) arr = arr.copyOf(arr.size * 2)
                arr[n++] = (id.toLong() shl 32) or (r shl 22) or minOf(votes, 4_194_303).toLong()
            }
        }
        val sorted = arr.copyOf(n).also { it.sort() }
        DataOutputStream(File(Net.cacheDir, "imdb_ratings.tmp").outputStream().buffered()).use { o ->
            o.writeInt(sorted.size); for (v in sorted) o.writeLong(v)
        }
        File(Net.cacheDir, "imdb_ratings.tmp").renameTo(file)
        gz.delete()
        data = sorted
    }

    private fun load(): LongArray = DataInputStream(file.inputStream().buffered(1 shl 16)).use { i ->
        val n = i.readInt(); LongArray(n) { i.readLong() }
    }

    /** Betyg (t.ex. 7.8) och antal röster för ett IMDb-id ("tt0111161"). */
    fun rating(imdbId: String?): Pair<Float, Int>? {
        val d = data ?: return null
        val id = imdbId?.removePrefix("tt")?.toIntOrNull() ?: return null
        var lo = 0; var hi = d.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val mId = (d[mid] ushr 32).toInt()
            when {
                mId < id -> lo = mid + 1
                mId > id -> hi = mid - 1
                else -> return (((d[mid] shr 22) and 0x3FF).toFloat() / 10f) to (d[mid] and 0x3FFFFF).toInt()
            }
        }
        return null
    }
}
