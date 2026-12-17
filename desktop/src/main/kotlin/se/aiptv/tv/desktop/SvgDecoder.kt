package se.aiptv.tv.desktop

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.Dimension
import com.github.weisj.jsvg.parser.LoaderContext
import com.github.weisj.jsvg.parser.SVGLoader
import com.github.weisj.jsvg.view.ViewBox
import java.awt.RenderingHints
import java.awt.image.BufferedImage

/**
 * SVG-bilder (t.ex. lagloggor från sportapi.ai) ritas med JSVG. Skias egen SVG-läsare (coil-svg på datorn)
 * förstår inte färger som sätts med CSS-klasser i <style>, så loggorna blev helt svarta.
 */
class JsvgDecoder(private val source: ImageSource, private val options: Options) : Decoder {
    override suspend fun decode(): DecodeResult? {
        val doc = source.source().inputStream().use { SVGLoader().load(it, null, LoaderContext.createDefault()) } ?: return null
        val s = doc.size()
        val sw = s.width.takeIf { it > 0f } ?: 256f
        val sh = s.height.takeIf { it > 0f } ?: 256f
        // Rita i den storlek bilden visas i (högst 1024 px), med samma proportioner som SVG:n.
        val tw = (options.size.width as? Dimension.Pixels)?.px?.toFloat()
        val th = (options.size.height as? Dimension.Pixels)?.px?.toFloat()
        val scale = when {
            tw != null && th != null -> minOf(tw / sw, th / sh)
            tw != null -> tw / sw
            th != null -> th / sh
            else -> 1f
        }.let { minOf(it, 1024f / maxOf(sw, sh)) }.coerceAtLeast(0.01f)
        val w = (sw * scale).toInt().coerceAtLeast(1)
        val h = (sh * scale).toInt().coerceAtLeast(1)
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            doc.render(null as java.awt.Component?, g, ViewBox(0f, 0f, w.toFloat(), h.toFloat()))
        } finally { g.dispose() }
        return DecodeResult(image = img.toComposeImageBitmap().asSkiaBitmap().asImage(), isSampled = true)
    }

    class Factory : Decoder.Factory {
        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
            val svg = result.mimeType == "image/svg+xml" || result.source.source().peek().let { p ->
                p.request(1024); p.buffer.snapshot(minOf(p.buffer.size, 1024L).toInt()).utf8().contains("<svg")
            }
            return if (svg) JsvgDecoder(result.source, options) else null
        }
    }
}
