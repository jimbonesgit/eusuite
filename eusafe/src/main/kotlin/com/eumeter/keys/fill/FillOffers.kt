package com.eumeter.keys.fill

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.service.autofill.Dataset
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.service.autofill.SaveInfo
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import android.widget.inline.InlinePresentationSpec
import com.eumeter.keys.R
import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.Matching
import com.eumeter.keys.core.VaultState

/**
 * WHAT EUSAFE OFFERS UNDER A BOX IN ANOTHER APP, as a plan on plain values (2026-12-23, docs/EUSAFE.md §14.39; unit-tested),
 * and [FillOffers], which turns the plan into what Android shows.
 *
 * Jim, on his phone, 2026-12-23: "the eusafe box is completely blank, i tap it and instead of a minimal unlock
 * fingerprint and then dropdown without leaving screen, it f***ing swings me into eusafe itself to select a login of
 * two ... i select one, and it takes me back to the website but f***ing nothings even filled in".
 *
 *  - LOCKED: one line, "Unlock eusafe". Nothing of the vault, not even whether it holds a login for the place.
 *  - OPEN: one line per login of the place (its name and the account), which the tap fills; for an app with no login
 *    of its own, the logins of the site it plainly belongs to, marked as suggestions ([AppSites]); and last,
 *    "Search eusafe".
 *  - Where a fill wants a word with the person first (a new password to suggest, a card or an identity, boxes in
 *    another site's frame, a browser eusafe does not know by its signature): one line that opens eusafe's sheet.
 */
object FillPlan {
    enum class Kind { UNLOCK, LOGIN, SUGGESTED, SHEET }

    /** One line. [title] and [sub] are what is shown: never a password. [uid]: the login, for [Kind.LOGIN] and [Kind.SUGGESTED]. */
    /** [note]: what the person must know before the tap, beside the account ([lineNote]): whose site the login is saved for when not this host's, and that the page is plain http. */
    class Offer(val kind: Kind, val title: String, val sub: String = "", val uid: String? = null, val why: AppSites.Why? = null, val note: String = "")

    /** What the screen is, of what the plan needs. [numbers]: the page is at a number address or this machine's own name ([numbers]). */
    class Facts(val fresh: Boolean, val forms: Boolean, val framed: Boolean, val unproven: Boolean, val numbers: Boolean = false)

    /** Said on the line, the card and the sheet of a page that is not https (2026-12-24, docs/EUSAFE.md §14.45: it was said nowhere). */
    const val PLAIN = "not secure (http)"

    /** The page is plain http: what is filled there can be read and changed on its way, and the page need not be the site's own. */
    fun plain(webDomain: String?): Boolean = webDomain != null && Matching.schemeOf(webDomain) == "http"

    /**
     * The page is at a NUMBER ADDRESS (127.0.0.1, 192.168.0.1, [::1]) or at this machine's own name (localhost).
     * Android tells eusafe a page's scheme and host and NEVER ITS PORT, and at such an address each port is another
     * program's page: on the phone itself, any app can serve one. So nothing is filled there by a line or by the
     * unlock: always eusafe's sheet, which says so and asks (2026-12-24, §14.45).
     */
    fun numbers(webDomain: String?): Boolean {
        val w = webDomain?.trim()?.lowercase() ?: return false
        val host = (com.eumeter.keys.core.Import.hostOf(w) ?: w.substringAfter("://").substringBefore('/')).removeSuffix(".")
        return host.isNotEmpty() && (host.all { it.isDigit() || it == '.' } || ':' in host || host.startsWith("[") || host == "localhost" || host.endsWith(".localhost"))
    }

    /**
     * Whether the tap on a login's line fills with no further question. An app's own screen: yes. A page: not at a
     * number address; on plain http only a login whose own saved line says http for exactly this host (it was saved
     * there, on http, by the person: [unlockFills]); on https, any login of the site (one saved for another host of
     * the site says so on its line, [lineNote]).
     */
    fun tapFills(urls: List<String>, webDomain: String?): Boolean = when {
        webDomain.isNullOrBlank() -> true
        numbers(webDomain) -> false
        plain(webDomain) -> unlockFills(urls, webDomain)
        else -> true
    }

    /** The hosts a login is saved for that make it this page's, when none of them is exactly this host; null when one is. */
    fun savedElsewhere(urls: List<String>, webDomain: String?): String? {
        val host = webDomain?.let { com.eumeter.keys.core.Import.hostOf(it) }?.lowercase()?.removePrefix("www.") ?: return null
        val hosts = urls.filter { !it.trim().startsWith(Matching.APP_SCHEME, true) && Matching.matchesUrl(it, webDomain, null) }
            .mapNotNull { com.eumeter.keys.core.Import.hostOf(it)?.lowercase()?.removePrefix("www.") }.distinct()
        return if (hosts.isEmpty() || host in hosts) null else hosts.joinToString { com.eumeter.keys.core.Shown.hostShown(it, 40) }
    }

