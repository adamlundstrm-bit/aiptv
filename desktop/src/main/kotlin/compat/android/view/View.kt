package android.view

open class View(val context: android.content.Context)
class Window

/**
 * Fjärrkontrollens knappar motsvaras av tangentbordets (värdena är Java/AWT:s tangentkoder):
 * pilar, Enter = OK, mellanslag = paus, Page Up/Down = byt kanal, siffror = kanalnummer, C = undertexter.
 */
object KeyEvent {
    const val KEYCODE_DPAD_UP = 38
    const val KEYCODE_DPAD_DOWN = 40
    const val KEYCODE_DPAD_LEFT = 37
    const val KEYCODE_DPAD_RIGHT = 39
    const val KEYCODE_DPAD_CENTER = 10
    const val KEYCODE_ENTER = 10
    const val KEYCODE_MEDIA_PLAY_PAUSE = 32
    const val KEYCODE_MEDIA_PLAY = -1001
    const val KEYCODE_MEDIA_PAUSE = -1002
    const val KEYCODE_MEDIA_FAST_FORWARD = -1003
    const val KEYCODE_MEDIA_REWIND = -1004
    const val KEYCODE_MEDIA_STOP = -1005
    const val KEYCODE_LAST_CHANNEL = 8   // Backsteg = förra kanalen
    const val KEYCODE_CHANNEL_UP = 33
    const val KEYCODE_CHANNEL_DOWN = 34
    const val KEYCODE_CAPTIONS = 67
    const val KEYCODE_BACK = 27
    const val KEYCODE_0 = 48
    const val KEYCODE_1 = 49
    const val KEYCODE_2 = 50
    const val KEYCODE_3 = 51
    const val KEYCODE_4 = 52
    const val KEYCODE_5 = 53
    const val KEYCODE_6 = 54
    const val KEYCODE_7 = 55
    const val KEYCODE_8 = 56
    const val KEYCODE_9 = 57
}
