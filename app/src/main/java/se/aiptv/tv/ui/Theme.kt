package se.aiptv.tv.ui

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object C {
    val Bg = Color(0xFF07080B)
    val Panel = Color(0xFF141922)
    val Panel2 = Color(0xFF1B212C)
    val Line = Color(0x1FFFFFFF)
    val Text = Color(0xFFF5F5F7)
    val Muted = Color(0xA6F5F5F7)
    val Faint = Color(0x73F5F5F7)
    val Accent = Color(0xFFF5A524)
    val AccentText = Color(0xFF1A1200)
    val Live = Color(0xFFE5303B)
    val Imdb = Color(0xFFFFD54A)
    val Ok = Color(0xFF7EE2A8)
    val Bad = Color(0xFFFFB4A8)
    val Glass = Color(0x1FFFFFFF)
}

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

@Composable
fun AipTheme(content: @Composable () -> Unit) {
    val fam = interFamily(LocalContext.current)
    val base = TextStyle(fontFamily = fam, color = C.Text)
    val typo = Typography(
        displayLarge = base.copy(fontSize = 64.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.5).sp),
        headlineLarge = base.copy(fontSize = 34.sp, fontWeight = FontWeight.Bold),
        headlineMedium = base.copy(fontSize = 26.sp, fontWeight = FontWeight.Bold),
        titleLarge = base.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = base.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = base.copy(fontSize = 16.sp, lineHeight = 23.sp),
        bodyMedium = base.copy(fontSize = 14.sp, lineHeight = 20.sp),
        labelLarge = base.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
        labelMedium = base.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
        labelSmall = base.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
    )
    MaterialTheme(
        colorScheme = darkColorScheme(background = C.Bg, surface = C.Panel, primary = C.Accent, onPrimary = C.AccentText, onBackground = C.Text, onSurface = C.Text),
        typography = typo,
        content = content,
    )
}