    /** What a login's line says beside the account (2026-12-24, §14.45: a subdomain got its parent's login at one tap with nothing said). */
    fun lineNote(urls: List<String>, webDomain: String?): String =
        listOfNotNull(savedElsewhere(urls, webDomain)?.let { "saved for $it" }, PLAIN.takeIf { plain(webDomain) }).joinToString(" · ")

    /** The words under a line's name in the list under the box. */
    fun rowSub(o: Offer): String = listOf(o.sub, o.note).filter { it.isNotBlank() }.joinToString(" · ")

    /** At most this many logins of the place as lines; the rest are behind "Search eusafe". */
    const val MAX_LOGINS = 5
    const val MAX_SUGGESTED = 3

    const val UNLOCK = "Unlock eusafe"
    const val SEARCH = "Search eusafe"
    const val SUGGESTED = "suggested for this app"

    /** The fill wants a word with the person first: eusafe's sheet, never a line that fills by itself. */
    fun wantsSheet(f: Facts) = f.fresh || f.forms || f.framed || f.unproven || f.numbers

    /** (on a page eusafe cannot vouch for no password is made, [Unproven.keepSite]: the line does not promise one; seen on the emulator, 2026-12-24) */
    fun sheetWords(f: Facts) = if (f.fresh && !f.unproven) "eusafe: fill, or suggest a password" else "Fill with eusafe"

    /**
     * [open] false: locked, whatever else is given. [matching]: the place's own logins, best first.
     * [suggested]: for an app with none ([AppSites.suggest]).
     */
    fun offers(open: Boolean, f: Facts, matching: List<EntryHistory>, suggested: List<AppSites.Suggestion>, webDomain: String? = null): List<Offer> {
        // (locked: the one line, which names nothing of the vault; that the page is plain http is the page's own fact, and is said)
        if (!open) return listOf(Offer(Kind.UNLOCK, UNLOCK, note = if (plain(webDomain)) PLAIN else ""))
        if (wantsSheet(f)) return listOf(Offer(Kind.SHEET, sheetWords(f), note = if (plain(webDomain)) PLAIN else ""))
        val out = ArrayList<Offer>()
        // (a line fills at its tap: only a login that may go in with no question is one; the others are on the sheet, which asks)
        val (lines, asked) = matching.partition { tapFills(it.current.urls, webDomain) }
        lines.take(MAX_LOGINS).forEach { h -> out += Offer(Kind.LOGIN, name(h), h.current.user, h.uid, note = lineNote(h.current.urls, webDomain)) }
        if (asked.isNotEmpty()) out += Offer(Kind.SHEET, "Fill with eusafe", note = if (plain(webDomain)) PLAIN else "")
        if (matching.isEmpty()) suggested.take(MAX_SUGGESTED).forEach { s ->
            out += Offer(Kind.SUGGESTED, name(s.login), listOf(s.login.current.user, SUGGESTED).filter { it.isNotBlank() }.joinToString(" · "), s.login.uid, s.why)
        }
        out += Offer(Kind.SHEET, SEARCH)
        return out
    }

    /**
     * A line's words on a keyboard's strip, where a chip is cut short at its end: a suggestion says so FIRST, so the
     * word that it is only a suggestion is never the part that is cut away (seen on the emulator, 2026-12-23).
     */
    fun chipWords(o: Offer): Pair<String, String> = when {
        o.kind == Kind.SUGGESTED -> "Suggested: ${o.title}" to o.sub.removeSuffix(SUGGESTED).removeSuffix(" · ")
        // (a login's chip says the account first, the login's name under it; what must be known before the tap takes the name's place, where it is not cut away)
        o.kind == Kind.LOGIN -> o.sub.ifBlank { o.title } to o.note.ifBlank { if (o.sub.isBlank()) "" else o.title }
        else -> o.title to o.note.ifBlank { o.sub }
    }

    fun name(h: EntryHistory) = h.current.title.ifBlank { h.current.user.ifBlank { "(untitled)" } }

    /** After an unlock made for this fill: what the unlock itself may do. */
    enum class After { FILL_ONE, LIST, SHEET }

    /**
     * [unlockedHere]: the person unlocked eusafe just now, on the prompt this fill brought up. Only then may the one
     * login of the place go in without another tap: the unlock was the tap. An eusafe that was open already never
     * fills by itself: the lines are shown, and the tap on one fills.
     */
    /**
     * [exact]: that one login is saved for exactly this host, or is the app's own ([Matching.exact]). One saved for
     * the site's parent or for a subdomain of it is listed, and goes in at the tap on it: a page at
     * evil.example.com must not get example.com's login by the unlock alone (2026-12-24, docs/EUSAFE.md §14.41).
     */
    fun after(unlockedHere: Boolean, f: Facts, matching: Int, suggested: Int, exact: Boolean): After = when {
        wantsSheet(f) -> After.SHEET
        matching == 0 && suggested == 0 -> After.SHEET
        unlockedHere && matching == 1 && exact -> After.FILL_ONE
        else -> After.LIST
    }

