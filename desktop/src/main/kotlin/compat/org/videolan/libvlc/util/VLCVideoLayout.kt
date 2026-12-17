package org.videolan.libvlc.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap

/** Videoytan: håller senaste bildrutan från VLC (ritas av AndroidView-ersättningen). */
class VLCVideoLayout(ctx: android.content.Context) : android.view.View(ctx) {
    var frame by mutableStateOf<ImageBitmap?>(null)
}
