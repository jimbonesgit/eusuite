package org.mozilla.fenix.translations

/*
 * A SITE TRANSLATED ONCE STAYS TRANSLATED, on the phone (Jim, 2026-12-17): the rules, without Android or Firefox,
 * so they can be tested on a computer (android/tests/translate_site_test.sh). The same rules as the desktop's
 * desktop/layer/menu/EubrowserTranslateSites.sys.mjs, where they are written out. Change one, change the other.
 *
 * Two things differ, because this side of Firefox is told less:
 *  - it is not told whether a guess at the language was a sure one, so a page named as being in the language wanted
 *    is left alone;
 *  - it is not told which page a link came from, so that is kept per tab: what the last page of the tab (or of the
 *    tab it was opened from) was translated with. An address typed, or going back, is not a link.
 */

/** From one language to another, as BCP 47 tags. */
data class EuPair(val from: String, val to: String)

/** What is kept of a site. [misnamed]: the person translated it from a page that claimed to be in [to] already. */
data class EuKept(val from: String, val to: String, val misnamed: Boolean = false)

/** The language a page is in (null = not told), and whether it can be translated from. */
data class EuPage(val lang: String?, val known: Boolean)

private fun base(tag: String?) = tag.orEmpty().substringBefore('-').lowercase()

fun sameLanguage(a: String?, b: String?): Boolean = base(a).isNotEmpty() && base(a) == base(b)

/** What to translate a page from and to, or null to leave it. */
fun decide(kept: EuKept?, came: EuPair?, page: EuPage): EuPair? {
    val lang = page.lang.takeIf { page.known }
    if (kept != null) {
        if (lang != null && !sameLanguage(lang, kept.to)) return EuPair(lang, kept.to)
        if (!kept.misnamed && sameLanguage(page.lang, kept.to)) return null // already in the language wanted
        return if (sameLanguage(kept.from, kept.to)) null else EuPair(kept.from, kept.to)
    }
    return if (came != null && lang != null && sameLanguage(lang, came.from) && !sameLanguage(lang, came.to)) EuPair(lang, came.to) else null
}

/** What is known of every open tab and every kept site. All of it is called from one thread. */
class EuTranslateSites(private var saved: Map<String, EuKept>, private val save: (Map<String, EuKept>) -> Unit) {
    private class Tab {
        var site: String? = null
        var page: EuPage? = null          // the language of the document showing, once told
        var shown: EuPair? = null         // what the document showing is translated with
        var came: EuPair? = null          // the same of the page whose link led here
        var settled = false               // asked for already, by the person or by us
        var ending = false                // going back to its original
        var cut = false                   // the next document is not reached by a link
        var back = false                  // ... but by going back or forward
        val did = LinkedHashMap<String, EuPair>() // addresses shown in translation in this tab
    }

    private val tabs = java.util.concurrent.ConcurrentHashMap<String, Tab>() // [settled] is asked from any thread
    private val private = HashMap<String, EuKept?>() // in memory only; null: ended there

    private fun tab(id: String) = tabs.getOrPut(id) { Tab() }

    private fun kept(site: String?, isPrivate: Boolean): EuKept? = when {
        site == null -> null
        isPrivate && site in private -> private[site]
        else -> saved[site]
    }

    /** A tab opened from another one: its first page is reached by a link. */
    fun opened(id: String, parent: String?) { tab(id).came = parent?.let { tabs[it]?.shown } }

    /** The person gave the tab an address: what comes is not reached by a link. */
    fun addressed(id: String) { tab(id).cut = true }

    fun wentBack(id: String) { tab(id).run { cut = true; back = true } }

    /** The person pressed a link, or the page sent them on: undoes [addressed] left over from a load that came to nothing. */
    fun linked(id: String) { tabs[id]?.run { if (page != null) { cut = false; back = false } } }

    fun closed(ids: Collection<String>) { ids.forEach(tabs::remove) }

    /** A document that has told nothing yet. Told more than once of the same one; only the first after a told one is new. */
    fun fresh(id: String) {
        val t = tab(id)
        if (t.page == null && !t.settled) return
        t.came = if (t.cut) null else t.shown
        t.cut = false
        t.page = null; t.shown = null; t.settled = false; t.ending = false
    }

    /** The person asked for a translation themselves. */
    fun asked(id: String, site: String?, url: String, isPrivate: Boolean, pair: EuPair) {
        val t = tab(id)
        t.settled = true; t.ending = false; t.shown = pair
        if (site == null) return
        val now = EuKept(pair.from, pair.to, misnamed = t.page?.lang?.let { sameLanguage(it, pair.to) } ?: (kept(site, isPrivate)?.misnamed == true))
        if (isPrivate) private[site] = now else { saved = saved + (site to now); save(saved) }
        done(t, url, pair)
    }

    /** "Show original": ended for the site. */
    fun restored(id: String, site: String?, url: String, isPrivate: Boolean) {
        val t = tab(id)
        t.settled = true; t.ending = true; t.shown = null; t.did.remove(url)
        if (site == null) return
        if (isPrivate) private[site] = null else if (site in saved) { saved = saved - site; save(saved) }
    }

    /** Firefox says the page is being shown in translation, by whoever asked. */
    fun shown(id: String, url: String, pair: EuPair) {
        val t = tab(id)
        if (t.ending) return
        t.shown = pair; done(t, url, pair)
    }

    private fun done(t: Tab, url: String, pair: EuPair) {
        t.did.remove(url); t.did[url] = pair
        while (t.did.size > 100) t.did.remove(t.did.keys.first())
    }

    /** The page's language is told: what to translate it with, or null. Says it once for each document. */
    fun told(id: String, site: String?, url: String, isPrivate: Boolean, page: EuPage, never: (String) -> Boolean): EuPair? {
        val t = tab(id)
        t.site = site; t.page = page
        if (t.settled || site == null) return null
        val came = t.came ?: if (t.back) t.did[url] else null
        t.back = false
        val go = decide(kept(site, isPrivate), came, page)?.takeUnless { never(it.from) } ?: return null
        t.settled = true
        return go
    }

    /** The page is being translated by itself: not to be offered as well. */
    fun settled(id: String): Boolean = tabs[id]?.settled == true

    fun forgetAll() { tabs.clear(); private.clear(); saved = emptyMap(); save(saved) }

    /** The last private tab closed. */
    fun forgetPrivate() { private.clear() }
}
