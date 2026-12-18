package se.aiptv.tv.data

import java.text.Normalizer

/**
 * Slår ihop varianter av samma kanal ("SE: TV4 HD", "SE | TV4 4K", "TV4 (backup)") och rangordnar dem efter kvalitet.
 * Samma regler som i PC-appen.
 */
object Dedupe {
    val Q_LABEL = mapOf(5 to "8K", 4 to "4K", 3 to "FHD", 2 to "HD", 1 to "SD")
    private val Q_TOK = listOf(
        Regex("\\b(8K|4320P?)\\b", RegexOption.IGNORE_CASE) to 5,
        Regex("\\b(4K|UHD|2160P?)\\b", RegexOption.IGNORE_CASE) to 4,
        Regex("\\b(FHD|1080[PI]?|FULL ?HD)\\b", RegexOption.IGNORE_CASE) to 3,
        Regex("\\b(HD|720P?|HQ)\\b", RegexOption.IGNORE_CASE) to 2,
        Regex("\\b(SD|576[PI]?|480P?|LQ|LOW)\\b", RegexOption.IGNORE_CASE) to 1,
    )
    private val FPS = Regex("\\b(50|60) ?FPS\\b", RegexOption.IGNORE_CASE)
    private val BACKUP = Regex("\\b(BACKUP|BKP|ALT|RESERV|TEST)\\b|\\(\\s*\\d\\s*\\)\\s*$", RegexOption.IGNORE_CASE)
    private val STRIP = Regex(
        "\\b(8K|4320P?|4K|UHD|2160P?|FHD|1080[PI]?|FULL ?HD|HD|720P?|HQ|SD|576[PI]?|480P?|LQ|LOW|HEVC|H\\.?26[45]|AVC|(?:25|30|50|60) ?FPS|BACKUP|BKP|ALT|RAW|VIP|MULTI|DIRECT|SOURCE|HDR10?|HDR|DOLBY|ATMOS)\\b",
        RegexOption.IGNORE_CASE,
    )
    val PREFIX = Regex("^\\s*[\\[|(]?\\s*([A-Za-z]{2,6})\\s*[\\]|):\\-]+\\s*")
    private val BRACKETS = Regex("\\[[^\\]]*]|\\([^)]*\\)")
    private val NON_KEY = Regex("[^\\p{L}\\p{N}+&]+")

    data class Quality(val lv: Int, val fps: Boolean, val backup: Boolean)

    fun normSup(s: String): String = s
        .replace("ᶠᴴᴰ", " FHD").replace("ᵁᴴᴰ", " UHD").replace("ᴴᴰ", " HD").replace("⁴ᴷ", " 4K")
        .replace("ˢᴰ", " SD").replace("ᴿᴬᵂ", " RAW")
        .replace(Regex("[\\u1D2C-\\u1D6A\\u2070-\\u209F]+"), " ")

    fun quality(name: String): Quality {
        val s = normSup(name)
        val lv = Q_TOK.firstOrNull { it.first.containsMatchIn(s) }?.second ?: 0
        return Quality(lv, FPS.containsMatchIn(s), BACKUP.containsMatchIn(s))
    }

    data class Split(val prefix: String, val rest: String)

    fun split(name: String): Split {
        val s = normSup(name)
        val m = PREFIX.find(s)
        val prefix = m?.groupValues?.get(1)?.uppercase() ?: ""
        val rest = (if (m != null) s.substring(m.range.last + 1) else s)
            .replace(BRACKETS, " ").replace(STRIP, " ").replace(Regex("[|:]+"), " ")
            .replace(Regex("\\s{2,}"), " ").trim()
        return Split(prefix, rest)
    }

    fun key(name: String): String {
        val (prefix, rest) = split(name)
        val k = norm(rest).replace(NON_KEY, "")
        return if (k.isNotEmpty()) "$prefix|$k" else "x|" + norm(name)
    }

    fun levelOfHeight(h: Int) = when { h >= 2000 -> 4; h >= 1000 -> 3; h >= 700 -> 2; else -> 1 }