    /**
     * Whether the unlock itself may put a login with these saved lines into the page [webDomain] (null: an app's own
     * screen, where the app's own login always may). Saved for exactly this host ([Matching.exact]), AND the page
     * is https or one of those lines itself says http for this host: a line with no scheme ("bank.example") is
     * listed on an http page and filled at the tap, never by the unlock (2026-12-24, docs/EUSAFE.md §14.44).
     */
    fun unlockFills(urls: List<String>, webDomain: String?): Boolean {
        val host = webDomain?.let { com.eumeter.keys.core.Import.hostOf(it) }?.lowercase()?.removePrefix("www.") ?: return webDomain.isNullOrBlank()
        val same = urls.filter { u -> com.eumeter.keys.core.Import.hostOf(u)?.lowercase()?.removePrefix("www.") == host && Matching.matchesUrl(u, webDomain, null) }
        if (same.isEmpty()) return false
        return when (Matching.schemeOf(webDomain)) { "https" -> true; "http" -> same.any { Matching.schemeOf(it) == "http" }; else -> false }
    }

    /**
     * What the unlock card and the sheet call the place. A page a browser eusafe believes shows: its host. An app:
     * "the app" with its name in quotes AND its id, because a name can be anything, a site's address too. A page
     * inside an app, or in a browser eusafe does not know: said as that, with the page only as what the app says.
     */
    // ---- WORDS SOMEONE ELSE CHOSE, ON THEIR ONE WAY TO A SCREEN (2026-12-24, docs/EUSAFE.md §14.46) ----
    // An app's name, the address an app says a page has, the page around a frame: whoever wrote them chose every
    // character. The screens (FillActivity) take them only from here, cleaned and cut ([Shown]); a test reads the
    // screens' source and fails on a raw one (ForeignWordsTest).

    /** The host an app SAYS a page is at, fit to show; null where it names none. */
    fun says(claimed: String?): String? = com.eumeter.keys.core.Shown.host(claimed)

    /** The page around a frame, fit to show; a page that is there but names no host is said to be so, never left out. */
    fun around(inside: String?): String? = inside?.let { com.eumeter.keys.core.Shown.host(it) ?: "a page eusafe cannot name" }

    /** An app's name as Android gives it, fit to show; null where it has none. */
    fun appName(label: String?): String? = com.eumeter.keys.core.Shown.name(label).takeIf { it.isNotBlank() }

    /** What was read from another app's box, on one line of a sheet (it is cleaned at the door, [FormParser.valuesOf]; here it loses its line breaks and its length). */
    fun typed(value: String?): String = com.eumeter.keys.core.Shown.name(value, 80)

    /** A place as a title names it: the page's host, else the app's id. */
    fun place(webDomain: String?, pkg: String?): String = com.eumeter.keys.core.Shown.hostShown(Matching.label(webDomain, pkg))

    /**
     * THE SITE, WHOLE, ON A LINE OF ITS OWN (2026-12-25, §14.47), as the app's id is ([idLine]): for a page a
     * believed browser shows at a host that is more than its site (a subdomain) or too long for a title. The
     * title above it names the site only ([title]); the line is never cut.
     */
    fun siteLine(webDomain: String?): String? {
        val host = com.eumeter.keys.core.Shown.page(webDomain) ?: return null
        val site = com.eumeter.keys.core.Shown.site(host)
        return if (host == site && host.length <= 28) null else "Site: $site"
    }

    /** A sheet's title, which is one line and cut at its end: for a believed browser's page it names the site alone, so the cut never takes it. */
    fun title(where: String, webDomain: String?, unproven: Boolean): String {
        val host = if (unproven) null else com.eumeter.keys.core.Shown.page(webDomain)
        return "Fill " + (if (host != null) com.eumeter.keys.core.Shown.site(host) else where)
    }

    fun whereWords(webDomain: String?, pkg: String, label: String?, unproven: Boolean, named: Boolean, claimed: String?, browser: Boolean = false): String {
        // (a page at a host that is no name of the web, "localhost", is still a page and never "the app": [Shown.page])
        val host = com.eumeter.keys.core.Shown.page(webDomain)?.let { com.eumeter.keys.core.Shown.hostShown(it) }
        if (host != null && !unproven) return if (plain(webDomain)) "$host, $PLAIN" else host
        // (the name is someone else's to choose: cleaned and cut by the one rule, [com.eumeter.keys.core.Shown]; the id is ALSO shown on a line of its own, [idLine])
        val app = "the app \"${com.eumeter.keys.core.Shown.name(label).ifBlank { "(no name)" }}\" ($pkg)"
        if (!unproven) return app
        val says = claimed?.let { com.eumeter.keys.core.Shown.host(it) }
        // (a browser eusafe believes, and boxes at no address: a frame written by another page, or the browser's own screen)
        if (browser) return "a part of the browser " + app.removePrefix("the app ") + " that has no address"
        return (if (named) "a page in the browser " + app.removePrefix("the app ") else "a page inside $app") + (if (says != null) ", which says the page is $says" else "")
    }

