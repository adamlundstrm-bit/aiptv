package coil.request

class ImageRequest private constructor(val data: Any?) {
    class Builder(@Suppress("UNUSED_PARAMETER") ctx: android.content.Context) {
        private var d: Any? = null
        fun data(x: Any?) = apply { d = x }
        fun build() = ImageRequest(d)
    }
}
