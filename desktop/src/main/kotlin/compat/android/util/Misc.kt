package android.util

import org.xmlpull.v1.XmlPullParser

object Xml {
    fun newPullParser(): XmlPullParser = org.kxml2.io.KXmlParser()
}

object Log {
    fun e(tag: String, msg: String, t: Throwable? = null): Int { System.err.println("E/$tag: $msg"); t?.printStackTrace(); return 0 }
    fun i(tag: String, msg: String): Int { println("I/$tag: $msg"); return 0 }
    fun w(tag: String, msg: String): Int { System.err.println("W/$tag: $msg"); return 0 }
    fun d(tag: String, msg: String): Int = 0
}

object Base64 {
    const val DEFAULT = 0
    fun decode(s: String, flags: Int): ByteArray = java.util.Base64.getMimeDecoder().decode(s)
}