    /**
     * THE ASKING APP'S ID, ON A LINE OF ITS OWN (2026-12-24, docs/EUSAFE.md §14.45): the one thing on a card that the
     * app did not choose freely and Android vouches for. It used to stand at the end of a sentence that began with
     * the app's own name, on a text cut at three lines: a long name pushed it out of sight. Every card and sheet
     * that names an app shows this line apart, uncut. Null for a page a believed browser shows at an address: there
     * the host is the place, and the browser's id says nothing.
     */
    fun idLine(webDomain: String?, pkg: String, unproven: Boolean): String? =
        if (webDomain != null && !unproven) siteLine(webDomain) else if (pkg.isBlank()) null else "App id: $pkg"

    /** The page a seal vouches for ([FillSeal.place]: "w" and its address), or null: an app's own screen, or a page nobody vouches for. */
    fun sealedPage(site: String): String? = if (site.startsWith("w")) site.substring(1).ifEmpty { null } else null

    /**
     * What Android's own fingerprint prompt says under its title (2026-12-24, §14.45): the prompt comes up over the
     * card that names the place, so the place is said IN it. Short enough that the prompt shows it whole: the place
     * in a few words, then the id on its own line.
     */
    fun promptWords(webDomain: String?, pkg: String, label: String?, unproven: Boolean, claimed: String?): String {
        val host = com.eumeter.keys.core.Shown.page(webDomain)?.let { com.eumeter.keys.core.Shown.hostShown(it, 60) }
        if (host != null && !unproven) return "To fill " + (if (plain(webDomain)) "$host, $PLAIN" else host) + (siteLine(webDomain)?.let { "\n$it" } ?: "")
        val says = claimed?.let { com.eumeter.keys.core.Shown.host(it) }
        return "To fill " + (if (unproven) "a page in " else "") + "the app \"${com.eumeter.keys.core.Shown.name(label).ifBlank { "(no name)" }}\"" +
            (if (unproven) (if (says != null) ". It says the page is $says; eusafe cannot check that." else ". eusafe cannot tell whose page it is.") else ".") + "\nApp id: $pkg"
    }
}

/**
 * A PAGE THAT EUSAFE CANNOT VOUCH FOR (2026-12-24, docs/EUSAFE.md §14.41): a page shown inside an app that is no
 * browser (a link opened in a mail or chat app's own web view), or in a browser eusafe knows neither by its signing
 * certificate nor as part of the phone ([Browsers]). The app says which page it is; nothing proves it. Until this
 * date the first was matched by the app's id, so the app's own login went into whatever page the app showed, at the
 * unlock; and the second was one "place" for every site, logins saved and remembered under the browser's id.
 *
 * The rules, on plain values:
 *  - no line that fills and no fill at the unlock: always eusafe's sheet, which names the app and the page it claims;
 *  - nothing is matched, saved, held or remembered by the app's id;
 *  - [own], filled at the tap with no further question: only in an app (never a browser by name), only a login that
 *    remembers this very app by its signer AND carries a web address of the page it claims;
 *  - [claims]: the other logins saved for the page it claims, shown as that, each asked about before it goes in;
 *  - every other login, by the search, asked about likewise.
 */
object Unproven {
    private fun web(h: EntryHistory, claimed: String?): Boolean =
        claimed != null && h.current.urls.any { u -> !u.trim().startsWith(Matching.APP_SCHEME, true) && Matching.matchesUrl(u, claimed, null) }

    class Lists(val own: List<EntryHistory>, val claims: List<EntryHistory>, val others: List<EntryHistory>)

    fun lists(logins: List<EntryHistory>, claimed: String?, named: Boolean, app: AppSites.App?): Lists {
        // (2026-12-24, §14.44: by the line for this very page in this very app, [AppSites.pageLinked]; until then by the
        // app's own line and the same site, so the app's own login went unasked into any page of that site it showed)
        val own = if (named || app == null) emptyList() else logins.filter { web(it, claimed) && AppSites.pageLinked(it, app, claimed) }
        val claims = logins.filter { web(it, claimed) && it !in own }.sortedBy { if (Matching.exact(it.current, claimed)) 0 else 1 }
        return Lists(own, claims, logins.filter { it !in own && it !in claims })
    }

