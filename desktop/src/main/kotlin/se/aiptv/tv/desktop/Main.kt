package se.aiptv.tv.desktop

import androidx.activity.compose.BackDispatcher
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import se.aiptv.tv.CrashLog
import se.aiptv.tv.data.HomeCache
import se.aiptv.tv.data.Net
import se.aiptv.tv.data.Store
import se.aiptv.tv.player.Actions
import se.aiptv.tv.player.Player
import se.aiptv.tv.ui.AipTheme
import se.aiptv.tv.ui.AppRoot
import se.aiptv.tv.ui.LocalKeyboardFirst
import se.aiptv.tv.ui.Nav
import se.aiptv.tv.ui.Route
import java.io.File

/**
 * AIP TV för Windows. Samma app som på TV:n: styrs med mus och tangentbord
 * (pilar och Enter som fjärrkontrollen, Esc = tillbaka, mellanslag = paus, F11 = helskärm).
 */
fun main() {
    val dir = File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "AIP TV").apply { mkdirs() }
    val ctx = android.app.Activity(dir)
    CrashLog.install(dir)
    android.util.Log.file = File(dir, "log.txt")
    Vlc.setup()
    Images.setup(dir)
    Net.init(ctx)
    Store.init(ctx)
    HomeCache.preload()
    Player.init(ctx)
    Actions.install(ctx)
    Actions.openPlayer = { Nav.push(Route.Player) }

    application {
        val state = rememberWindowState(size = DpSize(1366.dp, 800.dp))
        fun fullscreen(on: Boolean) { state.placement = if (on) WindowPlacement.Fullscreen else WindowPlacement.Floating }
        Window(
            onCloseRequest = { Player.stop(); Store.saveNow(); exitApplication() },
            title = "AIP TV",
            state = state,
            icon = painterResource("icon.png"),
            onPreviewKeyEvent = { ev -> Keys.track(ev); false },
            onKeyEvent = { ev -> handleKey(ev, state.placement == WindowPlacement.Fullscreen, ::fullscreen) },
        ) {
            // Spelaren går i helskärm, och tillbaka till fönster när man lämnar den.
            val inPlayer = Nav.top == Route.Player
            LaunchedEffect(inPlayer) { fullscreen(inPlayer) }
            CompositionLocalProvider(LocalContext provides ctx, LocalView provides android.view.View(ctx), LocalKeyboardFirst provides true) {
                AipTheme { AppRoot(inPip = { false }, exit = {}) }
            }
        }
    }
}

private fun handleKey(ev: KeyEvent, isFull: Boolean, fullscreen: (Boolean) -> Unit): Boolean {
    if (ev.type != KeyEventType.KeyDown) return false
    return when (ev.key) {
        Key.Escape -> if (BackDispatcher.back()) true else if (isFull) { fullscreen(false); true } else false
        Key.F11 -> { fullscreen(!isFull); true }
        else -> false
    }
}

/** Tangenternas kod och hur länge en tangent hållits in (för "håll in OK"). */
object Keys {
    private var last = -1
    private var count = 0
    fun track(ev: KeyEvent) {
        val n = ev.nativeKeyEvent as? java.awt.event.KeyEvent ?: return
        when (n.id) {
            java.awt.event.KeyEvent.KEY_PRESSED -> if (n.keyCode == last) count++ else { last = n.keyCode; count = 0 }
            java.awt.event.KeyEvent.KEY_RELEASED -> { last = -1; count = 0 }
        }
    }
    fun code(native: Any): Int = (native as? java.awt.event.KeyEvent)?.keyCode ?: 0
    fun repeat(native: Any): Int = if (code(native) == last) count else 0
}
