package android.net

/** Webbadress (det som appen använder av Androids Uri). */
class Uri private constructor(private val s: String) {
    private val u: java.net.URI? = try { java.net.URI(s) } catch (_: Exception) { null }
    val scheme: String? get() = u?.scheme
    val host: String? get() = u?.host
    val port: Int get() = u?.port ?: -1
    val lastPathSegment: String? get() = u?.path?.trimEnd('/')?.substringAfterLast('/')?.ifEmpty { null }
    fun getQueryParameter(name: String): String? = u?.rawQuery?.split('&')?.firstOrNull { it.substringBefore('=') == name }
        ?.substringAfter('=', "")?.let { java.net.URLDecoder.decode(it, "UTF-8") }
    override fun toString() = s
    companion object { fun parse(s: String) = Uri(s) }
}
