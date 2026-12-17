package android.util

import org.xmlpull.v1.XmlPullParser

object Xml {
    fun newPullParser(): XmlPullParser = org.kxml2.io.KXmlParser()
}

object Log {
    /** Sätts vid start: loggen sparas också i en fil (log.txt i appens mapp), så att fel går att se i efterhand. */
    var file: java.io.File? = null
    private fun write(level: String, tag: String, msg: String, t: Throwable? = null) {
        val f = file ?: return
        try {
            synchronized(this) {
                if (f.length() > 1_000_000) f.delete()
                f.appendText(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(java.util.Date()) + " $level/$tag: $msg" + (t?.let { " | $it" } ?: "") + "\n")
            }
        } catch (_: Exception) {}
    }
    fun e(tag: String, msg: String, t: Throwable? = null): Int { System.err.println("E/$tag: $msg"); t?.printStackTrace(); write("E", tag, msg, t); return 0 }
    fun i(tag: String, msg: String): Int { println("I/$tag: $msg"); write("I", tag, msg); return 0 }
    fun w(tag: String, msg: String): Int { System.err.println("W/$tag: $msg"); write("W", tag, msg); return 0 }
    fun d(tag: String, msg: String): Int = 0
}

object Base64 {
    const val DEFAULT = 0
    fun decode(s: String, flags: Int): ByteArray = java.util.Base64.getMimeDecoder().decode(s)
}
