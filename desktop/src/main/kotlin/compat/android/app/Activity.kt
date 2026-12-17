package android.app

open class Activity(dir: java.io.File) : android.content.Context(dir) {
    var requestedOrientation: Int = -1
    val window = android.view.Window()
}
