package androidx.compose.ui.platform

import androidx.compose.runtime.staticCompositionLocalOf

/** Appens Context på datorn (sätts i Main.kt). */
val LocalContext = staticCompositionLocalOf<android.content.Context> { error("LocalContext saknas") }
val LocalView = staticCompositionLocalOf<android.view.View> { error("LocalView saknas") }
