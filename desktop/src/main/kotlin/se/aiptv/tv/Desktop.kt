package se.aiptv.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Länkar från Google TV finns inte på datorn, men AppRoot läser fältet. */
object DeepLink { var pending by mutableStateOf<String?>(null) }

/** Sparar felet om appen kraschar, så att det visas vid nästa start. */
object CrashLog {
    private var file: java.io.File? = null
    fun install(dir: java.io.File) {
        file = java.io.File(dir, "crash.txt")
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(sw))
                file?.writeText("AIP TV ${BuildConfig.VERSION_NAME} | ${System.getProperty("os.name")} ${System.getProperty("os.version")}\n" + sw.toString().take(6000))
            } catch (_: Throwable) {}
            prev?.uncaughtException(t, e)
        }
    }
    fun read(): String? = try { file?.takeIf { it.exists() }?.readText() } catch (_: Exception) { null }
    fun clear() { try { file?.delete() } catch (_: Exception) {} }
}
