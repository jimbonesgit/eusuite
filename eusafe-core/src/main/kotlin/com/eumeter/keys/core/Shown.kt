package com.eumeter.keys.core

/**
 * A NAME SOMEONE ELSE CHOSE, MADE FIT TO SHOW (2026-12-24, docs/EUSAFE.md §14.45): an app's name as Android gives it,
 * a page's host as an app says it. Whoever chose it chose every character, so a name with line breaks, a few
 * hundred letters or marks that turn the reading order could push the one true thing on a card (the app's id)
 * out of sight, or write a line that reads as eusafe's own. Until this date the fill showed an app's name as it
 * came; only the passkey sheet cleaned it.
 *
 * One rule, used wherever a foreign name is shown:
 *  - no control characters, no line or paragraph breaks, no marks that only steer the text (the "format" class:
 *    right-to-left overrides, zero-width joiners) and no characters with no meaning assigned;
 *  - every run of spaces of any kind is one plain space;
 *  - a double quote of any kind becomes a single one, so the name can never close the quotes eusafe puts around it;
 *  - at most [MAX] characters, the cut said with "…".
 *
 * What comes out is still only a name: the words beside it say so, and the id it stands beside is always on a
 * line of its own.
 */
object Shown {
    const val MAX = 40
    /** A host is shown whole up to this many characters (the longest a host name can be is 253; none a person reads is near it). */
    const val HOST = 80

    /** The host of an address someone else wrote, fit to show; null where it names no host ([Import.hostOf]). */
    fun host(address: String?): String? = address?.let { Import.hostOf(it) }?.let { hostShown(it) }?.takeIf { it.isNotEmpty() }