    /**
     * THE SITE A PASSWORD MAY BE MADE, HELD, KEPT OR UPDATED FOR (2026-12-24, docs/EUSAFE.md §14.45): the page's
     * address where a browser eusafe believes shows it, and NOTHING on a page eusafe cannot vouch for. It was the
     * page the app claimed: an app that named a real site got "Suggest a password" for that site, the password held
     * in the vault for it and handed to the app, and "Update" on the real login, which would then hold a password
     * the app knows. With no site and no app place ([AppSites.place] is null there too) eusafe-core holds and keeps
     * nothing ([com.eumeter.keys.core.Made.hold], [com.eumeter.keys.core.Made.mayUpdate]).
     */
    fun keepSite(unproven: Boolean, webDomain: String?): String? = if (unproven) null else webDomain

    /** What "Save" writes into ([into]; null: a new login), and the login that may be updated by the plain line under it ([instead]). */
    class SaveInto(val into: EntryHistory?, val instead: EntryHistory?)

    /**
     * [into]: the login the sign-in would go into by eusafe-core's rule; [there]: the person's login of exactly that
     * address and name. From a page eusafe cannot vouch for nothing that is there is written into by "Save"; one of
     * the person's own (never one shared with others) is offered as the second, plain choice.
     */
    fun saveInto(unproven: Boolean, into: EntryHistory?, there: EntryHistory?): SaveInto =
        if (unproven) SaveInto(null, there?.takeIf { it.share == null }) else SaveInto(into, null)

    /** What the app says the page is, as an address to offer beside the box (never put into it unasked); null where it names none. */
    fun offered(claimed: String?): String? =
        // (a host too long to show whole is not offered: the button would name less than it puts into the box)
        claimed?.let { c -> com.eumeter.keys.core.Import.hostOf(c)?.takeIf { it == com.eumeter.keys.core.Shown.host(c) }?.let { if (Matching.schemeOf(c) == "http") "http://$it" else it } }

    /**
     * The address a login typed into such a page is saved for: what the person confirmed or typed, as a site's
     * address ("https://host", or http where they wrote http). Null where it names no host: then nothing is saved,
     * and never the app's id in its place.
     */
    fun address(typed: String): String? {
        val t = typed.trim()
        if (t.isEmpty() || t.startsWith(Matching.APP_SCHEME, true) || t.any { it.isWhitespace() }) return null
        val host = com.eumeter.keys.core.Import.hostOf(t)?.takeIf { '.' in it } ?: return null
        return (if (Matching.schemeOf(t) == "http") "http" else "https") + "://" + host
    }
}



/**
 * Whose page an identity's or a card's boxes are in, said on the sheet where it is not a page a believed browser
 * vouches for (2026-12-24, docs/EUSAFE.md §14.45). Until this date such boxes in a page with no address were named
 * only by the app's id, as if the app's own screen asked. A pair: whether it is a warning, and the words; null
 * where there is nothing to say (a believed page, an app's own screen).
 */
object FormPlaceWords {
    fun of(believed: Boolean, claimed: String?, named: Boolean, nowhere: Boolean, browser: Boolean, label: String): Pair<Boolean, String>? {
        val app = "\"${label.ifBlank { "(no name)" }}\""
        return when {
            believed && !nowhere -> null
            nowhere && named -> true to "eusafe does not know the browser $app by its signature, and it does not say which page asks. eusafe cannot tell whose page this is."
            nowhere && (browser || believed) -> true to "These boxes are in a part of the browser $app that has no address: a frame that a page wrote itself, or the browser's own screen. eusafe cannot tell whose page this is."
            nowhere -> true to "These boxes are in a page shown inside the app $app, and the page has no address. eusafe cannot tell whose page this is: only the app is known, by its id."
            claimed != null && named -> true to "eusafe does not know the browser $app by its signature, so it cannot be sure which page asks. It says the page is $claimed."
            claimed != null -> true to "This is a page shown inside the app $app. The app says the page is $claimed; eusafe cannot check that."
            else -> null
        }
    }
}

/** What the service remembers of one request: [FillStash]. */
class Asked(val form: Form, val inline: List<InlinePresentationSpec>, val app: AppSites.App?) {
    /** The lines Android was answered with, in their order: a line's intent says only its place here. */
    var offers: List<FillPlan.Offer> = emptyList()
}

object FillOffers {
    fun facts(form: Form) = FillPlan.Facts(form.fresh.isNotEmpty(), form.hasForms && form.passwords.isEmpty(), form.inside != null, form.unproven,
        numbers = FillPlan.numbers(form.webDomain))

    /**
     * The place's own logins, the only ones a line may fill. A page in a browser eusafe believes: by the page
     * ([Matching]; never the browser's id). An app's own screen: the logins that remember this very app, its id AND
     * its signer ([AppSites.remembered]); the id alone matches nothing (2026-12-24: it did, also for a line written
     * by "Save" and by "Offer it here from now on"). A page eusafe cannot vouch for ([Unproven]): none.
     */
    fun matching(asked: Asked, vault: VaultState): List<EntryHistory> {
        val form = asked.form
        return when {
            form.unproven -> emptyList()
            form.webDomain != null -> Matching.split(vault, form.webDomain, null).first
            else -> asked.app?.let { AppSites.remembered(it, vault.logins) }.orEmpty()
        }
    }

