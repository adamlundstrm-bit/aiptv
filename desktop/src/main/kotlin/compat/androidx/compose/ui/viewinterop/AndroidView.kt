package androidx.compose.ui.viewinterop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import org.videolan.libvlc.util.VLCVideoLayout

/** På datorn används AndroidView bara för videon: VLC ritar bildrutorna och de visas här. */
@Composable
fun <T : android.view.View> AndroidView(factory: (android.content.Context) -> T, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val v = remember { factory(ctx) }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (v is VLCVideoLayout) v.frame?.let { Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.matchParentSize()) }
    }
}
