package se.aiptv.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId
import java.time.ZonedDateTime

/** darts.json från GitHub-jobbet (.github/scripts/build_darts.py) ska tolkas rätt, även när fält saknas. */
@RunWith(RobolectricTestRunner::class)
class DartsParseTest {
    private val sthlm = ZoneId.of("Europe/Stockholm")

    private val json = """
        {"generated":1797548400,"source":"Wikipedia (CC BY-SA 4.0)",
         "events":[
           {"name":"World Masters","page":"2027 PDC World Masters","tour":"PDC","kind":"major","start":"2027-01-27","end":"2027-01-31","place":"Milton Keynes","country":"England"},
           {"name":"PDC World Darts Championship","page":"2027 PDC World Darts Championship","tour":"PDC","kind":"major","start":"2026-12-11","end":"2027-01-03","place":"London","country":"England"},
           {"name":"Trasig","start":"inte ett datum","end":"2027-01-01"}
         ],
         "tournaments":[{"name":"PDC World Darts Championship","matches":[
           {"no":46,"round":"1","session":"evening","start":1797534000,
            "p1":{"name":"Jermaine Wattimena","country":"NED","seed":20,"avg":null},
            "p2":{"name":"Jesús Sálate","country":"ESP","seed":null,"avg":null},"s1":null,"s2":null,"winner":0,"sets":[]},
           {"no":32,"round":"1","session":"evening","start":1797361200,
            "p1":{"name":"Damon Heta","country":"AUS","seed":null,"avg":"92.09"},
            "p2":{"name":"Anton Östlund","country":"SWE","seed":null,"avg":"86.92"},"s1":3,"s2":2,"winner":1,"sets":[[3,0],[3,1],[1,3],[0,3],[4,2]]},
           {"no":65,"round":"2","session":"afternoon","start":1797769800,"p1":{"name":""},"p2":{"name":""},"s1":null,"s2":null,"winner":0,"sets":[]}
         ]}]}
    """.trimIndent()

    @Test fun parsesEventsAndSkipsBrokenOnes() {
        val f = Darts.parse(json, sthlm)
        assertEquals(1797548400_000L, f.generated)
        assertEquals(listOf("PDC World Darts Championship", "World Masters"), f.events.map { it.name })
        val wc = f.events[0]
        assertEquals(ZonedDateTime.of(2026, 12, 11, 0, 0, 0, 0, sthlm).toInstant().toEpochMilli(), wc.start)
        assertTrue(wc.ongoing(ZonedDateTime.of(2027, 1, 3, 23, 30, 0, 0, sthlm).toInstant().toEpochMilli()))
        assertFalse(wc.ongoing(ZonedDateTime.of(2027, 1, 4, 0, 0, 1, 0, sthlm).toInstant().toEpochMilli()))
    }

    @Test fun parsesMatchesInTimeOrder() {
        val t = Darts.parse(json, sthlm).tournaments.single()
        assertEquals(listOf(32, 46, 65), t.matches.map { it.no })
        val a = t.matches[0]
        assertTrue(a.finished); assertEquals(1, a.winner); assertEquals(3, a.s1); assertEquals(2, a.s2)
        assertTrue(a.swedish); assertTrue(a.p2.swedish); assertEquals("92.09", a.p1.avg)
        assertEquals(4 to 2, a.sets.last())
        val b = t.matches[1]
        assertFalse(b.finished); assertNull(b.s1); assertEquals(20, b.p1.seed); assertNull(b.p2.seed); assertNull(b.p1.avg)
        assertFalse(b.undecided)
        assertTrue(t.matches[2].undecided)
        assertEquals("Omgång 2", t.matches[2].roundName)
        assertEquals("Final", roundName("F"))
    }

    @Test fun darts_regex_matches_programme_titles() {
        val yes = listOf("Dart: VM", "PDC World Darts Championship", "Dart-VM 2027", "Live: Darts", "Premier League Darts", "World Matchplay")
        val no = listOf("Dartmouth", "Nyheterna", "Darth Vader-special")
        yes.forEach { assertTrue(it, Sports.DARTS.containsMatchIn(it)) }
        no.forEach { assertFalse(it, Sports.DARTS.containsMatchIn(it)) }
    }
}
