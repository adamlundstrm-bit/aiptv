package se.aiptv.tv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import se.aiptv.tv.data.Channel
import se.aiptv.tv.data.Series
import se.aiptv.tv.data.Vod

enum class Tab(val title: String) { Home("Hem"), Live("Live-TV"), Movies("Filmer"), Series("Serier"), Sport("Sport"), Darts("Dart"), Search("Sök"), Settings("Inställningar") }

sealed interface Route {
    data class MovieDetail(val vod: Vod) : Route
    data class SeriesDetail(val series: Series) : Route
    data object Player : Route
    data object Login : Route
    data object Who : Route
    data class Sources(val channel: Channel) : Route
    data object AddFollow : Route
}

/** Enkel navigering: en flik + en stapel av sidor ovanpå. Bakåt-knappen poppar stapeln. */
object Nav {
    var tab by mutableStateOf(Tab.Home)
    val stack = mutableStateListOf<Route>()
    val top: Route? get() = stack.lastOrNull()

    fun push(r: Route) {
        if (r == Route.Player && top == Route.Player) return
        stack.add(r)
    }

    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.size - 1) }

    fun popTo(r: Route) { while (stack.isNotEmpty() && top != r) pop() }

    /** true om något gick att backa. */
    fun back(): Boolean {
        if (stack.isNotEmpty()) { pop(); return true }
        if (tab != Tab.Home) { tab = Tab.Home; return true }
        return false
    }
}
