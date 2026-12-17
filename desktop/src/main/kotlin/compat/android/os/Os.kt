package android.os

object Build {
    object VERSION { val SDK_INT = 35; val RELEASE: String = System.getProperty("os.name") ?: "" }
    val MODEL: String = System.getProperty("os.arch") ?: ""
}

class Looper private constructor() { companion object { fun getMainLooper() = Looper() } }

/** Kör på gränssnittets tråd (som Androids huvudtråd). */
class Handler(@Suppress("UNUSED_PARAMETER") l: Looper) {
    fun post(r: Runnable): Boolean { javax.swing.SwingUtilities.invokeLater(r); return true }
    fun post(r: () -> Unit): Boolean { javax.swing.SwingUtilities.invokeLater(r); return true }
}