    fun effLevel(s: LiveStream): Int {
        val st = Store.state.srcStats[s.id.toString()]
        return if (st != null && st.h > 0) levelOfHeight(st.h) else if (s.q.lv > 0) s.q.lv else 2
    }

    fun score(s: LiveStream): Int {
        val st = Store.state.srcStats[s.id.toString()]
        val cap = Store.settings.maxQ
        val lv = effLevel(s)
        var sc = lv * 10 + (if (s.q.fps) 2 else 0) - (if (s.q.backup) 15 else 0)
        if (st != null && st.fails > 0 && System.currentTimeMillis() - st.at < 3 * 86_400_000L) sc -= 6 * minOf(st.fails, 3)
        if (cap > 0 && lv > cap) sc -= 100
        return sc
    }

    fun rank(vars: List<LiveStream>): List<LiveStream> =
        vars.withIndex().sortedWith(compareByDescending<IndexedValue<LiveStream>> { score(it.value) }.thenBy { it.index }).map { it.value }

    /** Varianterna i den ordning de ska provas, med ett eget val först. */
    fun ordered(ch: Channel, forceId: String? = null): List<LiveStream> {
        val ranked = rank(ch.variants)
        val pick = forceId ?: Store.d.srcPref[ch.key]
        val p = ranked.firstOrNull { it.id.toString() == pick }
        return if (p != null) listOf(p) + ranked.filter { it !== p } else ranked
    }

    fun group(list: List<LiveStream>, merge: Boolean): List<Channel> {
        if (!merge) return list.map { Channel.single(it) }
        val groups = LinkedHashMap<String, MutableList<LiveStream>>()
        for (s in list) groups.getOrPut(key(s.name)) { mutableListOf() }.add(s)
        return groups.map { (k, items) ->
            if (items.size == 1) Channel.single(items[0])
            else {
                val best = rank(items)[0]
                val sp = split(best.name)
                val name = (if (sp.prefix.isNotEmpty()) sp.prefix + ": " else "") + sp.rest.ifEmpty { best.name }
                Channel(
                    key = "g:$k", name = name, variants = items,
                    cats = items.flatMap { it.cats }.distinct(),
                    num = items.map { it.num }.filter { it > 0 }.minOrNull() ?: 0,
                    logo = items.firstOrNull { !it.logo.isNullOrBlank() }?.logo,
                    epgId = items.firstOrNull { !it.epgId.isNullOrBlank() }?.epgId,
                )
            }
        }
    }

    fun badge(ch: Channel): String? {
        val best = ordered(ch).first()
        val lv = effLevel(best)
        val known = best.q.lv > 0 || (Store.state.srcStats[best.id.toString()]?.h ?: 0) > 0
        val showQ = known && (lv >= 3 || ch.variants.size > 1)
        val parts = mutableListOf<String>()
        if (showQ) parts += Q_LABEL[lv] ?: ""
        if (ch.variants.size > 1) parts += "${ch.variants.size} källor"
        return if (parts.isEmpty()) null else parts.joinToString(" · ")
    }
}

/** Gemener utan accenter, för sökning. */
fun norm(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(MARKS, "")
private val MARKS = Regex("\\p{Mn}+")

/**
 * Söktext: gemener utan accenter, och "snygga" tecken från leverantören (ᴴᴰ, 𝐒𝐕𝐓, ＳＶＴ) blir vanliga bokstäver.
 * Snabb väg för vanlig ASCII-text, eftersom den körs på hela biblioteket. (Ändrar inte norm(), som ger kanalernas nycklar.)
 */
fun searchNorm(s: String): String {
    var ascii = true
    for (c in s) if (c.code > 127) { ascii = false; break }
    if (ascii) return s.lowercase()
    val d = Normalizer.normalize(s, Normalizer.Form.NFKD)
    val sb = StringBuilder(d.length)
    for (c in d) if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) sb.append(c)
    return sb.toString().lowercase()
}
