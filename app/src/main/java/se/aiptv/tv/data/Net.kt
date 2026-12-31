package se.aiptv.tv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** Identiteter att visa IPTV-servern. Nekar servern en (t.ex. spärrar VLC) provar spelaren nästa och minns den som fungerar. */
val USER_AGENTS = listOf(
    "VLC/3.0.21 LibVLC/3.0.21",
    "okhttp/4.12.0",
    "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
)
val USER_AGENT: String get() = USER_AGENTS[Store.settings.uaIdx.mod(USER_AGENTS.size)]

object Net {
    lateinit var cacheDir: File; private set
    var appContext: Context? = null; private set

    val client: OkHttpClient by lazy {
        // Många IPTV-servrar har självsignerade certifikat – vi litar på dem precis som VLC gör.
        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        })
        val ssl = SSLContext.getInstance("TLS").apply { init(null, trustAll, SecureRandom()) }
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .sslSocketFactory(ssl.socketFactory, trustAll[0] as X509TrustManager)
            .hostnameVerifier { _, _ -> true }
            .followRedirects(true)
            .addInterceptor { chain ->
                val r = chain.request()
                // VLC-identitet bara mot IPTV-servern – sport-, film- och uppdateringstjänster får en vanlig app-identitet.
                val ua = if (r.url.host in PUBLIC_HOSTS || PUBLIC_HOSTS.any { r.url.host.endsWith(".$it") }) APP_AGENT else USER_AGENT
                chain.proceed(if (r.header("User-Agent") == null) r.newBuilder().header("User-Agent", ua).build() else r)
            }
            .build()
    }

    private val PUBLIC_HOSTS = setOf("api-sports.io", "themoviedb.org", "tmdb.org", "jolpi.ca", "sportapi.ai", "theintrodb.org", "imdb.com", "imdbws.com", "github.com", "githubusercontent.com")
    private val APP_AGENT = "AIPTV/${se.aiptv.tv.BuildConfig.VERSION_NAME} (Android TV)"

    /** Gör ett läsbart fel av ett nekat svar, med tjänstens eget meddelande om det finns. */
    private fun httpError(code: Int, body: String): IOException {
        val msg = try {
            val j = org.json.JSONObject(body)
            listOf("message", "status_message", "error").firstNotNullOfOrNull { k -> j.optString(k).takeIf { it.isNotBlank() } }
                ?: j.optJSONObject("errors")?.let { e -> e.keys().asSequence().joinToString(", ") { e.optString(it) } }
        } catch (_: Exception) { null }
        return IOException("Servern svarade $code" + (msg?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""))
    }

    fun init(ctx: Context) {
        appContext = ctx.applicationContext
        cacheDir = File(ctx.filesDir, "cache").apply { mkdirs() }
    }

    suspend fun text(url: String, headers: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url)
        headers.forEach { (k, v) -> b.header(k, v) }
        client.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) throw httpError(r.code, try { r.body?.string()?.take(2000) ?: "" } catch (_: Exception) { "" })
            r.body?.string() ?: ""
        }
    }

    suspend fun obj(url: String, headers: Map<String, String> = emptyMap()): JSONObject {
        val t = text(url, headers).trim().removePrefix("﻿")
        return if (t.startsWith("[")) JSONObject().put("list", JSONArray(t)) else JSONObject(t)
    }

    /** Laddar ner till fil (atomiskt). */
    suspend fun download(url: String, target: File, headers: Map<String, String> = emptyMap()): File = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url)
        headers.forEach { (k, v) -> b.header(k, v) }
        client.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Servern svarade ${r.code}")
            val tmp = File(target.parentFile, target.name + ".tmp")
            target.parentFile?.mkdirs()
            r.body!!.byteStream().use { inp -> tmp.outputStream().use { inp.copyTo(it, 1 shl 16) } }
            if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
        }
        target
    }

    /**
     * Cachad hämtning av stora listor: används i [maxAgeSec] sekunder, och vid fel används gammal fil hellre än ingen.
     */
    suspend fun cached(key: String, url: String, maxAgeSec: Long, force: Boolean, staleOk: Boolean = false): File = withContext(Dispatchers.IO) {
        val safe = key.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val f = File(cacheDir, "$safe.json")
        val age = if (f.exists()) (System.currentTimeMillis() - f.lastModified()) / 1000 else Long.MAX_VALUE
        // staleOk: en gammal fil duger just nu (den hämtas om i bakgrunden i stället för att starten får vänta).
        if (f.exists() && !force && (staleOk || age < maxAgeSec)) return@withContext f
        try {
            val tmp = File(cacheDir, "$safe.dl")
            download(url, tmp)
            val head = tmp.inputStream().use { s -> ByteArray(400).let { b -> val n = s.read(b); if (n > 0) String(b, 0, n) else "" } }
                .trimStart('﻿', ' ', '\n', '\r', '\t')
            if (head.isEmpty() || (head[0] != '[' && head[0] != '{')) throw IOException("Servern skickade inte giltig data (fel inloggning?)")
            if (head[0] == '{' && head.contains("\"user_info\"")) throw IOException("Inloggningen nekades av servern")
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            f
        } catch (e: Exception) {
            if (f.exists()) f else throw e
        }
    }

    /** Saknas filen, eller är den äldre än [maxAgeSec]? */
    fun isStale(key: String, maxAgeSec: Long): Boolean {
        val f = File(cacheDir, key.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")
        return !f.exists() || (System.currentTimeMillis() - f.lastModified()) / 1000 >= maxAgeSec
    }

    fun clearCache() { cacheDir.listFiles()?.forEach { it.delete() } }
}
