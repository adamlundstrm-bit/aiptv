package android.content.pm

class PackageManager {
    fun canRequestPackageInstalls(): Boolean = true
    fun hasSystemFeature(f: String): Boolean = false
    companion object { const val FEATURE_LEANBACK = "android.software.leanback" }
}

object ActivityInfo {
    const val SCREEN_ORIENTATION_UNSPECIFIED = -1
    const val SCREEN_ORIENTATION_SENSOR_LANDSCAPE = 6
}
