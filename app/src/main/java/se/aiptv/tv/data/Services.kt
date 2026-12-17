package se.aiptv.tv.data

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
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
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

// ---------------------------------------------------------------------------------------------
// Automatiska, tvingade uppdateringar.
// GitHub bygger appen vid varje ändring och lägger update.json + aiptv.apk som senaste release.
// Appen kollar vid start och var tredje timme. Finns en nyare version visas "Uppdatering körs",
// APK:n laddas ner och installeras via Androids PackageInstaller (utan klick när systemet tillåter det).
// update.json: {"versionCode": 105, "versionName": "1.0.5", "apk": "https://…/aiptv.apk", "notes": "Nyheter…"}
// ---------------------------------------------------------------------------------------------
class UpdateInfo(val versionCode: Int, val versionName: String, val apk: String, val notes: String)

/** Avgör om update.json beskriver en nyare version som ska installeras (null = ingen uppdatering). */
internal fun pickUpdate(j: org.json.JSONObject, currentCode: Int, skippedCode: Int, manual: Boolean): UpdateInfo? {
    val code = j.optInt("versionCode")
    val apk = j.optString("apk")
    if (code <= currentCode || !apk.startsWith("http") || (!manual && code == skippedCode)) return null
    return UpdateInfo(code, j.optString("versionName"), apk, j.optString("notes"))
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
    // Egen scope: nedladdningen får inte avbrytas när skärmen ritas om.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: kotlinx.coroutines.Job? = null

    fun start(ctx: Context, u: UpdateInfo) {
        if (job?.isActive == true) return
        val app = ctx.applicationContext
        job = scope.launch { run(app, u) }
    }

    /** Kollar om det finns en nyare version. Sätter [state] till Found om den finns. */
    suspend fun check(manual: Boolean = false): UpdateInfo? {
        if (!enabled) return null
        if (state !is UpdState.Idle) return null
        return try {
            val j = Net.obj(BuildConfig.UPDATE_URL + (if ('?' in BuildConfig.UPDATE_URL) "&" else "?") + "t=" + System.currentTimeMillis())
            Store.edit { settings.lastUpdateCheck = System.currentTimeMillis() }
            pickUpdate(j, BuildConfig.VERSION_CODE, skippedCode, manual)?.also { state = UpdState.Found(it) }
        } catch (e: Exception) { Log.e(e); null }
    }

    /** Hoppa över (bara möjligt efter ett fel, så att appen aldrig låses om GitHub inte svarar). */
    fun skip() { (state as? UpdState.Failed)?.let { skippedCode = it.u.versionCode }; state = UpdState.Idle }

    private suspend fun run(ctx: Context, u: UpdateInfo) {
        if (!ctx.packageManager.canRequestPackageInstalls()) { state = UpdState.NeedPermission(u); return }
        try {
            val f = File(ctx.cacheDir, "updates/aiptv.apk")
            state = UpdState.Downloading(u, 0)
            download(u.apk, f) { pct -> state = UpdState.Downloading(u, pct) }
            state = UpdState.Installing(u)
            withContext(Dispatchers.IO) { installSession(ctx, f) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { Log.e(e); state = UpdState.Failed(u, "Nedladdningen misslyckades: ${e.message}") }
    }

    fun openPermissionSettings(ctx: Context) {
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private suspend fun download(url: String, target: File, progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        target.parentFile?.mkdirs()
        Net.client.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("servern svarade ${r.code}")
            val body = r.body ?: throw java.io.IOException("tomt svar")
            val total = body.contentLength()
            val tmp = File(target.parentFile, "aiptv.apk.tmp")
            var done = 0L; var lastPct = -1
            body.byteStream().use { inp -> tmp.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = inp.read(buf); if (n < 0) break
                    out.write(buf, 0, n); done += n
                    if (total > 0) { val p = (done * 100 / total).toInt(); if (p != lastPct) { lastPct = p; withContext(Dispatchers.Main) { progress(p) } } }
                }
            } }
            if (total > 0 && done != total) throw java.io.IOException("filen blev inte komplett")
            target.delete(); if (!tmp.renameTo(target)) throw java.io.IOException("kunde inte spara filen")
        }
    }

    private fun installSession(ctx: Context, f: File) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(ctx.packageName)
        params.setSize(f.length())
        if (android.os.Build.VERSION.SDK_INT >= 31)
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("aiptv.apk", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out, 1 shl 16) }; s.fsync(out) }
            val flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                (if (android.os.Build.VERSION.SDK_INT >= 31) android.app.PendingIntent.FLAG_MUTABLE else 0)
            val pend = android.app.PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallReceiver::class.java), flags)
            s.commit(pend.intentSender)
        }
    }

    /** Anropas av [InstallReceiver]. */
    fun onInstallResult(ctx: Context, intent: Intent) {
        val cur = (state as? UpdState.Installing)?.u ?: (state as? UpdState.Found)?.u
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm: Intent? = if (android.os.Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                                       else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { ctx.startActivity(it) }
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            PackageInstaller.STATUS_FAILURE_ABORTED -> cur?.let { state = UpdState.Failed(it, "Installationen avbröts. Tryck Försök igen och välj Installera/Uppdatera.") }
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> cur?.let {
                state = UpdState.Failed(it, "Den här installationen kan inte uppdateras automatiskt (den är signerad med en annan nyckel). Avinstallera AIP TV och installera den en gång från GitHub-länken, sedan sköter sig uppdateringarna själva.")
            }
            else -> cur?.let { state = UpdState.Failed(it, "Installationen misslyckades: " + (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "okänt fel")) }
        }
    }
}

class InstallReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) = Updater.onInstallResult(ctx, intent)
}

/** Startar appen igen direkt efter en uppdatering (om systemet tillåter det). */
class UpdatedReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        try { ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { ctx.startActivity(it) } } catch (_: Exception) {}
    }
}

// ---------------------------------------------------------------------------------------------
// Google TV: "Fortsätt titta" på TV:ns startsida.
// ---------------------------------------------------------------------------------------------
object WatchNext {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var last = 0L

    fun update(ctx: Context, r: PlayRequest, t: Double, d: Double) {
        if (r.rkey.isEmpty() || System.currentTimeMillis() - last < 30_000) return
        last = System.currentTimeMillis()
        scope.launch {
            try {
                if (t / d > 0.94) { remove(ctx, r.rkey); return@launch }
                val b = WatchNextProgram.Builder()
                    .setType(if (r.kind == "movie") TvContractCompat.WatchNextPrograms.TYPE_MOVIE else TvContractCompat.WatchNextPrograms.TYPE_TV_EPISODE)
                    .setWatchNextType(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                    .setLastEngagementTimeUtcMillis(System.currentTimeMillis())
                    .setTitle(r.title)
                    .setDescription(r.sub)
                    .setLastPlaybackPositionMillis((t * 1000).toInt())
                    .setDurationMillis((d * 1000).toInt())
                    .setIntentUri(Uri.parse("aiptv://play/" + r.rkey))
                    .setInternalProviderId(r.rkey)
                if (!r.image.isNullOrBlank()) b.setPosterArtUri(Uri.parse(r.image))
                val values = b.build().toContentValues()
                val existing = Store.state.watchNextIds[r.rkey]
                if (existing != null) {
                    val n = ctx.contentResolver.update(TvContractCompat.buildWatchNextProgramUri(existing), values, null, null)
                    if (n > 0) return@launch
                }
                val uri = ctx.contentResolver.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, values)
                if (uri != null) Store.edit { watchNextIds[r.rkey] = ContentUris.parseId(uri) }
            } catch (e: Exception) { Log.e(e) }
        }
    }