    /** That login is the place's by an exact line: [FillPlan.after]. */
    fun exact(asked: Asked, h: EntryHistory): Boolean = FillPlan.unlockFills(h.current.urls, asked.form.webDomain) && FillPlan.tapFills(h.current.urls, asked.form.webDomain)

    /** For an app with no login of its own: the logins of the site it plainly belongs to. Never in a browser. */
    fun suggested(context: Context, asked: Asked, vault: VaultState, order: (List<EntryHistory>) -> List<EntryHistory>): List<AppSites.Suggestion> {
        val form = asked.form; val app = asked.app
        if (app == null || form.webDomain != null || form.unproven || Browsers.named(form.packageName)) return emptyList()
        return AppSites.suggest(app, order(vault.logins), Apps.declined(context, app.pkg))
    }

    fun offers(context: Context, asked: Asked, vault: VaultState?, order: (List<EntryHistory>) -> List<EntryHistory>): List<FillPlan.Offer> {
        val f = facts(asked.form)
        if (vault == null) return FillPlan.offers(false, f, emptyList(), emptyList(), asked.form.webDomain)
        val matching = matching(asked, vault)
        return FillPlan.offers(true, f, matching, if (matching.isEmpty()) suggested(context, asked, vault, order) else emptyList(), asked.form.webDomain)
    }

    /** The line as the dropdown under the box shows it: the name, the account under it, "eusafe" at its end. Colours of eusafe's own, light and dark (res/values, values-night). */
    fun row(context: Context, title: String, sub: String): RemoteViews = RemoteViews(context.packageName, R.layout.fill_item).apply {
        setTextViewText(R.id.fill_text, title)
        setTextViewText(R.id.fill_sub, sub)
        setViewVisibility(R.id.fill_sub, if (sub.isBlank()) android.view.View.GONE else android.view.View.VISIBLE)
    }

    /** The same line for a keyboard's strip (Android 11+), in the shape the keyboard asked for; null where it asked for one eusafe cannot draw. */
    @android.annotation.SuppressLint("RestrictedApi")
    fun chip(context: Context, spec: InlinePresentationSpec?, title: String, sub: String): InlinePresentation? {
        if (spec == null) return null
        return runCatching {
            if (androidx.autofill.inline.UiVersions.INLINE_UI_VERSION_1 !in androidx.autofill.inline.UiVersions.getVersions(spec.style)) return null
            // (what a long press on the chip does: nothing; the intent names nobody)
            val nothing = PendingIntent.getBroadcast(context, 0, Intent("com.eumeter.keys.fill.NOTHING").setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)
            val b = androidx.autofill.inline.v1.InlineSuggestionUi.newContentBuilder(nothing)
                .setContentDescription(listOf("eusafe", title, sub).filter { it.isNotBlank() }.joinToString(", "))
                .setTitle(title)
                .setSubtitle(if (sub.isBlank()) "eusafe" else sub)
            // (eusafe's own mark at the chip's start, in its own colours: whose suggestion it is, as other password managers show)
            runCatching {
                b.setStartIcon(android.graphics.drawable.Icon.createWithResource(context, R.mipmap.ic_launcher).setTintBlendMode(android.graphics.BlendMode.DST))
            }
            InlinePresentation(b.build().slice, spec, false)
        }.getOrNull()
    }

