package se.aiptv.tv

import android.app.Application
import se.aiptv.tv.data.Net
import se.aiptv.tv.data.Store
import se.aiptv.tv.player.Actions
import se.aiptv.tv.player.Player

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Net.init(this)
        Store.init(this)
        Player.init(this)
        Actions.install(this)
    }
}
