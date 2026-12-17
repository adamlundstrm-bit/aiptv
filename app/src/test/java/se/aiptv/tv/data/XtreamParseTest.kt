package se.aiptv.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

/** Tolkning av Xtream-serverns listor, med exempelsvar som liknar riktiga leverantörers. */
@RunWith(RobolectricTestRunner::class)
class XtreamParseTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun json(s: String): File = tmp.newFile().apply { writeText(s) }

    @Test fun `livekanaler läses med alla fält`() {
        val l = Xtream.parseLive(json("""
            [{"num": 3, "name": "SE: TV4 HD", "stream_id": "12", "stream_icon": "http://x/tv4.png",
              "epg_channel_id": "tv4.se", "tv_archive": 1, "tv_archive_duration": "7", "category_id": "5",
              "extra": {"nested": [1, 2]}}]
        """))
        assertEquals(1, l.size)
        val s = l[0]
        assertEquals(12, s.id); assertEquals("SE: TV4 HD", s.name); assertEquals("http://x/tv4.png", s.logo)
        assertEquals(listOf("5"), s.cats); assertEquals(3, s.num); assertEquals("tv4.se", s.epgId)
        assertTrue(s.archive); assertEquals(7, s.archiveDays)
    }

    @Test fun `saknade och trasiga fält ger standardvärden`() {
        val s = Xtream.parseLive(json("""[{"stream_id": 5, "name": null, "stream_icon": null, "num": "", "tv_archive": "0"}]"""))[0]
        assertEquals("", s.name); assertNull(s.logo); assertEquals(0, s.num); assertFalse(s.archive)
        assertEquals(emptyList<String>(), s.cats)
    }

    @Test fun `category_ids används före category_id`() {
        val s = Xtream.parseLive(json("""[{"stream_id": 1, "name": "A", "category_id": "9", "category_ids": [5, "6", 5]}]"""))[0]
        assertEquals(listOf("5", "6"), s.cats)
    }

    @Test fun `poster utan giltigt id hoppas över och dubbletter tas bort`() {
        val l = Xtream.parseLive(json("""
            [{"stream_id": 1, "name": "A"}, {"name": "utan id"}, {"stream_id": "abc", "name": "B"},
             {"stream_id": 1, "name": "A igen"}, "skräp", 42, {"stream_id": 2, "name": "C"}]
        """))
        assertEquals(listOf(1, 2), l.map { it.id })
        assertEquals("A", l[0].name)
    }

    @Test fun `svar som objekt med id som nycklar fungerar också`() {
        val l = Xtream.parseLive(json("""{"1": {"stream_id": 1, "name": "A"}, "2": {"stream_id": 2, "name": "B"}, "x": null}"""))
        assertEquals(listOf(1, 2), l.map { it.id })
    }

    @Test fun `tom lista ger inga kanaler`() {
        assertEquals(0, Xtream.parseLive(json("[]")).size)
    }

    @Test fun `html eller felmeddelande från servern ger ett fel`() {
        assertThrows(IOException::class.java) { Xtream.parseLive(json("\"Access denied\"")) }
    }

    @Test fun `filmer läses med år, filändelse och tmdb`() {
        val l = Xtream.parseVod(json("""
            [{"stream_id": "1", "name": "Heat (1995)", "container_extension": "", "rating": "8.3", "tmdb": "0", "added": "1700000000"},
             {"stream_id": 2, "title": "The Matrix", "container_extension": "mkv", "year": "1999", "tmdb_id": "603"}]
        """))
        assertEquals(2, l.size)
        val a = l[0]
        assertEquals("mp4", a.ext); assertEquals("1995", a.year); assertNull(a.tmdb)
        assertEquals(8.3f, a.rating, 0.001f); assertEquals(1_700_000_000L, a.added)
        val b = l[1]
        assertEquals("The Matrix", b.name); assertEquals("mkv", b.ext); assertEquals("1999", b.year); assertEquals("603", b.tmdb)
    }

    @Test fun `serier läses med releasedatum`() {
        val s = Xtream.parseSeries(json("""
            [{"series_id": 77, "name": "Breaking Bad", "cover": "http://x/bb.jpg", "releaseDate": "2008-01-20",
              "last_modified": "1600000000", "rating": "9", "category_ids": [3]}, {"name": "utan id"}]
        """))
        assertEquals(1, s.size)
        assertEquals(77, s[0].id); assertEquals("2008", s[0].year); assertEquals("http://x/bb.jpg", s[0].cover)
        assertEquals(listOf("3"), s[0].cats); assertEquals(1_600_000_000L, s[0].added)
    }

    @Test fun `kategorier läses och dubbletter tas bort`() {
        val c = Xtream.parseCategories(json("""
            [{"category_id": "1", "category_name": "SWEDEN | Sport"}, {"category_id": "1", "category_name": "dubblett"},
             {"category_name": "utan id"}, {"category_id": 2}]
        """))
        assertEquals(listOf("1", "2"), c.map { it.id })
        assertEquals("SE", c[0].prefix)
        assertEquals("?", c[1].name)
    }
}
