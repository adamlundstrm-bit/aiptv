package se.aiptv.tv.desktop

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.svg.SvgDecoder
import okio.Path.Companion.toOkioPath
import java.io.File

/** VLC som följer med installationen (mappen vlc bredvid appen). Finns den inte används en installerad VLC. */
object Vlc {
    fun setup() {
        val res = System.getProperty("compose.application.resources.dir")?.let { File(it, "vlc") }
        if (res != null && File(res, "libvlc.dll").exists()) {
            com.sun.jna.NativeLibrary.addSearchPath("libvlc", res.absolutePath)
            com.sun.jna.NativeLibrary.addSearchPath("libvlccore", res.absolutePath)
            System.setProperty("jna.library.path", res.absolutePath)
            // libvlccore först, så att libvlc.dll hittar den i samma mapp. Insticksmodulerna hittar VLC själv i vlc/plugins.
            runCatching { com.sun.jna.NativeLibrary.getInstance("libvlccore") }
        } else uk.co.caprica.vlcj.factory.discovery.NativeDiscovery().discover()
    }
}

/** Bilder: samma inställningar som på TV:n (SVG-loggor, sportnyckeln till sportapi.ai, stor cache på disk). */
object Images {
    fun setup(dir: File) {
        SingletonImageLoader.setSafe { ctx: PlatformContext ->
            ImageLoader.Builder(ctx)
                .components {
                    add(OkHttpNetworkFetcherFactory(callFactory = {
                        se.aiptv.tv.data.Net.client.newBuilder().addInterceptor { chain ->
                            val r = chain.request()
                            val key = se.aiptv.tv.data.Store.settings.sports
                            chain.proceed(if (r.url.host.endsWith("sportapi.ai") && key.isNotBlank()) r.newBuilder().header("X-Api-Key", key).build() else r)
                        }.build()
                    }))
                    add(JsvgDecoder.Factory())
                    add(SvgDecoder.Factory())
                }
                .diskCache { DiskCache.Builder().directory(File(dir, "images").toOkioPath()).maxSizeBytes(600L * 1024 * 1024).build() }
                .memoryCache { MemoryCache.Builder().maxSizePercent(ctx, 0.25).build() }
                .build()
        }
    }
}
