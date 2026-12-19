package se.aiptv.tv

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import se.aiptv.tv.ui.LocalPhone
import android.content.res.Configuration
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import se.aiptv.tv.data.Store
import se.aiptv.tv.player.Actions
import se.aiptv.tv.player.Player
import se.aiptv.tv.ui.AipTheme
import se.aiptv.tv.ui.AppRoot
import se.aiptv.tv.ui.AppVisible
import se.aiptv.tv.ui.Nav
import se.aiptv.tv.ui.Route

class MainActivity : ComponentActivity() {
    private var inPip by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Actions.openPlayer = { Nav.push(Route.Player) }
        handleIntent(intent)
        // Mobil = pekskärm utan TV-läge och liten skärm. Då används mobillayouten (meny längst ner, stående läge).
        val phone = !packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) && resources.configuration.smallestScreenWidthDp < 600
        if (phone) enableEdgeToEdge()
        setContent {
            AipTheme { CompositionLocalProvider(LocalPhone provides phone) { AppRoot(inPip = { inPip }, exit = { finish() }) } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    // Länk från Google TV:s "Fortsätt titta": aiptv://play/<nyckel>
    private fun handleIntent(i: Intent?) {
        val d = i?.data ?: return
        if (d.scheme == "aiptv") DeepLink.pending = d.lastPathSegment
    }

    // Hemknappen under uppspelning: fortsätt i bild-i-bild.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Nav.top == Route.Player && Player.req != null && Player.mp.isPlaying) {
            try { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) } catch (_: Exception) {}
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
    }

    override fun onStart() {
        super.onStart()
        AppVisible.visible = true
    }

    // Appen syns inte längre: stoppa uppspelningen. Gäller även bild-i-bild – när man stänger
    // det lilla fönstret (eller släcker skärmen) kommer onStop medan isInPictureInPictureMode
    // fortfarande är sant, och då fortsatte strömmen tidigare att spelas osynligt och tömma batteriet.
    override fun onStop() {
        super.onStop()
        AppVisible.visible = false
        if (Player.req != null) {
            Player.stop()
            if (Nav.top == Route.Player) Nav.pop()
        }
        Store.saveNow()
    }
}

object DeepLink { var pending by mutableStateOf<String?>(null) }
