package coil

/** Förhandsladdning av bilder (Hem) via Coil 3. */
object Coil {
    fun imageLoader(@Suppress("UNUSED_PARAMETER") ctx: android.content.Context) = Loader
    object Loader {
        fun enqueue(r: coil.request.ImageRequest) {
            val ctx = coil3.PlatformContext.INSTANCE
            coil3.SingletonImageLoader.get(ctx).enqueue(coil3.request.ImageRequest.Builder(ctx).data(r.data).build())
        }
    }
}
