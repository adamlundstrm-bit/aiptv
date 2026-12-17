package android.content

import java.io.File

/** Appens mapp på datorn (%APPDATA%\AIP TV på Windows). */
open class Context(val filesDir: File) {
    val cacheDir: File get() = File(filesDir, "cache").apply { mkdirs() }
    open val applicationContext: Context get() = this
    val packageManager = android.content.pm.PackageManager()
    fun startActivity(i: Intent) {
        val u = i.data?.toString() ?: return
        try { java.awt.Desktop.getDesktop().browse(java.net.URI(u)) } catch (e: Exception) { throw RuntimeException(e) }
    }
}

class Intent(val action: String, val data: android.net.Uri?) {
    fun addFlags(f: Int): Intent = this
    companion object {
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val FLAG_ACTIVITY_NEW_TASK = 0x10000000
    }
}
