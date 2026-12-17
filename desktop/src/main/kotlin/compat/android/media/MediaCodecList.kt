package android.media

/** På datorn avkodar VLC själv – inga separata avkodare att fråga. */
class MediaCodecList(@Suppress("UNUSED_PARAMETER") kind: Int) {
    val codecInfos: Array<MediaCodecInfo> = emptyArray()
    companion object { const val REGULAR_CODECS = 0 }
}
class MediaCodecInfo {
    val isEncoder = false
    val supportedTypes: Array<String> = emptyArray()
    fun getCapabilitiesForType(t: String): Caps = Caps()
    class Caps { val videoCapabilities: Video? = null }
    class Video { fun isSizeSupported(w: Int, h: Int) = true }
}
