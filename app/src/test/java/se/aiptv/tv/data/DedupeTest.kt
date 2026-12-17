package se.aiptv.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sammanslagning av kanalvarianter ("SE: TV4 HD" + "SE | TV4 4K" = samma kanal). */
class DedupeTest {

    @Test fun `varianter av samma kanal får samma nyckel`() {
        val k = Dedupe.key("SE: TV4 HD")
        for (n in listOf("SE | TV4 4K", "SE: TV4", "[SE] TV4 FHD", "SE: TV4 (backup)", "SE: TV4 ᴴᴰ", "SE: TV4 HEVC 50fps", "se: tv4 uhd"))
            assertEquals(n, k, Dedupe.key(n))
    }

    @Test fun `mellanslag och accenter spelar ingen roll`() {
        assertEquals(Dedupe.key("SE: SVT1 HD"), Dedupe.key("SE: SVT 1"))
        assertEquals(Dedupe.key("SE: Kanal Fém"), Dedupe.key("SE: Kanal Fem HD"))
    }

    @Test fun `olika kanaler slås inte ihop`() {
        assertNotEquals(Dedupe.key("SE: TV4"), Dedupe.key("SE: TV4 Film"))
        assertNotEquals(Dedupe.key("SE: Kanal 5"), Dedupe.key("SE: Kanal 9"))
        assertNotEquals(Dedupe.key("SE: SVT1"), Dedupe.key("SE: SVT2"))
    }

    @Test fun `samma kanal från olika länder slås inte ihop`() {
        assertNotEquals(Dedupe.key("SE: Discovery"), Dedupe.key("NO: Discovery"))
        assertNotEquals(Dedupe.key("SE: Eurosport 1"), Dedupe.key("UK: Eurosport 1"))
    }

    @Test fun `namn som bara består av kvalitetsord får en egen nyckel`() {
        assertTrue(Dedupe.key("HD").startsWith("x|"))
    }

    @Test fun `prefix och namn delas upp`() {
        assertEquals(Dedupe.Split("SE", "TV4"), Dedupe.split("SE | TV4 HD"))
        assertEquals(Dedupe.Split("UK", "BBC One"), Dedupe.split("[UK] BBC One FHD"))
        assertEquals(Dedupe.Split("", "TV4"), Dedupe.split("TV4 HD"))
    }

    @Test fun `kvalitet läses ur namnet`() {
        assertEquals(5, Dedupe.quality("SE: TV4 8K").lv)
        assertEquals(4, Dedupe.quality("SE: TV4 4K").lv)
        assertEquals(4, Dedupe.quality("SE: TV4 UHD").lv)
        assertEquals(4, Dedupe.quality("SE: TV4 ᵁᴴᴰ").lv)
        assertEquals(3, Dedupe.quality("SE: TV4 FHD").lv)
        assertEquals(3, Dedupe.quality("SE: TV4 1080p").lv)
        assertEquals(2, Dedupe.quality("SE: TV4 HD").lv)
        assertEquals(2, Dedupe.quality("SE: TV4 720p").lv)
        assertEquals(1, Dedupe.quality("SE: TV4 SD").lv)
        assertEquals(0, Dedupe.quality("SE: TV4").lv)
    }

    @Test fun `bildfrekvens och reservkällor känns igen`() {
        assertTrue(Dedupe.quality("SE: TV4 HD 50fps").fps)
        assertFalse(Dedupe.quality("SE: TV4 HD").fps)
        assertTrue(Dedupe.quality("SE: TV4 HD BACKUP").backup)
        assertTrue(Dedupe.quality("SE: TV4 (2)").backup)
        assertFalse(Dedupe.quality("SE: TV4 HD").backup)
    }

    @Test fun `utan sammanslagning blir varje ström en egen kanal`() {
        val list = listOf(live(1, "SE: TV4 HD"), live(2, "SE: TV4 4K"))
        val ch = Dedupe.group(list, merge = false)
        assertEquals(listOf("1", "2"), ch.map { it.key })
    }

    @Test fun `en ensam kanal behåller sitt namn och id`() {
        val ch = Dedupe.group(listOf(live(7, "SE: TV4 HD"), live(8, "SE: SVT1 HD")), merge = true)
        assertEquals(listOf("7", "8"), ch.map { it.key })
        assertEquals("SE: TV4 HD", ch[0].name)
    }

    private fun live(id: Int, name: String) = LiveStream(id, name, null, listOf("1"), 0, null, false, 0)
}

class CategoryTest {
    @Test fun `landsprefix normaliseras`() {
        assertEquals("SE", Category("1", "SWEDEN | Sport").prefix)
        assertEquals("SE", Category("1", "|SE| Film").prefix)
        assertEquals("SE", Category("1", "Svenska kanaler").prefix)
        assertEquals("NO", Category("1", "NORGE: Film").prefix)
        assertEquals("UK", Category("1", "ENGLAND | News").prefix)
        assertEquals("", Category("1", "Sports").prefix)
    }

    @Test fun `svenska kategorier känns igen`() {
        assertTrue(Category("1", "SE | Nyheter").swedish)
        assertTrue(Category("1", "Sverige").swedish)
        assertTrue(Category("1", "Svenska kanaler").swedish)
        assertFalse(Category("1", "UK: Sports").swedish)
        assertFalse(Category("1", "Sports").swedish)
    }
}
