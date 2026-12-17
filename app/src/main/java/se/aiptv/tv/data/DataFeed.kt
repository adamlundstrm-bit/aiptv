package se.aiptv.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * Färdigräknad data som GitHub tar fram varje natt (se .github/workflows/data.yml), så att TV:n slipper
 * göra grovjobbet själv: IMDb-betygen (1,5 miljoner rader) och TMDB:s topplistor/trender.
 * Ligger som en egen release ("data") i samma repo som appen. Går något fel gör TV:n som förut.
 */
object DataFeed {
    private val base: String? by lazy {
        val u = se.aiptv.tv.BuildConfig.UPDATE_URL
        if (!u.contains("/releases/")) null else u.substringBefore("/releases/") + "/releases/download/data/"
    }

    /** Adressen till en fil i data-releasen, eller null om appen inte vet var releaserna ligger. */
    fun url(file: String): String? = base?.plus(file)

    /** IMDb-betygen i appens eget format (redan sorterade), packade. Skrivs till [target]. Returnerar false om det inte gick. */
    suspend fun imdb(target: File): Boolean = withContext(Dispatchers.IO) {
        val b = base ?: return@withContext false
        val gz = File(target.parentFile, "imdb_feed.bin.gz")
        try {
            Net.download(b + "imdb_ratings.bin.gz", gz)
            val tmp = File(target.parentFile, target.name + ".feed")
            GZIPInputStream(gz.inputStream().buffered(1 shl 16)).use { inp -> tmp.outputStream().use { inp.copyTo(it, 1 shl 16) } }
            // Rimlighetskontroll: antal poster först, sedan 8 byte per post.
            val n = java.io.DataInputStream(tmp.inputStream()).use { it.readInt() }
            if (n < 100_000 || tmp.length() != 4L + n * 8L) { tmp.delete(); return@withContext false }
            if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
            true
        } catch (e: Exception) { Log.e(e); false } finally { gz.delete() }
    }

    /**
     * TMDB-svaren för Upptäck (topplistor, trender, tjänsterna) i en enda fil. Packas upp till samma filer som
     * [Discover] annars hämtar en och en (46 anrop), så att de räknas som färska. Hämtas högst var sjätte timme.
     */
    suspend fun tmdb(dir: File) = withContext(Dispatchers.IO) {
        val b = base ?: return@withContext
        // Användarens egen TMDB-nyckel kan ge annat språk/urval – då hämtas allt direkt som förut.
        if (Store.settings.tmdbKey.isNotBlank()) return@withContext
        val marker = File(dir, "_feed")
        if (marker.exists() && System.currentTimeMillis() - marker.lastModified() < 6 * 3_600_000L) return@withContext
        try {
            val j = Net.obj(b + "tmdb.json")
            val gen = j.optLong("generated")
            if (gen <= 0 || System.currentTimeMillis() / 1000 - gen > 2 * 86_400) return@withContext   // för gammal: hämta själv
            val pages = j.optJSONObject("pages") ?: return@withContext
            for (name in pages.keys()) {
                if (!name.matches(Regex("[A-Za-z0-9_]+"))) continue
                val p: JSONObject = pages.optJSONObject(name) ?: continue
                File(dir, "$name.json").writeText(p.toString())
            }
            meta()
            marker.writeText(gen.toString()); marker.setLastModified(System.currentTimeMillis())
        } catch (e: Exception) { Log.e(e) }
    }

    /**
     * Filmfakta (beskrivning, bilder, skådespelare, trailer) för allt i topplistorna och trenderna, så att
     * toppkortet och filmsidorna visas direkt utan att TV:n frågar TMDB om varje titel.
     */
    private suspend fun meta() {
        val b = base ?: return
        try {
            val gz = File(Net.cacheDir, "meta_feed.json.gz")
            Net.download(b + "meta.json.gz", gz)
            val text = try { GZIPInputStream(gz.inputStream().buffered(1 shl 16)).bufferedReader().readText() } finally { gz.delete() }
            val items = JSONObject(text).optJSONObject("items") ?: return
            for (key in items.keys()) {
                if (!key.matches(Regex("(movie|tv):\\d+"))) continue
                val o = items.optJSONObject(key) ?: continue
                MetaRepo.cacheFile(key).writeText(o.toString())
            }
        } catch (e: Exception) { Log.e(e) }
    }
}
