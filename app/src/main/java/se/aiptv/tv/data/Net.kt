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

const val USER_AGENT = "VLC/3.0.21 LibVLC/3.0.21"

object Net {
    lateinit var cacheDir: File; private set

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
                chain.proceed(if (r.header("User-Agent") == null) r.newBuilder().header("User-Agent", USER_AGENT).build() else r)
            }
            .build()
    }

    fun init(ctx: Context) {
        cacheDir = File(ctx.filesDir, "cache").apply { mkdirs() }
    }

    suspend fun text(url: String, headers: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url)
        headers.forEach { (k, v) -> b.header(k, v) }
        client.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Servern svarade ${r.code}")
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
    suspend fun cached(key: String, url: String, maxAgeSec: Long, force: Boolean): File = withContext(Dispatchers.IO) {
        val safe = key.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val f = File(cacheDir, "$safe.json")
        val age = if (f.exists()) (System.currentTimeMillis() - f.lastModified()) / 1000 else Long.MAX_VALUE
        if (f.exists() && !force && age < maxAgeSec) return@withContext f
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

    fun clearCache() { cacheDir.listFiles()?.forEach { it.delete() } }
}
