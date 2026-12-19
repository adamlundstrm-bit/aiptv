package se.aiptv.tv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Startsidans rader och topplistor får bara visa SE och SCA – aldrig t.ex. indiska 4K-filmer. */
class TopListLangTest {
    private fun v(id: Int, name: String, vararg cats: String, added: Long = id.toLong()) =
        Vod(id, name, null, cats.toList(), added, 0f, "mp4", "2024", null)

    private val cats = listOf(
        Category("1", "SE | Filmer"), Category("2", "SCA | Filmer"), Category("3", "4K-SE"),
        Category("4", "IN | 4K Movies"), Category("5", "4K Movies"), Category("6", "NO | Filmer"), Category("7", "PL | Filmy"),
    )
    private val lib = VodLib(cats, listOf(
        v(1, "Svensk film", "1"), v(2, "Skandinavisk film", "2"), v(3, "Svensk 4K", "3"),
        v(4, "Indisk 4K", "4"), v(5, "Okänd 4K", "5"), v(6, "Norsk film", "6"), v(7, "Polsk film", "7"),
        v(8, "SE - Titel i namnet 4K", "5"),
    ))

    @Test fun uhdOnlySeAndSca() {
        assertEquals(setOf(3, 8), lib.uhd.map { it.id }.toSet())
    }

    @Test fun preferredOnlySeAndSca() {
        assertEquals(setOf(1, 2, 3, 8), lib.preferred.map { it.id }.toSet())
    }

    @Test fun topLang() {
        assertEquals(listOf(true, true, false, false, false), listOf("SE", "SCA", "NORDIC", "IN", "").map { Library.topLang(it) })
    }
}
