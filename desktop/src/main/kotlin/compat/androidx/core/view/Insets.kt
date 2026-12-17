package androidx.core.view

/** Statusrad och navigeringsfält finns inte på datorn – anropen gör ingenting. */
object WindowCompat {
    fun getInsetsController(w: android.view.Window, v: android.view.View) = WindowInsetsControllerCompat()
}
class WindowInsetsControllerCompat {
    var systemBarsBehavior: Int = 0
    fun hide(t: Int) {}
    fun show(t: Int) {}
    companion object { const val BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE = 2 }
}
object WindowInsetsCompat { object Type { fun systemBars() = 7 } }
