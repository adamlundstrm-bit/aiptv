package se.aiptv.tv.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import se.aiptv.tv.BuildConfig
import se.aiptv.tv.player.PlayRequest
import java.io.File

// ---------------------------------------------------------------------------------------------
// Datorversionen av Services.kt: uppdatering via Windows-installationsfilen (.msi) i stället för APK,
// och inget "Fortsätt titta" på Google TV. update.json har fältet "windows" med länken till .msi-filen.
// ---------------------------------------------------------------------------------------------
class UpdateInfo(val versionCode: Int, val versionName: String, val apk: String, val notes: String)

internal fun pickUpdate(j: org.json.JSONObject, currentCode: Int, skippedCode: Int, manual: Boolean): UpdateInfo? {
    val code = j.optInt("versionCode")
    val url = j.optString("windows")
    if (code <= currentCode || !url.startsWith("http") || (!manual && code == skippedCode)) return null
    return UpdateInfo(code, j.optString("versionName"), url, j.optString("notes"))
}

sealed class UpdState {
    data object Idle : UpdState()
    data class Found(val u: UpdateInfo) : UpdState()
    data class NeedPermission(val u: UpdateInfo) : UpdState()
    data class Downloading(val u: UpdateInfo, val pct: Int) : UpdState()
    data class Installing(val u: UpdateInfo) : UpdState()
    data class Failed(val u: UpdateInfo, val msg: String) : UpdState()
}

object Updater {
    val enabled get() = BuildConfig.UPDATE_URL.isNotBlank()
    var state by androidx.compose.runtime.mutableStateOf<UpdState>(UpdState.Idle)
    private var skippedCode = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: kotlinx.coroutines.Job? = null

    fun start(ctx: Context, u: UpdateInfo) {
        if (job?.isActive == true) return
        job = scope.launch { run(ctx, u) }
    }

    suspend fun check(manual: Boolean = false): UpdateInfo? {
        if (!enabled) return null
        if (state !is UpdState.Idle) return null
        return try {
            val j = Net.obj(BuildConfig.UPDATE_URL + (if ('?' in BuildConfig.UPDATE_URL) "&" else "?") + "t=" + System.currentTimeMillis())
            Store.edit { settings.lastUpdateCheck = System.currentTimeMillis() }
            pickUpdate(j, BuildConfig.VERSION_CODE, skippedCode, manual)?.also { state = UpdState.Found(it) }
        } catch (e: Exception) { Log.e(e); null }
    }

    fun skip() { (state as? UpdState.Failed)?.let { skippedCode = it.u.versionCode }; state = UpdState.Idle }

    fun openPermissionSettings(@Suppress("UNUSED_PARAMETER") ctx: Context) {}

    /** Laddar ned .msi-filen, startar Windows-installationen och stänger appen (installationen startar den igen). */
    private suspend fun run(ctx: Context, u: UpdateInfo) {
        try {
            val f = File(ctx.cacheDir, "updates/AIP-TV-${u.versionName}.msi")
            state = UpdState.Downloading(u, 0)
            withContext(Dispatchers.IO) {
                f.parentFile?.mkdirs()
                Net.client.newCall(okhttp3.Request.Builder().url(u.apk).build()).execute().use { r ->
                    if (!r.isSuccessful) throw java.io.IOException("servern svarade ${r.code}")
                    val body = r.body ?: throw java.io.IOException("tomt svar")
                    val total = body.contentLength(); var done = 0L; var last = -1
                    val tmp = File(f.parentFile, f.name + ".tmp")
                    body.byteStream().use { inp -> tmp.outputStream().use { out ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val n = inp.read(buf); if (n < 0) break
                            out.write(buf, 0, n); done += n
                            if (total > 0) { val p = (done * 100 / total).toInt(); if (p != last) { last = p; withContext(Dispatchers.Main) { state = UpdState.Downloading(u, p) } } }
                        }
                    } }
                    f.delete(); if (!tmp.renameTo(f)) throw java.io.IOException("kunde inte spara filen")
                }
            }
            state = UpdState.Installing(u)
            Store.saveNow()
            // Windows egen förloppsruta (inga frågor), sedan startas appen igen.
            val exe = System.getProperty("jpackage.app-path") ?: ""
            val cmd = "msiexec /i \"${f.absolutePath}\" /passive /norestart" + if (exe.isNotBlank()) " & start \"\" \"$exe\"" else ""
            ProcessBuilder("cmd", "/c", cmd).start()
            kotlinx.coroutines.delay(1500)
            kotlin.system.exitProcess(0)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { Log.e(e); state = UpdState.Failed(u, "Uppdateringen misslyckades: ${e.message}") }
    }
}

/** "Fortsätt titta" på Google TV finns inte på datorn. */
object WatchNext {
    fun update(ctx: Context, r: PlayRequest, t: Double, d: Double) {}
    fun remove(ctx: Context, rkey: String) {}
}

class PhoneForm(val server: String, val user: String, val pass: String, val tmdb: String, val sports: String)

/** På datorn skriver man in kontot direkt med tangentbordet – ingen QR-inloggning. QR-koder ritas ändå (felrapporter). */
object PhoneLogin {
    fun start(scope: CoroutineScope, onSubmit: suspend (PhoneForm) -> String): String? = null
    fun stop() {}
    fun qr(text: String, size: Int = 512): QrImage {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        val px = IntArray(size * size) { i -> if (m.get(i % size, i / size)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        return QrImage(size, px)
    }
}

class QrImage(val size: Int, val argb: IntArray)
