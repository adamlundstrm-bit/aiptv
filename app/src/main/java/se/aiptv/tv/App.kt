package se.aiptv.tv

import android.app.Application
import se.aiptv.tv.data.Net
import se.aiptv.tv.data.Store
import se.aiptv.tv.player.Actions
import se.aiptv.tv.player.Player

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        Net.init(this)
        Store.init(this)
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
