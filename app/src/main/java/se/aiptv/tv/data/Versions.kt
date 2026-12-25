package se.aiptv.tv.data

/** Ett val i rutan som kommer upp när man trycker Spela: en kategori hos leverantören och filmfilen som ligger där. */
class Source(val vod: Vod, val catId: String?, val label: String, val lang: String)

/** Känner igen samma film i olika kategorier, fast leverantören skriver titeln på olika sätt. */
object Versions {
    private val QUALITY = setOf("8K", "4K", "UHD", "2160P", "FHD", "1080P", "HD", "720P", "SD", "HDR", "HDR10", "DV", "HEVC", "H265", "X265", "H264", "X264",
        "VOD", "MOVIE", "MOVIES", "FILM", "FILMER", "MULTI", "SUB", "SUBS", "DUB")
    private val LANG_WORDS = setOf("SWE", "SWEDEN", "SWEDISH", "SVERIGE", "SVENSK", "SVENSKA", "SCANDINAVIA", "SCANDI", "NORDIC", "NORDEN",
        "NORWAY", "NORGE", "DENMARK", "DANMARK", "FINLAND", "ENGLISH")
    private val LANG = LANG_WORDS + setOf("SE", "SV", "SCA", "SCE", "NO", "DK", "FI", "EN", "UK", "US")
    // Ett ord i början av namnet och tecknen efter det ("SE | ", "4K-", "[SCA] ").
    private val LEAD = Regex("\\G[\\s\\[|(┃:\\-–/]*([A-Za-z0-9]{2,12})([\\s\\]|):┃\\-–/]+)")
    private val PUNCT = Regex("[\\]|):┃\\-–/]")
    private val CODE = Regex("[A-Z]{2,3}")
    private val BRACKET_YEAR = Regex("[\\[(]\\s*(19|20)\\d{2}\\s*[\\])]")
    private val BRACKETS = Regex("\\[[^\\]]*]|\\([^)]*\\)")
    private val QUALITY_WORDS = Regex("\\b(8K|4K|UHD|2160P|FHD|1080P|720P|HD|SD|HDR10|HDR|HEVC|[XH]\\.?26[45]|MULTI|SUBS?|DUB)\\b", RegexOption.IGNORE_CASE)
    private val TRAIL_TAG = Regex("[\\s]*[|\\-–:┃]\\s*([A-Z]{2,12})[\\s|\\-–:┃]*$")
    private val TRAIL_YEAR = Regex("[\\s|\\-–:.┃]+((?:19|20)\\d{2})[\\s|\\-–:┃]*$")

    // Landskoder räknas bara med versaler, så att "It - …" och "Up: …" får vara kvar som titlar.
    private fun isTag(t: String) = t.uppercase().let { it in QUALITY || it in LANG_WORDS } || CODE.matches(t)

    /** Jämförelsenyckel för en filmtitel: utan språk, kvalitet, år och skiljetecken ("SE-4K - Inception (2010)" = "inception"). */
    fun titleKey(name: String, year: String): String {
        var s = Dedupe.normSup(name)
        var pos = 0; var cut = 0
        while (true) {
            val m = LEAD.find(s, pos)?.takeIf { it.range.first == pos } ?: break
            if (!isTag(m.groupValues[1])) break
            pos = m.range.last + 1
            if (PUNCT.containsMatchIn(m.groupValues[2])) cut = pos
        }
        if (s.drop(cut).any { it.isLetterOrDigit() }) s = s.drop(cut)
        val yearInBrackets = BRACKET_YEAR.containsMatchIn(s)
        s = s.replace(BRACKETS, " ").replace(QUALITY_WORDS, " ")
        repeat(3) {
            TRAIL_TAG.find(s)?.let { if (it.range.first > 0 && it.groupValues[1] in LANG) s = s.take(it.range.first) }
            // Året tas bara bort när det är filmens årtal, inte en del av titeln ("Wonder Woman 1984 (2020)").
            if (!yearInBrackets) TRAIL_YEAR.find(s)?.let { if (it.range.first > 0 && it.groupValues[1] == year) s = s.take(it.range.first) }
        }
        val key = squash(s)
        return key.ifEmpty { squash(name) }.ifEmpty { name }
    }

    private fun squash(s: String): String {
        val n = searchNorm(s.replace("&", " and "))
        val sb = StringBuilder(n.length)
        for (c in n) if (c.isLetterOrDigit()) sb.append(c)
        return sb.toString()
    }

    /** Samma utgivningsår (± 1). Saknas året avgör TMDB-id:t, om båda har ett. */
    fun sameFilm(a: Vod, b: Vod): Boolean {
        val ya = a.year.toIntOrNull(); val yb = b.year.toIntOrNull()
        if (ya != null && yb != null) return kotlin.math.abs(ya - yb) <= 1
        return a.tmdb == null || b.tmdb == null || a.tmdb == b.tmdb
    }
}