    /**
     * THE HOST A PAGE IS AT, FOR SHOWING ONLY (2026-12-26, docs/EUSAFE.md §14.54): [Import.hostOf], and where that has none
     * because the host is no name of the web ("localhost", "router", an address in brackets), that host. Such a page
     * was named as if it were the browser's own screen, `the app "(no name)"`. NEVER USED TO MATCH: no login is
     * offered or saved for one. Null: the address names no host at all.
     */
    fun page(address: String?): String? {
        val a = address?.trim()?.lowercase() ?: return null
        Import.hostOf(a)?.let { return it }
        val rest = if (a.startsWith("https://") || a.startsWith("http://")) a.substringAfter("://") else if ("://" in a) return null else a
        // ("about:blank", "data:…": no page's host; a bare name may have a port)
        if (rest === a && ':' in a && !a.startsWith("[") && a.substringAfter(':').substringBefore('/').let { p -> p.isEmpty() || !p.all { it in '0'..'9' } }) return null
        val host = rest.substringBefore('/').substringBefore('\\').substringBefore('?').substringBefore('#').substringAfterLast('@').let { h ->
            if (h.startsWith("[")) h.substringBefore(']', "").let { if (it.isEmpty()) "" else "$it]" } else h.substringBefore(':') }.removeSuffix(".")
        val ok = if (host.startsWith("[")) host.length in 4..60 && host.substring(1, host.length - 1).all { it in '0'..'9' || it in 'a'..'f' || it == ':' || it == '.' }
            else host.length in 1..63 && host.all { it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' }
        return host.takeIf { ok }
    }

    /**
     * THE SITE OF A HOST: its registrable domain (the public suffix and one label more), which is the part its
     * owner had to register and nobody else can write; the host itself for a number address, a single name or a
     * public suffix. Never cut, wherever it is shown.
     */
    fun site(host: String): String {
        val h = host.trim().lowercase().removeSuffix(".")
        if (h.isEmpty() || ':' in h || h.all { it.isDigit() || it == '.' }) return h
        // (a host the suffix list will not judge, "_" or another script in a label, has a site all the same: by its labels)
        return Psl.registrable(h) ?: (if (Psl.isName(h)) null else Psl.siteByLabels(h)) ?: h
    }

    /**
     * A HOST IS NEVER CUT FROM ITS END (2026-12-25, docs/EUSAFE.md §14.47). The end is where the site is: of
     * "accounts.tidebank.example.sign-in.secure.aaaa.evil.example" the owner is evil.example, and everything
     * before it is the owner's to write. Until this date a long host was cut like a name, keeping its beginning:
     * eusafe's own sheets named a page by the part its attacker chose. Now what is cut is the labels BEFORE the
     * site ([site]), marked "…", and the site stands whole whatever [max] is.
     */
    fun hostShown(host: String, max: Int = HOST): String {
        val h = name(host, 300)
        if (h.codePointCount(0, h.length) <= max) return h
        val site = site(h)
        // (the site itself, however long, stands whole)
        if (site.length >= h.length) return h
        // (a site that is not this text's own end, as letters of two cases can make it: the END is kept, never the beginning)
        if (!h.endsWith(".$site")) return "\u2026" + h.substring(h.offsetByCodePoints(h.length, -minOf(max - 1, h.codePointCount(0, h.length))))
        val front = h.removeSuffix(".$site")
        val room = max - site.length - 2
        return (if (room > 0) front.substring(0, front.offsetByCodePoints(0, minOf(room, front.codePointCount(0, front.length)))) else "") + "…." + site
    }

    private const val QUOTES = "\"\u201c\u201d\u201e\u201f\u00ab\u00bb\u2033\u2036\uff02"

    /**
     * ANOTHER'S WORDS AS THEY ARE KEPT (2026-12-25, docs/EUSAFE.md §14.47): a passkey's account as a site names it, a
     * name in an authenticator's file, what was typed into another app's form. Read by CODE POINT, as [name] is:
     * the rule before this looked at each half of a pair, and a half is of no class, so the invisible "tag"
     * characters (U+E0000 to U+E007F) and a lone half passed, and a cut by length could leave half a character.
     * What goes: control characters, marks that only steer the text (the "format" class), a half without its
     * other half, and line or paragraph separators; with [lines], a line feed stays (an address has lines) and
     * a carriage return goes. What stays, unlike [name]: quotes, the spaces as written, every character with a
     * meaning or none yet (a newer emoji), the whole of it up to [max] in stored length, a pair never cut in two.
     * Also gone: what draws nothing without being of those classes ([unseen]). The ends are trimmed.
     * NEVER FOR A PASSWORD: a secret is kept as it was typed.
     */
    fun kept(raw: String?, max: Int, lines: Boolean = false): String {
        val out = StringBuilder()
        val text = raw.orEmpty()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i); i += Character.charCount(cp)
            val type = Character.getType(cp)
            val keep = (cp == '\n'.code && lines) || !(type == Character.CONTROL.toInt() || type == Character.FORMAT.toInt() ||
                type == Character.SURROGATE.toInt() || type == Character.LINE_SEPARATOR.toInt() || type == Character.PARAGRAPH_SEPARATOR.toInt() || unseen(cp))
            if (!keep) continue
            // (the length is the stored one, in halves, as every limit beside this one counts; a pair is never cut in two)
            if (out.length + Character.charCount(cp) > max) break
            out.appendCodePoint(cp)
        }
        return out.toString().trim()
    }

    /**
     * Characters that draw nothing and are of no class [kept] or [name] drops by its class: the ones Unicode itself
     * says to ignore when drawing that are not of the "format" class. The whole block of the tag characters and
     * what is not yet given a meaning beside them (U+E0000 to U+E0FFF: only some are assigned, and the rest are
     * as invisible), the fillers that are letters by class (Hangul's, U+115F, U+1160, U+3164, U+FFA0), the joiner
     * that is a mark (U+034F), the Khmer and Mongolian ones, and the few unassigned places among the steering marks.
     * A variation selector stays: it is part of the character before it (an emoji's colour form).
     */
    internal fun unseen(cp: Int): Boolean = cp in 0xE0000..0xE0FFF || cp == 0x034F || cp == 0x115F || cp == 0x1160 || cp == 0x17B4 || cp == 0x17B5 ||
        cp in 0x180B..0x180F || cp == 0x2065 || cp == 0x3164 || cp == 0xFFA0 || cp in 0xFFF0..0xFFF8

    fun name(raw: String?, max: Int = MAX): String {
        val out = StringBuilder()
        var gap = false
        var i = 0
        val text = raw.orEmpty()
        while (i < text.length) {
            val cp = text.codePointAt(i); i += Character.charCount(cp)
            val type = Character.getType(cp)
            when {
                Character.isWhitespace(cp) || Character.isSpaceChar(cp) || cp == 0x85 -> gap = true
                type == Character.CONTROL.toInt() || type == Character.FORMAT.toInt() || type == Character.UNASSIGNED.toInt() ||
                    type == Character.SURROGATE.toInt() || type == Character.PRIVATE_USE.toInt() || unseen(cp) -> Unit
                else -> {
                    if (gap && out.isNotEmpty()) out.append(' ')
                    gap = false
                    if (cp < 0x10000 && cp.toChar() in QUOTES) out.append('\'') else out.appendCodePoint(cp)
                }
            }
        }
        val s = out.toString()
        if (s.codePointCount(0, s.length) <= max) return s
        return s.substring(0, s.offsetByCodePoints(0, max - 1)).trimEnd() + "…"
    }
}
