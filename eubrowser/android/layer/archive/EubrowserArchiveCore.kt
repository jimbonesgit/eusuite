package org.mozilla.fenix.components.menu.compose

/*
 * "Find an archived version" (Jim, 2026-12-27): the address of the Internet Archive's Wayback Machine for the
 * newest copy it keeps of a page. The rule alone, with no Android in it (android/tests/archive_test.sh; the
 * desktop's is desktop/layer/menu/EubrowserArchive.sys.mjs, and the two say the same).
 *
 * https://web.archive.org/web/2/<the page's address>: a date that begins "2" is completed by the Wayback Machine
 * to the latest one it has; its own bar there goes further back. Only http and https pages have one. A name and
 * password written in an address are never sent along. Nothing is asked of that service to make this address.
 */
object EubrowserArchive {
    const val WAYBACK = "https://web.archive.org"
    const val LABEL = "Find an archived version"
    private val web = Regex("^(https?)://([^/?#]*)(.*)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    /** The archive's address for a page's address; null for anything that is not an http(s) page. */
    fun address(url: String?): String? {
        val u = url?.trim() ?: return null
        if (u.length > 8192 || u.any { it <= ' ' }) return null
        val m = web.matchEntire(u) ?: return null
        val host = m.groupValues[2].substringAfterLast('@')
        if (host.isEmpty() || host.startsWith(":")) return null
        return WAYBACK + "/web/2/" + m.groupValues[1].lowercase() + "://" + host + m.groupValues[3]
    }
}
