package se.aiptv.tv.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

/** Typsnittet för TV och mobil (datorversionen har en egen variant av den här filen). */
@Composable
fun platformFontFamily(): FontFamily = interFamily(LocalContext.current)

private var cachedFamily: FontFamily? = null

/** Inter om typsnittet har hämtats (Hämta typsnitt.bat), annars TV:ns standardtypsnitt. */
fun interFamily(ctx: Context): FontFamily {
    cachedFamily?.let { return it }
    val files = try { ctx.assets.list("fonts")?.toSet() ?: emptySet() } catch (e: Exception) { emptySet() }
    val weights = listOf(
        "Inter-Regular.ttf" to FontWeight.Normal,
        "Inter-Medium.ttf" to FontWeight.Medium,
        "Inter-SemiBold.ttf" to FontWeight.SemiBold,
        "Inter-Bold.ttf" to FontWeight.Bold,
        "Inter-ExtraBold.ttf" to FontWeight.ExtraBold,
    ).filter { it.first in files }
    val fam = if (weights.isEmpty()) FontFamily.Default
    else FontFamily(weights.map { (f, w) -> Font("fonts/$f", ctx.assets, w) })
    cachedFamily = fam
    return fam
}

