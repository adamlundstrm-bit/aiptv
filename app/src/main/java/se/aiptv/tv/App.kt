package se.aiptv.tv

import android.app.Application
import se.aiptv.tv.data.Net
import se.aiptv.tv.data.Store
import se.aiptv.tv.player.Actions
import se.aiptv.tv.player.Player

class App : Application(), coil.ImageLoaderFactory {
    /**
     * Bildladdare för hela appen: kan visa SVG-loggor och skickar sport-nyckeln till sportapi.ai
     * (deras lagloggor hämtas via API:t och kräver nyckeln).
     */
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .okHttpClient {
            se.aiptv.tv.data.Net.client.newBuilder().addInterceptor { chain ->
                val r = chain.request()
                val key = se.aiptv.tv.data.Store.settings.sports
                chain.proceed(if (r.url.host.endsWith("sportapi.ai") && key.isNotBlank()) r.newBuilder().header("X-Api-Key", key).build() else r)
            }.build()
        }
        .components { add(coil.decode.SvgDecoder.Factory()) }
        // Bilder sparas på TV:n (upp till 600 MB) och återanvänds direkt, även om servern säger annat.
        .diskCache { coil.disk.DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(600L * 1024 * 1024).build() }
        .memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(0.30).build() }
        .respectCacheHeaders(false)
        .allowRgb565(true)
        .crossfade(120)
        .build()

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        Net.init(this)
        Store.init(this)
        // Förra gångens startsida läses redan nu, parallellt med att fönstret skapas.
        se.aiptv.tv.data.HomeCache.preload()
        // VLC startas i bakgrunden (tidigare här, vilket fördröjde hela appstarten).
        Player.init(this)
        Actions.install(this)
    }
}

/** Sparar felet om appen kraschar, så att det kan visas (och skannas av med mobilen) vid nästa start. */
object CrashLog {
    private lateinit var file: java.io.File
    fun install(app: Application) {
        file = java.io.File(app.filesDir, "crash.txt")
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(sw))
                file.writeText("AIP TV ${BuildConfig.VERSION_NAME} | Android ${android.os.Build.VERSION.RELEASE} | ${android.os.Build.MODEL}\n" + sw.toString().take(6000))
            } catch (_: Throwable) {}
            prev?.uncaughtException(t, e)
        }
    }
    fun read(): String? = try { if (::file.isInitialized && file.exists()) file.readText() else null } catch (_: Exception) { null }
    fun clear() { try { file.delete() } catch (_: Exception) {} }
}
