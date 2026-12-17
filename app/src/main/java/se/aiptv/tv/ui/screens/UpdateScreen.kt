package se.aiptv.tv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import se.aiptv.tv.BuildConfig
import se.aiptv.tv.data.UpdState
import se.aiptv.tv.data.Updater
import se.aiptv.tv.ui.C
import se.aiptv.tv.ui.components.PillButton

/** Helskärm "Uppdatering körs". Går inte att backa ur – appen uppdaterar sig och startar om. */
@Composable
fun UpdateScreen() {
    val ctx = LocalContext.current
    val st = Updater.state
    BackHandler(enabled = true) { }

    // Sätt igång direkt när en ny version hittats.
    LaunchedEffect(st) {
        when (st) {
            is UpdState.Found -> Updater.start(ctx, st.u)
            is UpdState.NeedPermission -> {
                // Vänta tills tillståndet är givet, kör sedan vidare automatiskt.
                while (!ctx.packageManager.canRequestPackageInstalls()) delay(1000)
                Updater.start(ctx, st.u)
            }
            is UpdState.Installing -> {
                // Om systemet frågar och man backar ur rutan: erbjud att försöka igen efter en stund.
                delay(90_000)
                if (Updater.state === st) Updater.state = UpdState.Failed(st.u, "Installationen startade inte. Tryck Försök igen.")
            }
            else -> {}
        }
    }

    val pulse by rememberInfiniteTransition(label = "p").animateFloat(0.45f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
    val fr = remember { FocusRequester() }
    LaunchedEffect(st is UpdState.Failed || st is UpdState.NeedPermission) { delay(150); try { fr.requestFocus() } catch (_: Exception) {} }

    val u = when (st) {
        is UpdState.Found -> st.u; is UpdState.NeedPermission -> st.u; is UpdState.Downloading -> st.u
        is UpdState.Installing -> st.u; is UpdState.Failed -> st.u; else -> null
    }

    Box(Modifier.fillMaxSize().background(C.Bg), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(84.dp).clip(RoundedCornerShape(20.dp)).background(C.Accent).alpha(if (st is UpdState.Failed) 1f else pulse), contentAlignment = Alignment.Center) {
                Text("AIP", color = C.AccentText, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp)
            }
            Text(if (st is UpdState.Failed) "Uppdateringen stannade" else "Uppdatering körs", fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text(
                when (st) {
                    is UpdState.NeedPermission -> "Ett engångssteg: tillåt AIP TV att installera uppdateringar. Slå på reglaget för AIP TV och tryck Bakåt – sedan fortsätter uppdateringen av sig själv."
                    is UpdState.Downloading -> "Hämtar version ${st.u.versionName}…"
                    is UpdState.Installing -> "Installerar. Visas en fråga från TV:n, välj Uppdatera. Appen startar om när den är klar."
                    is UpdState.Failed -> st.msg
                    else -> "Förbereder version ${u?.versionName ?: ""}…"
                },
                color = C.Muted, textAlign = TextAlign.Center, fontSize = 16.sp,
            )
            if (st is UpdState.Downloading || st is UpdState.Installing || st is UpdState.Found) {
                val p = if (st is UpdState.Downloading) st.pct / 100f else 1f
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(C.Glass)) {
                    Box(Modifier.fillMaxWidth(p.coerceIn(0.02f, 1f)).fillMaxHeight().background(C.Accent).alpha(if (st is UpdState.Installing) pulse else 1f))
                }
                if (st is UpdState.Downloading) Text("${st.pct} %", color = C.Faint, fontSize = 13.sp)
            }
            if (st is UpdState.NeedPermission) PillButton("Öppna inställningen", { Updater.openPermissionSettings(ctx) }, primary = true, focusRequester = fr)
            if (st is UpdState.Failed) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Försök igen", { Updater.state = UpdState.Found(st.u) }, primary = true, focusRequester = fr)
                PillButton("Hoppa över just nu", { Updater.skip() })
            }
            if (!u?.notes.isNullOrBlank()) Text("Nytt: ${u!!.notes}", color = C.Faint, fontSize = 13.sp, textAlign = TextAlign.Center)
            Text("Version ${BuildConfig.VERSION_NAME} → ${u?.versionName ?: ""}", color = C.Faint, fontSize = 12.sp)
        }
    }
}

/** Visas efter en krasch: felet som text och som QR-kod att skanna med mobilen. */
@Composable
fun CrashScreen(text: String, onContinue: () -> Unit) {
    val qr = remember(text) {
        try { se.aiptv.tv.data.PhoneLogin.qr(text.take(1400), 600).asImageBitmap() } catch (_: Throwable) { null }
    }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); try { fr.requestFocus() } catch (_: Exception) {} }
    Box(Modifier.fillMaxSize().background(C.Bg).padding(40.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("AIP TV kraschade förra gången", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("Skanna QR-koden med mobilens kamera, kopiera texten och skicka den till Claude – då går felet att rätta.", color = C.Muted, fontSize = 15.sp)
                PillButton("Fortsätt till appen", onContinue, primary = true, focusRequester = fr)
                Text(text.take(1800), color = C.Faint, fontSize = 10.sp, fontFamily = FontFamily.Monospace, lineHeight = 12.sp)
            }
            if (qr != null) Box(Modifier.size(320.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(10.dp)) {
                Image(qr, "Felrapport som QR-kod", Modifier.fillMaxSize())
            }
        }
    }
}
