package se.aiptv.tv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first

/**
 * Om appen syns på skärmen just nu. Telefonen: när man trycker hem ligger appen kvar i bakgrunden,
 * och då ska klockor, hämtningar och påminnelser vänta i stället för att väcka telefonen (batteriet).
 * Sätts av MainActivity (onStart/onStop). På datorn är den alltid sann.
 */
object AppVisible {
    var visible by mutableStateOf(true)

    /** Väntar (utan att göra något alls) tills appen syns igen. Returnerar direkt om den redan syns. */
    suspend fun await() { if (!visible) snapshotFlow { visible }.first { it } }
}
