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
    class Offer(val kind: Kind, val title: String, val sub: String = "", val uid: String? = null, val why: AppSites.Why? = null)

    /** What the screen is, of what the plan needs. */
    class Facts(val fresh: Boolean, val forms: Boolean, val framed: Boolean, val unproven: Boolean)

    /** At most this many logins of the place as lines; the rest are behind "Search eusafe". */
    const val MAX_LOGINS = 5
    const val MAX_SUGGESTED = 3

    const val UNLOCK = "Unlock eusafe"
    const val SEARCH = "Search eusafe"
    const val SUGGESTED = "suggested for this app"

    /** The fill wants a word with the person first: eusafe's sheet, never a line that fills by itself. */
    fun wantsSheet(f: Facts) = f.fresh || f.forms || f.framed || f.unproven

    fun sheetWords(f: Facts) = if (f.fresh) "eusafe: fill, or suggest a password" else "Fill with eusafe"

    /**
     * [open] false: locked, whatever else is given. [matching]: the place's own logins, best first.
     * [suggested]: for an app with none ([AppSites.suggest]).
     */
    fun offers(open: Boolean, f: Facts, matching: List<EntryHistory>, suggested: List<AppSites.Suggestion>): List<Offer> {
        if (!open) return listOf(Offer(Kind.UNLOCK, UNLOCK))
        if (wantsSheet(f)) return listOf(Offer(Kind.SHEET, sheetWords(f)))
        val out = ArrayList<Offer>()
        matching.take(MAX_LOGINS).forEach { h -> out += Offer(Kind.LOGIN, name(h), h.current.user, h.uid) }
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
    fun chipWords(o: Offer): Pair<String, String> =
        if (o.kind == Kind.SUGGESTED) "Suggested: ${o.title}" to o.sub.removeSuffix(SUGGESTED).removeSuffix(" · ") else o.title to o.sub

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
    fun whereWords(webDomain: String?, pkg: String, label: String?, unproven: Boolean, named: Boolean, claimed: String?, browser: Boolean = false): String {
        val host = webDomain?.let { com.eumeter.keys.core.Import.hostOf(it) }
        if (host != null && !unproven) return host
        val app = "the app \"${label?.takeIf { it.isNotBlank() } ?: "(no name)"}\" ($pkg)"
        if (!unproven) return app
        val says = claimed?.let { com.eumeter.keys.core.Import.hostOf(it) }
        // (a browser eusafe believes, and boxes at no address: a frame written by another page, or the browser's own screen)
        if (browser) return "a part of the browser " + app.removePrefix("the app ") + " that has no address"
        return (if (named) "a page in the browser " + app.removePrefix("the app ") else "a page inside $app") + (if (says != null) ", which says the page is $says" else "")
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
        claimed?.let { c -> com.eumeter.keys.core.Import.hostOf(c)?.let { if (Matching.schemeOf(c) == "http") "http://$it" else it } }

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



/** What the service remembers of one request: [FillStash]. */
class Asked(val form: Form, val inline: List<InlinePresentationSpec>, val app: AppSites.App?) {
    /** The lines Android was answered with, in their order: a line's intent says only its place here. */
    var offers: List<FillPlan.Offer> = emptyList()
}

object FillOffers {
    fun facts(form: Form) = FillPlan.Facts(form.fresh.isNotEmpty(), form.hasForms && form.passwords.isEmpty(), form.inside != null, form.unproven)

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
    fun exact(asked: Asked, h: EntryHistory): Boolean = FillPlan.unlockFills(h.current.urls, asked.form.webDomain)

    /** For an app with no login of its own: the logins of the site it plainly belongs to. Never in a browser. */
    fun suggested(context: Context, asked: Asked, vault: VaultState, order: (List<EntryHistory>) -> List<EntryHistory>): List<AppSites.Suggestion> {
        val form = asked.form; val app = asked.app
        if (app == null || form.webDomain != null || form.unproven || Browsers.named(form.packageName)) return emptyList()
        return AppSites.suggest(app, order(vault.logins), Apps.declined(context, app.pkg))
    }

    fun offers(context: Context, asked: Asked, vault: VaultState?, order: (List<EntryHistory>) -> List<EntryHistory>): List<FillPlan.Offer> {
        val f = facts(asked.form)
        if (vault == null) return FillPlan.offers(false, f, emptyList(), emptyList())
        val matching = matching(asked, vault)
        return FillPlan.offers(true, f, matching, if (matching.isEmpty()) suggested(context, asked, vault, order) else emptyList())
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
            val shown = row(context, o.title, o.sub)
            // (a login's chip says the account first, as it did: the name of the login under it)
            val words = if (o.kind == FillPlan.Kind.LOGIN) o.sub.ifBlank { o.title } to (if (o.sub.isBlank()) "" else o.title) else FillPlan.chipWords(o)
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
