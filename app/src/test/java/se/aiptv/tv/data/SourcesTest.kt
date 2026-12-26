package se.aiptv.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Rutan när man trycker Spela ska visa alla kategorier filmen finns i. */
class SourcesTest {
    private fun v(id: Int, name: String, vararg cats: String, year: String = "2010", tmdb: String? = null) =
        Vod(id, name, null, cats.toList(), id.toLong(), 0f, "mp4", year, tmdb)

    private val cats = listOf(
        Category("1", "SE | Filmer"), Category("2", "SCA | Filmer"), Category("3", "SE 4K"),
        Category("4", "4K Movies"), Category("5", "PL | Filmy"),
    )
    private fun labels(v: Vod, vararg all: Vod, hidden: Set<String>? = null) = VodLib(cats, all.toList()).sourcesOf(v, hidden).map { it.label }

    @Test fun `samma film hittas fast titeln skrivs olika`() {
        for (n in listOf("SE - Inception (2010)", "SE-4K - Inception", "|SE| 4K | Inception", "4K-SE - Inception (2010)", "[SCA] Inception 2010",
            "SE 4K: Inception - 2010", "Inception - 2010 - SE", "Inception ᵁᴴᴰ", "SCE - INCEPTION [MULTI SUB]", "Nordic | Inception HEVC"))
            assertEquals(n, "inception", Versions.titleKey(n, "2010"))
    }

    @Test fun `titlar som liknar språk, kvalitet eller årtal förstörs inte`() {
        assertEquals(Versions.titleKey("SE - Avatar: The Way of Water", "2022"), Versions.titleKey("Avatar: The Way of Water (2022)", "2022"))
        assertEquals("itchaptertwo", Versions.titleKey("SE - It - Chapter Two", "2019"))
        assertEquals("1917", Versions.titleKey("SE - 1917 (2019)", "2019"))
        assertEquals("wonderwoman1984", Versions.titleKey("SE - Wonder Woman 1984 (2020)", "2020"))
        assertEquals("walle", Versions.titleKey("WALL-E", "2008"))
        assertNotEquals(Versions.titleKey("SE - 2012 (2009)", "2009"), Versions.titleKey("SE - 1917 (2019)", "2019"))
    }

    @Test fun `alla kategorier visas, svenska först`() {
        val se = v(1, "SE - Inception (2010)", "1")
        assertEquals(listOf("SE | Filmer", "SE 4K", "SCA | Filmer", "4K Movies", "PL | Filmy"),
            labels(se, v(5, "PL - Incepcja", "5", tmdb = "27205"), v(4, "Inception", "4", tmdb = "27205"), v(2, "SCA - Inception", "2"), v(3, "SE-4K - Inception 2010", "3"), se))
    }

    @Test fun `en fil i flera kategorier ger ett val per kategori`() {
        val x = v(1, "Inception", "1", "3")
        val s = VodLib(cats, listOf(x)).sourcesOf(x)
        assertEquals(listOf("SE | Filmer", "SE 4K"), s.map { it.label })
        assertEquals(listOf(1, 1), s.map { it.vod.id })
    }

    @Test fun `nyinspelningar och dolda kategorier visas inte`() {
        val x = v(1, "SE - Dune", "1", year = "2021")
        assertEquals(listOf("SE | Filmer"), labels(x, x, v(2, "SCA - Dune", "2", year = "1984")))
        assertEquals(listOf("SE | Filmer"), labels(x, x, v(3, "Dune", "4", year = "2021"), hidden = setOf("4")))
    }
}
