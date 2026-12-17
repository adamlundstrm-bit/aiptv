package androidx.activity.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/** Tillbaka på datorn: Esc eller musens bakåtknapp. Den senast tillagda aktiva hanteraren får trycket. */
object BackDispatcher {
    internal val handlers = mutableListOf<Pair<() -> Boolean, () -> Unit>>()
    fun back(): Boolean {
        val h = handlers.lastOrNull { it.first() } ?: return false
        h.second(); return true
    }
}

@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val cur by rememberUpdatedState(onBack)
    val en by rememberUpdatedState(enabled)
    DisposableEffect(Unit) {
        val entry: Pair<() -> Boolean, () -> Unit> = ({ en } to { cur() })
        BackDispatcher.handlers.add(entry)
        onDispose { BackDispatcher.handlers.remove(entry) }
    }
}
