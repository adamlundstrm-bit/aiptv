package se.aiptv.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {
    private fun hit(q: String, name: String) = Library.matches(Library.searchWords(q), searchNorm(name))

    @Test fun vanligSokning() {
        assertTrue(hit("svt1", "SE: SVT1 HD"))
        assertTrue(hit("SVT 1", "SE: SVT1 HD"))
        assertTrue(hit("batman", "SE - The Batman (2022)"))
        assertFalse(hit("batman", "SE - Superman"))
    }

    @Test fun accenterOchSvenskaBokstaver() {
        assertTrue(hit("malmo", "Malmö FF"))
        assertTrue(hit("Malmö", "MALMO FF"))
        assertTrue(hit("amelie", "Amélie"))
    }

    @Test fun snyggaTeckenFranLeverantoren() {
        assertTrue(hit("svt hd", "SE: SVT1 ᴴᴰ"))
        assertTrue(hit("svt", "SE: \uD835\uDC12\uD835\uDC15\uD835\uDC13 1")) // 𝐒𝐕𝐓 i fetstil
        assertTrue(hit("svt", "ＳＶＴ２"))
    }

    @Test fun skiljetecken() {
        assertTrue(hit("spider-man", "SE - Spider-Man: No Way Home"))
        assertTrue(hit("se: tv4", "SE| TV4 FHD"))
        assertEquals(emptyList<String>(), Library.searchWords("  - "))
    }
}