    fun remove(ctx: Context, rkey: String) {
        val id = Store.state.watchNextIds[rkey] ?: return
        scope.launch {
            try { ctx.contentResolver.delete(TvContractCompat.buildWatchNextProgramUri(id), null, null) } catch (e: Exception) { Log.e(e) }
            Store.edit { watchNextIds.remove(rkey) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Logga in med mobilen: en liten webbserver på TV:n som mobilen når via QR-koden.
// ---------------------------------------------------------------------------------------------
class PhoneForm(val server: String, val user: String, val pass: String, val tmdb: String, val sports: String)

object PhoneLogin {
    private var server: ServerSocket? = null
    private var token = ""
    var url = ""; private set

    /** TV:ns adress i hemnätet – wifi eller nätverkskabel först, inte interna/virtuella gränssnitt. */
    fun localIp(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .sortedBy { n -> when { n.name.startsWith("wlan") -> 0; n.name.startsWith("eth") -> 1; else -> 2 } }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }?.hostAddress
    } catch (e: Exception) { null }

    /** Startar servern; [onSubmit] körs när mobilen skickar formuläret och ska returnera ett svar att visa i mobilen. */
    fun start(scope: CoroutineScope, onSubmit: suspend (PhoneForm) -> String): String? {
        stop()
        val ip = localIp() ?: return null
        token = (1000..9999).random().toString()
        val ss = try { ServerSocket(8765) } catch (e: Exception) { try { ServerSocket(0) } catch (e2: Exception) { return null } }
        server = ss
        url = "http://$ip:${ss.localPort}/?t=$token"
        scope.launch(Dispatchers.IO) {
            while (!ss.isClosed) {
                val sock = try { ss.accept() } catch (e: Exception) { break }
                launch { handle(sock, onSubmit) }
            }
        }
        return url
    }

    fun stop() { try { server?.close() } catch (_: Exception) {}; server = null }

    private suspend fun handle(sock: Socket, onSubmit: suspend (PhoneForm) -> String) {
        sock.use { s ->
            s.soTimeout = 15000
            val inp = s.getInputStream().buffered()
            val head = StringBuilder()
            while (true) {
                val c = inp.read(); if (c < 0) break
                head.append(c.toChar())
                if (head.endsWith("\r\n\r\n") || head.length > 16000) break
            }
            val lines = head.toString().split("\r\n")
            val first = lines.firstOrNull()?.split(" ") ?: return
            val method = first.getOrNull(0) ?: ""; val path = first.getOrNull(1) ?: "/"
            val len = lines.firstOrNull { it.startsWith("Content-Length:", true) }?.substringAfter(":")?.trim()?.toIntOrNull() ?: 0
            val body = if (len in 1..20000) ByteArray(len).also { b -> var r = 0; while (r < len) { val n = inp.read(b, r, len - r); if (n < 0) break; r += n } }.toString(Charsets.UTF_8) else ""
            val q = parse(path.substringAfter('?', "")) + parse(body)
            val html = if (q["t"] != token) page("<p>Länken har gått ut. Skanna QR-koden på TV:n igen.</p>")
            else if (method == "POST") {
                val msg = withContext(Dispatchers.Main) {
                    onSubmit(PhoneForm(q["server"].orEmpty().trim(), q["user"].orEmpty().trim(), q["pass"].orEmpty(), q["tmdb"].orEmpty().trim(), q["sports"].orEmpty().trim()))
                }
                page("<p>${esc(msg)}</p><p>Du kan stänga sidan.</p>")
            } else form()
            val bytes = html.toByteArray(Charsets.UTF_8)
            val out = s.getOutputStream()
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray())
            out.write(bytes); out.flush()
        }
    }

    private fun parse(s: String): Map<String, String> = s.split('&').filter { '=' in it }.associate {
        URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun form(): String {
        val a = Store.account; val st = Store.settings
        fun f(label: String, name: String, value: String, type: String = "text", hint: String = "") =
            "<label>$label<input name='$name' type='$type' value='${esc(value)}' placeholder='${esc(hint)}' autocomplete='off' autocapitalize='off'></label>"
        return page("""
            <form method="post" action="/?t=$token">
            <h2>Ditt IPTV-konto</h2>
            ${f("Server-adress", "server", a?.server ?: "", hint = "http://exempel.com:8080")}
            ${f("Användarnamn", "user", a?.user ?: "")}
            ${f("Lösenord", "pass", "", "password", if (a != null) "(oförändrat om tomt)" else "")}
            <h2>Valfria nycklar</h2>
            ${f("TMDB-nyckel (affischer och skådespelare)", "tmdb", st.tmdbKey)}
            ${f("Sport-nyckel (sportapi.ai)", "sports", st.sportsKey)}
            <button type="submit">Skicka till TV:n</button>
            </form>""")
    }

    private fun page(inner: String) = """<!doctype html><html lang="sv"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>AIP TV</title><style>body{font-family:system-ui,sans-serif;background:#0d1015;color:#f5f5f7;margin:0;padding:22px}
        h1{font-size:22px}h2{font-size:16px;margin:22px 0 8px;color:#f5a524}label{display:block;font-size:13px;color:#aab;margin:10px 0}
        input{display:block;width:100%;box-sizing:border-box;margin-top:4px;padding:12px;border-radius:10px;border:1px solid #333a48;background:#1b212c;color:#fff;font-size:16px}
        button{margin-top:20px;width:100%;padding:14px;border:0;border-radius:12px;background:#f5a524;color:#1a1200;font-size:17px;font-weight:700}</style></head>
        <body><h1>AIP TV</h1>$inner</body></html>"""

    fun qr(text: String, size: Int = 512): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        for (x in 0 until size) for (y in 0 until size) bmp.setPixel(x, y, if (m[x, y]) Color.BLACK else Color.WHITE)
        return bmp
    }
}