    private fun sender(context: Context, form: Form, token: Int, index: Int, mode: String): android.content.IntentSender {
        // THE INTENT CARRIES TWO NUMBERS, AND WHO ASKED UNDER EUSAFE'S SEAL (docs/EUSAFE.md §14.12, §14.39): the app that
        // is being filled hands this intent on and may add to it, so the sheet reads nothing from it but what was set
        // and sealed here ([FillSeal]). Nothing of the vault is in it.
        val intent = Intent(context, FillActivity::class.java)
            .putExtra(FillActivity.EXTRA_MODE, mode)
            .putExtra(FillActivity.EXTRA_FILL_TOKEN, token)
            .putExtra(FillActivity.EXTRA_OFFER, index)
        FillSeal.put(context, intent, token, index, mode, form)
        // MUTABLE: the system adds the screen's structure to this intent when it fires.
        return PendingIntent.getActivity(context, token * 16 + index, intent, PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender
    }

    /** The values of one login into the place's boxes: what [FillActivity] answers at the tap, never what a line under the box holds. */
    fun filled(context: Context, form: Form, h: EntryHistory, spec: InlinePresentationSpec? = null): Dataset {
        val e = h.current
        val shown = row(context, FillPlan.name(h), e.user)
        val chip = chip(context, spec, e.user.ifBlank { FillPlan.name(h) }, if (e.user.isBlank()) "" else FillPlan.name(h))
        val b = Dataset.Builder()
        fun put(id: AutofillId, v: String) {
            @Suppress("DEPRECATION") if (chip != null) b.setValue(id, AutofillValue.forText(v), shown, chip) else b.setValue(id, AutofillValue.forText(v), shown)
        }
        form.usernames.forEach { put(it, e.user) }
        form.passwords.forEach { put(it, e.password) }
        return b.build()
    }

    /**
     * What Android is answered: one dataset per line of [offers]. NO LINE HOLDS A VALUE (2026-12-24, §14.44; a
     * login's used to hold its password, and Android keeps what it was answered past eusafe's lock): every line's tap
     * comes to [FillActivity], which fills a login at once while the vault is open and asks for the unlock otherwise.
     * [vault] is not read any more; it stays in the signature for the callers.
     */
    fun response(context: Context, asked: Asked, token: Int, offers: List<FillPlan.Offer>, vault: VaultState?): FillResponse? {
        val form = asked.form
        val ids = form.allIds
        if (ids.isEmpty()) return null
        val response = FillResponse.Builder()
        var any = false
        offers.forEachIndexed { i, o ->
            val spec = asked.inline.getOrNull(i) ?: asked.inline.lastOrNull()
            if (o.kind == FillPlan.Kind.LOGIN && form.usernames.isEmpty() && form.passwords.isEmpty()) return@forEachIndexed
            val shown = row(context, o.title, FillPlan.rowSub(o))
            val words = FillPlan.chipWords(o)
            val chip = chip(context, spec, words.first, words.second)
            val b = Dataset.Builder()
            // (no value: the tap opens eusafe over the app, and what comes back is filled)
            ids.forEach { id -> @Suppress("DEPRECATION") if (chip != null) b.setValue(id, null, shown, chip) else b.setValue(id, null, shown) }
            b.setAuthentication(sender(context, form, token, i, when (o.kind) {
                FillPlan.Kind.UNLOCK -> FillActivity.MODE_UNLOCK
                FillPlan.Kind.LOGIN -> FillActivity.MODE_LOGIN
                FillPlan.Kind.SUGGESTED -> FillActivity.MODE_SUGGESTED
                else -> FillActivity.MODE_FILL
            }))
            response.addDataset(b.build()); any = true
        }
        if (!any) return null
        save(form)?.let { response.setSaveInfo(it) }
        return response.build()
    }

    /** When Android asks "Save to eusafe?": a typed password; else a typed card's number or an address's first line. */
    private fun save(form: Form): SaveInfo? {
        if (form.passwords.isNotEmpty()) {
            val type = SaveInfo.SAVE_DATA_TYPE_PASSWORD or (if (form.usernames.isNotEmpty()) SaveInfo.SAVE_DATA_TYPE_USERNAME else 0)
            return SaveInfo.Builder(type, form.passwords.toTypedArray<AutofillId>())
                .apply { if (form.usernames.isNotEmpty()) setOptionalIds(form.usernames.toTypedArray()) }
                .build()
        }
        if (!form.hasForms) return null
        // Android asks only when the box named here was filled in by the person: the card's number, or the address's
        // first line (its postcode where there is no such box). Everything else comes along if typed.
        val number = form.card.filter { it.name == "cc-number" }.map { it.id }
        val street = listOf("street-address", "address-line1", "address-streetname", "postal-code").firstNotNullOfOrNull { n -> form.identity.firstOrNull { it.name == n }?.id }
        val (type, needed) = when {
            number.isNotEmpty() -> SaveInfo.SAVE_DATA_TYPE_CREDIT_CARD to listOf(number.first())
            street != null -> SaveInfo.SAVE_DATA_TYPE_ADDRESS to listOf(street)
            else -> return null
        }
        val rest = (form.card + form.identity).map { it.id }.filter { it !in needed }
        return SaveInfo.Builder(type, needed.toTypedArray<AutofillId>())
            .apply { if (rest.isNotEmpty()) setOptionalIds(rest.toTypedArray()) }
            .build()
    }
}

/**
 * WHO ASKED, SEALED INTO A LINE'S INTENT (2026-12-23, docs/EUSAFE.md §14.39). The app id and the page's address the
 * line was made for, and when, ride in the intent beside its two numbers, with a keyed hash over all of them; the key is made
 * on this phone and kept in eusafe's own files. [FillActivity] believes a kept request ([FillStash]), or a screen
 * Android hands it with the tap, only where it is about that app and that address. What it guards: a number that
 * means another app's request after eusafe's process was ended and started again, and a screen forged by the app
 * that holds the intent. The plain parts ([text], [mac]) are tested.
 */
object FillSeal {
    const val EXTRA_PKG = "eulock.pkg"
    const val EXTRA_SITE = "eulock.site"
    const val EXTRA_SEAL = "eulock.seal"
    const val EXTRA_AT = "eulock.at"
    const val EXTRA_BOOT = "eulock.boot"
    /** A line counts for ten minutes, as a kept request does ([FillStash]): an app that keeps the intent cannot use it later. */
    const val LIVES_MS = 10 * 60_000L

