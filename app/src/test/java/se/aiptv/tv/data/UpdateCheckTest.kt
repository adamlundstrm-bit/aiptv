package se.aiptv.tv.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Beslutet om TV:n ska uppdatera sig utifrån update.json. */
@RunWith(RobolectricTestRunner::class)
class UpdateCheckTest {
    private fun upd(code: Int?, apk: String = "https://github.com/x/releases/download/v1.0.5/aiptv.apk") = JSONObject().apply {
        if (code != null) put("versionCode", code)
        put("versionName", "1.0.5"); put("apk", apk); put("notes", "Nyheter")
    }

    @Test fun `nyare version hittas`() {
        val u = pickUpdate(upd(105), currentCode = 104, skippedCode = 0, manual = false)
        assertNotNull(u)
        assertEquals(105, u!!.versionCode); assertEquals("1.0.5", u.versionName); assertEquals("Nyheter", u.notes)
    }

    @Test fun `samma eller äldre version ignoreras`() {
        assertNull(pickUpdate(upd(105), 105, 0, false))
        assertNull(pickUpdate(upd(104), 105, 0, false))
        assertNull(pickUpdate(upd(105), 105, 0, manual = true))
    }

    @Test fun `saknat eller trasigt versionsnummer ignoreras`() {
        assertNull(pickUpdate(upd(null), 100, 0, false))
        assertNull(pickUpdate(JSONObject().put("versionCode", "abc").put("apk", "https://x/a.apk"), 100, 0, false))
    }

    @Test fun `apk-länk måste vara en webbadress`() {
        assertNull(pickUpdate(upd(200, apk = ""), 100, 0, false))
        assertNull(pickUpdate(upd(200, apk = "file:///sdcard/evil.apk"), 100, 0, false))
        assertNotNull(pickUpdate(upd(200, apk = "http://x/a.apk"), 100, 0, false))
    }

    @Test fun `överhoppad version visas inte automatiskt men går att hämta manuellt`() {
        assertNull(pickUpdate(upd(106), 105, skippedCode = 106, manual = false))
        assertNotNull(pickUpdate(upd(106), 105, skippedCode = 106, manual = true))
        assertNotNull(pickUpdate(upd(107), 105, skippedCode = 106, manual = false))
    }

    @Test fun `versionsnumret följer byggnumret som i release-flödet`() {
        // build.gradle.kts: versionCode = 100 + BUILD_NUMBER; release.yml: update.json versionCode = 100 + run_number.
        val installed = 100 + 41
        assertNotNull(pickUpdate(upd(100 + 42), installed, 0, false))
    }
}
