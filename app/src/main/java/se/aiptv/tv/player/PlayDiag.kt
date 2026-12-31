package se.aiptv.tv.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import se.aiptv.tv.data.Net
import se.aiptv.tv.data.Store
import se.aiptv.tv.data.USER_AGENT
import se.aiptv.tv.data.Xtream
import java.util.concurrent.TimeUnit

/**
 * Felsökning när inget går att spela: frågar servern direkt och beskriver vad som händer
 * (HTTP-kod, vilka värdar strömmen skickas vidare till, nätfel, kontots status).
 * Visar aldrig användarnamn, lösenord eller sökväg – bara värdnamn.
 */
object PlayDiag {
    private val client by lazy {
        Net.client.newBuilder().followRedirects(false).followSslRedirects(false)
            .connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
    }

    /** En enda begäran: serverns HTTP-kod för adressen (följer omdirigeringar), -1 vid nätfel. */
    suspend fun status(url: String): Int = withContext(Dispatchers.IO) {
        try {
            Net.client.newBuilder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
                .newCall(Request.Builder().url(url).header("Range", "bytes=0-0").header("User-Agent", USER_AGENT).build()).execute().use { it.code }
        } catch (_: Exception) { -1 }
    }

    suspend fun describe(streamUrl: String): String = withContext(Dispatchers.IO) {
        val parts = ArrayList<String>()
        parts += "Ström: " + probe(streamUrl)
        parts += "Konto: " + account()
        parts += "Identitet ${Store.settings.uaIdx.mod(se.aiptv.tv.data.USER_AGENTS.size) + 1}/${se.aiptv.tv.data.USER_AGENTS.size}"
        parts.joinToString(" · ")
    }

    private fun probe(start: String): String {
        val hops = ArrayList<String>()
        var url = start
        return try {
            repeat(5) {
                val req = Request.Builder().url(url).header("Range", "bytes=0-1023").header("User-Agent", USER_AGENT).build()
                client.newCall(req).execute().use { r ->
                    val host = r.request.url.let { u -> u.host + (if (u.port != 80 && u.port != 443) ":${u.port}" else "") }
                    hops += "$host ${r.code}"
                    val loc = r.header("Location")
                    if (r.code in 300..399 && loc != null) { url = r.request.url.resolve(loc)?.toString() ?: return hops.joinToString(" → ") + " (ogiltig omdirigering)" }
                    else {
                        val type = r.header("Content-Type")?.substringBefore(';')
                        val head = try { r.body?.byteStream()?.let { inp -> val b = ByteArray(64); var n = 0; while (n < 64) { val k = inp.read(b, n, 64 - n); if (k < 0) break; n += k }; b.copyOf(n) } } catch (_: Exception) { null }
                        val hint = when {
                            r.code in 200..299 && (head == null || head.isEmpty()) -> "tomt svar"
                            r.code in 200..299 && type?.startsWith("text") == true -> "text i stället för video: " + String(head!!).take(40).replace(Regex("\\s+"), " ")
                            r.code in 200..299 -> "ok ($type)"
                            else -> null
                        }
                        return hops.joinToString(" → ") + (hint?.let { " ($it)" } ?: "")
                    }
                }
            }
            hops.joinToString(" → ") + " (för många omdirigeringar)"
        } catch (e: Exception) {
            (if (hops.isEmpty()) "" else hops.joinToString(" → ") + " → ") + (e.javaClass.simpleName + (e.message?.let { ": " + scrub(it) } ?: ""))
        }
    }

    private suspend fun account(): String {
        val a = Store.account ?: return "inget konto"
        return try {
            val j = Net.obj(Xtream.api(a))
            val u = j.optJSONObject("user_info") ?: return "servern svarade inte som Xtream"
            val formats = u.optJSONArray("allowed_output_formats")?.let { f -> (0 until f.length()).joinToString(",") { f.optString(it) } }
            "auth ${u.optString("auth")}, ${u.optString("status")}, anslutningar ${u.optString("active_cons")}/${u.optString("max_connections")}" +
                (formats?.let { ", format $it" } ?: "")
        } catch (e: Exception) { e.javaClass.simpleName + (e.message?.let { ": " + scrub(it) } ?: "") }
    }

    /** Ta bort allt som kan vara inloggningsuppgifter ur ett felmeddelande. */
    private fun scrub(s: String): String {
        val a = Store.account ?: return s.take(120)
        var t = s
        listOf(a.user, a.pass).filter { it.length >= 2 }.flatMap { listOf(it, java.net.URLEncoder.encode(it, "UTF-8")) }.forEach { t = t.replace(it, "…") }
        return t.replace(Regex("https?://\\S+"), "<adress>").take(120)
    }
}

/** Koder där servern uttryckligen nekar oss – fler försök gör bara saken värre. */
internal fun isRefusal(code: Int) = code == 401 || code == 403 || code == 407 || code == 429 || code == 451 || code == 456 || code == 458 || code == 509
