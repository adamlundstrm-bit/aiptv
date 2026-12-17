package se.aiptv.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Sant när appen körs på en mobil (pekskärm, liten skärm). TV och surfplatta får den vanliga layouten.
 * Hem och alla sidor visar samma innehåll i samma ordning överallt – bara storlekar och menyns plats skiljer.
 */
val LocalPhone = compositionLocalOf { false }

/** Sant på datorn: man har ett riktigt tangentbord, så formulär visas direkt (ingen QR-inloggning via mobilen). */
val LocalKeyboardFirst = compositionLocalOf { false }

object Ui {
    /** Marginal mot skärmkanten. */
    val edge: Dp @Composable @ReadOnlyComposable get() = if (LocalPhone.current) 16.dp else 48.dp
    /** Avstånd mellan kort i en rad. */
    val gap: Dp @Composable @ReadOnlyComposable get() = if (LocalPhone.current) 10.dp else 18.dp
    /** Luft ovanför sidans innehåll (under menyraden). */
    val top: Dp @Composable @ReadOnlyComposable get() = if (LocalPhone.current) 60.dp else 74.dp
    val phone: Boolean @Composable @ReadOnlyComposable get() = LocalPhone.current
    /** Sant i datorversionen (Windows). */
    val desktop: Boolean @Composable @ReadOnlyComposable get() = LocalKeyboardFirst.current
}
