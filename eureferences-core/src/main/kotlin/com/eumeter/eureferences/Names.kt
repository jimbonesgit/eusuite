package com.eumeter.eureferences


/**
 * Names and titles made comparable. A citation says "Müller", the list says "Mueller, H."; one says "van der
 * Berg", the other "Berg": the rules for calling two names the same, or nearly the same, live here and nowhere
 * else, so the matcher, the resolver and the internet check all agree.
 */
object Names {
    /** Words that belong to a family name without being the name itself. Compared in lower case. */
    val PARTICLES = setOf(
        "van", "von", "de", "der", "den", "del", "della", "dello", "di", "da", "das", "dos", "do", "du", "des",
        "la", "le", "lo", "ter", "ten", "te", "zu", "zur", "zum", "af", "av", "al", "el", "bin", "ibn", "op", "het", "'t",
    )

    private val marks = Regex("\\p{M}+")
    private val notWord = Regex("[^\\p{L}\\p{N}]+")

    /** Lower case, no accents, letters and digits only, single spaces. "Ångström-Müller" → "angstrom muller". */
    fun fold(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) when (c) {
            'ß' -> sb.append("ss"); 'ø', 'Ø' -> sb.append('o'); 'æ', 'Æ' -> sb.append("ae"); 'œ', 'Œ' -> sb.append("oe")
            'ł', 'Ł' -> sb.append('l'); 'đ', 'Đ', 'ð', 'Ð' -> sb.append('d'); 'þ', 'Þ' -> sb.append("th"); 'ı' -> sb.append('i')
            else -> sb.append(c)
        }
        val plain = marks.replace(Platform.nfkd(sb), "")
        return notWord.replace(plain.lowercase(), " ").trim()
    }

    /** German writes ü as ue when the key is missing: "Mueller" and "Müller" are one name, not a near miss. */
    private fun foldGerman(s: String): String =
        fold(s.replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("Ä", "Ae").replace("Ö", "Oe").replace("Ü", "Ue"))

    /** The whole family name as one word: "van der Berg" → "vanderberg". */
    fun familyFull(family: String): String = fold(family).replace(" ", "")

    /** The family name without its particles: "van der Berg" → "berg". A name that is only particles stays whole. */
    fun familyCore(family: String): String {
        val words = fold(family).split(' ').filter { it.isNotEmpty() }
        val core = words.dropWhile { it in PARTICLES }
        return (if (core.isEmpty()) words else core).joinToString("")
    }

    // One citation is held against every work of a library, and a library has thousands: what a name folds to is
    // worked out once. Forgotten whole when it has grown past any library's names, so it never becomes a leak.
    private class Folded(val full: String, val core: String, val german: String)
    private val folded = Platform.sharedMap<String, Folded>()
    private fun folded(family: String): Folded = folded[family] ?: run {
        if (folded.size > 60_000) folded.clear()
        Folded(familyFull(family), familyCore(family), foldGerman(family).replace(" ", "")).also { folded[family] = it }
    }

    /** The same name letter for letter once case and accents are put aside, particles included: "Waal" is not "de Waal". */
    fun exactFamily(a: String, b: String): Boolean = folded(a).full.let { it.isNotEmpty() && it == folded(b).full }

    fun sameFamily(a: String, b: String): Boolean {
        val na = folded(a); val nb = folded(b)
        val fa = na.full; val fb = nb.full
        if (fa.isEmpty() || fb.isEmpty()) return false
        if (fa == fb) return true
        val ca = na.core; val cb = nb.core
        if (ca == cb || ca == fb || fa == cb) return true
        // a Japanese or Chinese citation gives the family name, the list the whole name with no space between
        if (fa[0].code > 0x2E7F && fb[0].code > 0x2E7F && minOf(fa.length, fb.length) >= 2 && (fa.startsWith(fb) || fb.startsWith(fa))) return true
        val ga = na.german; val gb = nb.german
        return ga == gb || ga == fb || fa == gb
    }

    /**
     * Not the same, but so close that a slip of the hand is the likely reason: one letter wrong, missing, added or
     * swapped in a name of four letters or more, two in a name of eight or more. Short names are never "near":
     * Li and Lu are two people.
     */
    fun nearFamily(a: String, b: String): Boolean {
        if (a.isBlank() || b.isBlank() || sameFamily(a, b)) return false
        val ca = folded(a).core; val cb = folded(b).core
        val shortest = minOf(ca.length, cb.length)
        // names too short to be near, or further apart in length than any slip allowed, need no measuring
        if (shortest < 4 || kotlin.math.abs(ca.length - cb.length) > (if (shortest >= 8) 2 else 1)) return false
        val d = distance(ca, cb)
        return (shortest >= 4 && d <= 1) || (shortest >= 8 && d <= 2)
    }

    /** Edit distance where swapping two neighbours counts once ("Simth" is one slip from "Smith"). */
    fun distance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, d[i - 2][j - 2] + 1)
            d[i][j] = v
        }
        return d[a.length][b.length]
    }

    private val smallWords = setOf("a", "an", "the", "of", "and", "in", "on", "for", "to", "le", "la", "les", "der", "die", "das", "und", "et", "de", "des", "du", "un", "une", "ein", "eine")

    /** The words of a title that carry it, folded: what two spellings of one title share. */
    fun titleWords(title: String): Set<String> = fold(title).split(' ').filter { it.isNotEmpty() && it !in smallWords }.toSet()

    /** 0..1: how much of two titles is the same words. 1 for the same title however it is capitalised or punctuated. */
    fun titleSimilarity(a: String, b: String): Double {
        val wa = titleWords(a); val wb = titleWords(b)
        if (wa.isEmpty() || wb.isEmpty()) return 0.0
        val shared = wa.count { it in wb }
        return shared.toDouble() / (wa.size + wb.size - shared)
    }

    // ---- reading names -------------------------------------------------------------------------------------------

    // A name with one of these words is a body, not a person, and is kept whole.
    private val orgWord = Regex(
        "\\b(universit[yäé]\\w*|organi[sz]ation|institute?|association|committee|council|agency|ministry|society|department|" +
            "group|consortium|bureau|office|commission|foundation|collaboration|network|team|board|cent(?:re|er)|academy|nations|" +
            "union|bank|service|trust|program(?:me)?|gesellschaft|ministerium|verband|soci[eé]t[eé]|minist[eè]re)\\b|協会|学会|委員会|省$|庁$|研究所",
        RegexOption.IGNORE_CASE,
    )
    private val etAlEnd = Regex("(?:[,;]?\\s*(?:&|and|und)?\\s*\\bet\\.?\\s+al(?:ii)?\\b\\.?|[,;]?\\s*\\b(?:and others|u\\.\\s?a\\.)|[,;]?\\s*(?:\\.\\.\\.|…)|\\s*(?:ほか|他|ら))[,.;]?\\s*$")
    /**
     * WHAT A LIST WRITES BESIDE A NAME to say what the person did: editor, translator, in English, French, German, Spanish,
     * Italian and Japanese. In brackets, or after the last name with its full stop. It is no part of a name or a title.
     */
    internal const val ROLES = "[Ee]ds?|[Ee]ditors?|[Hh]rsgg?|[Hh]g|[Hh]erausgeber(?:in|innen)?|[Dd]irs?|[Dd]irecteurs?|[Dd]irectrices?|[ÉEé]ds?|[ÉEé]dit(?:eur|rice)s?|[Cc]oords?|[Cc]omps?|[Tt]rans|[Tt]rad|[ÜU]bers|[Cc]urat?|編著?|編集|監修|監訳|訳|著|編者|訳者"
    private val editorMark = Regex("\\s*[(\\[（［]\\s*(?:$ROLES)\\.?\\s*[)\\]）］]\\.?|(?<=[\\s,.])(?:[Ee]ds?|[Hh]rsgg?|[Hh]g|[Dd]irs?|[ÉEé]ds?|[Cc]oords?)\\.(?=\\s*(?:$|[,;:]))|\\b[Ee]ds?\\.?$|(?<=[\\p{Script=Han}\\p{Script=Hiragana}\\p{Script=Katakana}])\\s*(?:編著?|監修|監訳|訳|著)(?=\\s*(?:$|[,、;；・]))")
    private val conj = Regex("\\s*[,;]?\\s+(?:and|und|u\\.|et|y|e)\\s+|\\s*[,;]?\\s*&\\s*")
    /** A name in Japanese or Chinese: the family stands first, and a blank, if there is one, stands between ("森 彩" is Mori Aya). */
    private fun eastern(s: String) = s.any { it.code > 0x2E7F } && s.none { it.isLetter() && it.code < 0x2E80 }
    private val initialTok = Regex("(?:\\p{Lu}\\.-?)+\\p{Lu}?|\\p{Lu}")           // J.  J.A.  J.-P.  J
    private val capsTok = Regex("\\p{Lu}{1,3}")                                   // JA as Vancouver writes initials
    private val capsName = Regex("\\p{Lu}[\\p{Lu}'’\\-]{3,}")
    private val suffixTok = Regex("jr\\.?|sr\\.?|ii|iii|iv", RegexOption.IGNORE_CASE)

    private val lineage = Regex("(?:jr|sr|[2-9](?:nd|rd|th)|ii|iii|iv)\\.?", RegexOption.IGNORE_CASE)
    /** Whether [s] is what follows a name and is no part of it: "Jr.", "3rd", "III". */
    fun isLineage(s: String): Boolean = lineage.matches(s.trim())
    /** "Jim 3rd" as Jim and 3rd; a name with nothing after it has "". The first word is always the name's. */
    fun lineage(s: String): Pair<String, String> { val at = s.trim().lastIndexOf(' '); return if (at > 0 && isLineage(s.trim().substring(at + 1))) s.trim().substring(0, at).trimEnd(',', ' ') to s.trim().substring(at + 1) else s.trim() to "" }
    /** A name as CSL keeps it. */
    fun csl(family: String, given: String = "", suffix: String = ""): Map<String, Any?> = linkedMapOf<String, Any?>("family" to family).also { if (given.isNotBlank()) it["given"] = given; if (suffix.isNotBlank()) it["suffix"] = suffix }

    private fun isInitials(piece: String): Boolean {
        val toks = piece.split(' ').filter { it.isNotEmpty() }
        if (toks.isEmpty()) return false
        if (toks.all { initialTok.matches(it) }) return true
        // undotted capitals alone ("JA") are initials only when short; "LI" in capitals would be a name
        return toks.size == 1 && capsTok.matches(toks[0]) && toks[0].length <= 2
    }

    /** One name written the ordinary way round: "Mary Jones", "Vincent van Gogh", "J. A. Smith", "Smith". */
    fun natural(piece: String): Person {
        val toks = piece.split(' ').filter { it.isNotEmpty() }
        if (toks.size <= 1) return Person(piece.trim())
        // A FAMILY NAME WRITTEN IN CAPITALS IS THE FAMILY NAME, WHEREVER IT STANDS: "MOREAU Inès", as French lists write a name, was Inès's
        // family "MOREAU" turned round (the ninth walk, 6). Four letters at least: "JA" and "LEE" in capitals may be initials.
        val caps = toks.takeWhile { capsName.matches(it) }
        if (caps.isNotEmpty() && caps.size < toks.size && toks.drop(caps.size).all { (it[0].isUpperCase() && it.any(Char::isLowerCase)) || initialTok.matches(it) })
            return Person(caps.joinToString(" ") { w -> buildString { for ((i, c) in w.withIndex()) append(if (i == 0 || w[i - 1] in "-'’") c else c.lowercaseChar()) } }, toks.drop(caps.size).joinToString(" "))
        var cut = toks.size - 1
        // the family name takes its particles with it, but always leaves one word for the given name
        while (cut > 1 && toks[cut - 1].lowercase() in PARTICLES) cut--
        if (cut == 1 && toks[0].lowercase() in PARTICLES) cut = 0
        return Person(toks.subList(cut, toks.size).joinToString(" "), toks.subList(0, cut).joinToString(" "))
    }

    /**
     * An author list as a reference list writes it, in any of the common orders: "Smith, J. A., Jones, B., & Brown,
     * C." (APA, Harvard), "Smith JA, Jones B" (Vancouver), "J. A. Smith, B. Jones, and C. Brown" (IEEE), "Smith,
     * John, and Mary Jones" (MLA, Chicago), "Smith, J.; Jones, B.". Returns the names and whether the list was cut
     * with "et al.".
     */
    fun parseList(text: String): Pair<List<Person>, Boolean> {
        var t = text.trim().trimEnd(',', ';', ':').trim()
        if (eastern(t)) { t = t.replace('；', ';').replace('、', ';').replace('・', ';').replace('&', ';').replace('＆', ';').replace('，', ',')
            // a comma is between names ("佐藤 花子, 鈴木 一郎"), or inside one ("森, 彩") where one side is a single sign or the names are parted otherwise
            val by = t.split(',').map { it.trim() }; if (by.size > 1 && ';' !in t && !(by.size == 2 && by.none { ' ' in it || '\u3000' in it } && by.any { it.length == 1 })) t = by.joinToString(";") }
        // "Kern, Bernd/Weber, Anna": German lists part whole names by a stroke
        else if ('/' in t && ';' !in t && t.none { it.isDigit() }) t = t.replace("/", "; ")
        var cut = false
        etAlEnd.find(t)?.let { cut = true; t = t.substring(0, it.range.first).trim() }
        t = editorMark.replace(t, "").trim().trimEnd(',', ';', ':').trim()
        if (t.isEmpty()) return emptyList<Person>() to cut
        if (eastern(t) && ';' !in t && ',' !in t && !orgWord.containsMatchIn(t)) return listOf(easternName(t)) to cut
        if (orgWord.containsMatchIn(t) && !Regex("\\b\\p{Lu}\\.").containsMatchIn(t)) return listOf(Person(t.trimEnd('.'), literal = true)) to cut
        // with semicolons each stretch is one whole name, so a comma inside it can only be "family, given"
        if (t.contains(';')) {
            return t.split(';').map { conj.replace(it, " ").trim() }.filter { it.isNotEmpty() }.map { one ->
                val at = one.indexOf(',')
                if (at > 0) Person(one.substring(0, at).trim(), one.substring(at + 1).trim().trimEnd(',')) else if (eastern(one)) easternName(one) else single(one)
            }.map(::tidy) to cut
        }
        val pieces = conj.replace(t, ", ").split(',').map { it.trim() }.filter { it.isNotEmpty() && !suffixTok.matches(it) }.toMutableList()
        // "Okafor JA, Berg H." — the full stop that ends a Vancouver list is not an initial's; "Okafor, Jane A." keeps its own
        if (pieces.isNotEmpty() && pieces.last().endsWith(".")) {
            val bare = pieces.last().dropLast(1)
            if (isVancouver(bare.split(' ')) && (pieces.size == 1 || isVancouver(pieces[0].split(' ')))) pieces[pieces.size - 1] = bare
        }
        val out = ArrayList<Person>()
        var i = 0
        while (i < pieces.size) {
            val p = pieces[i]
            val next = pieces.getOrNull(i + 1)
            val toks = p.split(' ').filter { it.isNotEmpty() }
            when {
                isInitials(p) -> {
                    // initials with no family before them: they can only belong to the name just read
                    if (out.isNotEmpty() && out.last().given.isEmpty()) out[out.size - 1] = out.last().copy(given = p)
                }
                isComplete(toks) -> out += single(p)
                next != null && isInitials(next) -> { out += Person(p, next); i++ }
                // the first name of a list is written family first in every style that uses a comma at all;
                // later ones only when the family is a single word ("Jones, Mary" but "Mary Jones")
                next != null && !isComplete(next.split(' ').filter { it.isNotEmpty() }) &&
                    (i == 0 || toks.count { it.lowercase() !in PARTICLES } == 1) -> { out += Person(p, next); i++ }
                else -> out += natural(p)
            }
            i++
        }
        return out.map(::tidy) to cut
    }

    private fun easternName(s: String): Person { val w = s.trim().trimEnd('.', '。').split(Regex("[\\s\u3000]+")).filter { it.isNotEmpty() }; return if (w.size == 2) Person(w[0], w[1]) else Person(s.trim().trimEnd('.', '。')) }

    /** The full stop that ended the list is not part of the last name; the one after an initial is. */
    private fun tidy(p: Person): Person {
        val g = p.given.trim()
        val last = g.substringAfterLast(' ')
        val given = if (last.length >= 4 && last.endsWith(".") && last.any { it.isLowerCase() }) g.dropLast(1) else g
        return p.copy(family = p.family.trim().trimEnd('.', ','), given = given)
    }

    private fun isVancouver(toks: List<String>): Boolean =
        toks.size >= 2 && capsTok.matches(toks.last()) && !initialTok.matches(toks.first()) && toks.first().any { it.isLowerCase() }

    /** A stretch that is a whole name by itself: "Smith JA" or "J. A. Smith". */
    private fun isComplete(toks: List<String>): Boolean {
        if (toks.size < 2) return false
        if (isVancouver(toks)) return true
        return initialTok.matches(toks.first())
    }

    private fun single(piece: String): Person {
        val toks = piece.split(' ').filter { it.isNotEmpty() }
        if (toks.size >= 2 && capsTok.matches(toks.last()) && toks.first().any { it.isLowerCase() }) {
            return Person(toks.dropLast(1).joinToString(" "), toks.last())
        }
        val lead = toks.takeWhile { initialTok.matches(it) }
        if (lead.isNotEmpty() && lead.size < toks.size) return Person(toks.drop(lead.size).joinToString(" "), lead.joinToString(" "))
        return natural(piece)
    }
}
