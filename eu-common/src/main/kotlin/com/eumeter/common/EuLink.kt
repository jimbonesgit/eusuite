package com.eumeter.common

/**
 * THE FAMILY LINK (docs/INTEGRATION.md §3.1): one way to name a thing in any
 * family app, so it can sit on eumeter's grid, in a note, on a reminder, or
 * be handed from one app to another.
 *
 *     eu://<app>/<kind>/<id>?label=<what a person reads>&<more>=<…>
 *
 *  - `app` is the family name (`eumessages`, `eumaps`, …: [EuApps]).
 *  - `kind` is the app's own word for the thing (`thread`, `place`, `folder`).
 *  - `id` is the app's own stable id for it; opaque to everyone else.
 *  - `label` travels with the link so a device WITHOUT the app can still show
 *    what it was ("Anna — eumessages"), ghosted, never a bare code.
 *
 * Unopinionated on purpose (Jim, 2026-11-16: "seems reasonable for link
 * form, not opinionated"): an app decides its own kinds and ids; the link
 * only carries them. Parsing never throws; anything that isn't a family link
 * is null.
 */
data class EuLink(
    val app: String,
    val kind: String,
    val id: String = "",
    val label: String? = null,
    val params: Map<String, String> = emptyMap(),
) {
    /** The link as text. */
    fun format(): String = buildString {
        append(SCHEME).append("://").append(app.lowercase()).append('/').append(enc(kind))
        if (id.isNotEmpty()) append('/').append(enc(id))
        val q = buildList {
            label?.takeIf { it.isNotBlank() }?.let { add("label=" + enc(it)) }
            params.forEach { (k, v) -> if (k != "label") add(enc(k) + "=" + enc(v)) }
        }
        if (q.isNotEmpty()) append('?').append(q.joinToString("&"))
    }

    override fun toString(): String = format()

    /** The family app this link opens in, or null for a name the family doesn't have. */
    val target: EuApps.App? get() = EuApps.byName(app)

    /** What to show for it: its label, else "<kind> in <app>". */
    fun title(): String = label?.takeIf { it.isNotBlank() } ?: "$kind in $app"

    companion object {
        const val SCHEME = "eu"

        /** True when [text] starts like a family link (cheap; no parse). */
        fun looksLike(text: String?): Boolean = text != null && text.startsWith("$SCHEME://", ignoreCase = true)

        /** Parses [text]; null when it is not a well-formed family link. */
        fun parse(text: String?): EuLink? {
            if (!looksLike(text)) return null
            val rest = text!!.substring(SCHEME.length + 3)
            val pathPart = rest.substringBefore('?').substringBefore('#')
            val query = rest.substringAfter('?', "").substringBefore('#')
            val segs = pathPart.split('/')
            // a link written before an app was renamed (eu://euclock/…) names the app as it is called now
            val app = segs.getOrNull(0)?.lowercase()?.takeIf { it.isNotBlank() && it.all { c -> c.isLetterOrDigit() || c == '-' } }?.let(EuApps::current) ?: return null
            val kind = segs.getOrNull(1)?.let(::dec)?.takeIf { it.isNotBlank() } ?: return null
            // An id may hold slashes of its own (a path inside a folder): everything after the kind.
            val id = if (segs.size > 2) segs.drop(2).joinToString("/") { dec(it) } else ""
            val params = LinkedHashMap<String, String>()
            if (query.isNotEmpty()) for (pair in query.split('&')) {
                if (pair.isEmpty()) continue
                val k = dec(pair.substringBefore('='))
                val v = dec(pair.substringAfter('=', ""))
                if (k.isNotEmpty()) params[k] = v
            }
            val label = params.remove("label")
            return EuLink(app, kind, id, label, params)
        }

        /** Percent-encodes everything outside the unreserved set (RFC 3986), as UTF-8. */
        fun enc(s: String): String = buildString {
            for (b in s.toByteArray(Charsets.UTF_8)) {
                val c = b.toInt() and 0xff
                if ((c in 'a'.code..'z'.code) || (c in 'A'.code..'Z'.code) || (c in '0'.code..'9'.code) ||
                    c == '-'.code || c == '.'.code || c == '_'.code || c == '~'.code
                ) append(c.toChar())
                else { append('%'); append(HEX[c shr 4]); append(HEX[c and 15]) }
            }
        }

        /** Undoes [enc]; a stray '%' is kept as it is; '+' stays '+'. */
        fun dec(s: String): String {
            if ('%' !in s) return s
            val out = java.io.ByteArrayOutputStream()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '%' && i + 2 < s.length &&
                    s[i + 1].digitToIntOrNull(16) != null && s[i + 2].digitToIntOrNull(16) != null
                ) {
                    out.write(s.substring(i + 1, i + 3).toInt(16)); i += 3
                } else {
                    out.write(c.toString().toByteArray(Charsets.UTF_8)); i++
                }
            }
            return out.toString(Charsets.UTF_8.name())
        }

        private const val HEX = "0123456789ABCDEF"
    }
}