    /**
     * The place a screen is, as one text: a page a believed browser shows ("w" and its address), a page an app only
     * claims ("c" and the claim), a page with no address or a browser known only by name ("u"), or an app's own
     * screen (""). No two of these are ever the same place.
     */
    fun place(form: Form): String = form.webDomain?.let { "w$it" } ?: form.claimed?.let { "c$it" } ?: if (form.unproven) "u" else ""

    class Who(val pkg: String, val site: String) {
        fun isFor(form: Form) = form.packageName == pkg && place(form) == site
    }

    /** Every part with its length before it: no two different sets of parts make one text. */
    fun text(token: Int, index: Int, mode: String, pkg: String, site: String, at: Long, boot: Int): String =
        listOf(token.toString(), index.toString(), mode, pkg, site, at.toString(), boot.toString()).joinToString("") { "${it.length}:$it" }

    /**
     * Made at [at], read at [now], both on the clock that only goes forward since the phone started and that no
     * setting moves (time asleep included); [boot] and [bootNow]: which start of the phone that was. Not older than
     * [LIVES_MS], not from ahead, and never from another start of the phone (where the clock began again).
     * Until 2026-12-24 it was the settable clock: set back, a kept line lived on.
     */
    fun fresh(at: Long, now: Long, boot: Int, bootNow: Int) = boot == bootNow && at <= now && now - at <= LIVES_MS

    fun mac(key: ByteArray, text: String): ByteArray =
        javax.crypto.Mac.getInstance("HmacSHA256").apply { init(javax.crypto.spec.SecretKeySpec(key, "HmacSHA256")) }.doFinal(text.toByteArray())

    private fun key(context: Context): ByteArray {
        val prefs = context.getSharedPreferences("fill_seal", Context.MODE_PRIVATE)
        prefs.getString("key", null)?.let { k -> runCatching { android.util.Base64.decode(k, android.util.Base64.NO_WRAP) }.getOrNull()?.takeIf { it.size == 32 }?.let { return it } }
        val made = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        prefs.edit().putString("key", android.util.Base64.encodeToString(made, android.util.Base64.NO_WRAP)).commit()
        return made
    }

    /** How many times this phone has started (Android counts); where it does not say, 0 every time, and the clock alone decides. */
    private fun boot(context: Context): Int = runCatching { android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT) }.getOrDefault(0)

    fun put(context: Context, intent: Intent, token: Int, index: Int, mode: String, form: Form) {
        val site = place(form); val at = android.os.SystemClock.elapsedRealtime(); val boot = boot(context)
        intent.putExtra(EXTRA_PKG, form.packageName).putExtra(EXTRA_SITE, site).putExtra(EXTRA_AT, at).putExtra(EXTRA_BOOT, boot)
            .putExtra(EXTRA_SEAL, mac(key(context), text(token, index, mode, form.packageName, site, at, boot)))
    }

    /** Who the line was made for; null where the seal is not eusafe's over exactly what the intent says, or the line is past its time. */
    fun read(context: Context, intent: Intent): Who? {
        val pkg = intent.getStringExtra(EXTRA_PKG) ?: return null
        val site = intent.getStringExtra(EXTRA_SITE) ?: return null
        val seal = intent.getByteArrayExtra(EXTRA_SEAL) ?: return null
        val at = intent.getLongExtra(EXTRA_AT, -1); val boot = intent.getIntExtra(EXTRA_BOOT, -1)
        val want = mac(key(context), text(intent.getIntExtra(FillActivity.EXTRA_FILL_TOKEN, -1), intent.getIntExtra(FillActivity.EXTRA_OFFER, -1),
            intent.getStringExtra(FillActivity.EXTRA_MODE).orEmpty(), pkg, site, at, boot))
        return if (java.security.MessageDigest.isEqual(want, seal) && fresh(at, android.os.SystemClock.elapsedRealtime(), boot, boot(context))) Who(pkg, site) else null
    }
}

/**
 * WHEN THE FILL PROMPT COMING UP COUNTS AS "IN SIGHT" (2026-12-24, docs/EUSAFE.md §14.44), on plain values. The app
 * being filled holds the lines' intents and can bring the prompt up whenever it likes. A vault that is open already
 * when it comes keeps counting the absence it is in; only a prompt that finds the vault locked, where the person
 * then unlocks, begins a time in sight.
 */
object FillSight {
    fun endsAbsence(openAlready: Boolean): Boolean = !openAlready
}
