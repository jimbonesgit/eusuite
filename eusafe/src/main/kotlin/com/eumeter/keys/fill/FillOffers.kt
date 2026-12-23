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
    fun after(unlockedHere: Boolean, f: Facts, matching: Int, suggested: Int): After = when {
        wantsSheet(f) -> After.SHEET
        matching == 0 && suggested == 0 -> After.SHEET
        unlockedHere && matching == 1 -> After.FILL_ONE
        else -> After.LIST
    }
}

/** What the service remembers of one request: [FillStash]. */
class Asked(val form: Form, val inline: List<InlinePresentationSpec>, val app: AppSites.App?) {
    /** The lines Android was answered with, in their order: a line's intent says only its place here. */
    var offers: List<FillPlan.Offer> = emptyList()
}

object FillOffers {
    fun facts(form: Form) = FillPlan.Facts(form.fresh.isNotEmpty(), form.hasForms && form.passwords.isEmpty(), form.inside != null, form.unproven)

    /** The place's own logins: by its page or app id ([Matching]), and the ones that remember this very app ([AppSites.remembered]). */
    fun matching(asked: Asked, vault: VaultState): List<EntryHistory> {
        val form = asked.form
        val own = Matching.split(vault, form.webDomain, form.packageName).first
        val remembered = if (form.webDomain == null && !form.unproven) asked.app?.let { AppSites.remembered(it, vault.logins) }.orEmpty() else emptyList()
        return (own + remembered).distinctBy { it.uid }
    }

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

    /** The values of one login into the place's boxes. The line shown with it never holds them. */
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
     * What Android is answered: one dataset per line of [offers]. A login's dataset holds its values, which Android
     * puts in at the person's tap on Android's own list; every other line opens [FillActivity] over the app
     * (the unlock, the suggestion's card, the sheet) and holds no value. [vault]: the open vault the logins' values
     * are read from (null: locked).
     */
    fun response(context: Context, asked: Asked, token: Int, offers: List<FillPlan.Offer>, vault: VaultState?): FillResponse? {
        val form = asked.form
        val ids = form.allIds
        if (ids.isEmpty()) return null
        val response = FillResponse.Builder()
        var any = false
        offers.forEachIndexed { i, o ->
            val spec = asked.inline.getOrNull(i) ?: asked.inline.lastOrNull()
            if (o.kind == FillPlan.Kind.LOGIN) {
                val h = vault?.logins?.firstOrNull { it.uid == o.uid } ?: return@forEachIndexed
                if (form.usernames.isEmpty() && form.passwords.isEmpty()) return@forEachIndexed
                response.addDataset(filled(context, form, h, spec)); any = true
                return@forEachIndexed
            }
            val shown = row(context, o.title, o.sub)
            val words = FillPlan.chipWords(o)
            val chip = chip(context, spec, words.first, words.second)
            val b = Dataset.Builder()
            // (no value: the tap opens eusafe over the app, and what comes back is filled)
            ids.forEach { id -> @Suppress("DEPRECATION") if (chip != null) b.setValue(id, null, shown, chip) else b.setValue(id, null, shown) }
            b.setAuthentication(sender(context, form, token, i, when (o.kind) {
                FillPlan.Kind.UNLOCK -> FillActivity.MODE_UNLOCK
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
    /** A line counts for ten minutes, as a kept request does ([FillStash]): an app that keeps the intent cannot use it later. */
    const val LIVES_MS = 10 * 60_000L

    class Who(val pkg: String, val site: String) {
        fun isFor(form: Form) = form.packageName == pkg && form.webDomain.orEmpty() == site
    }

    /** Every part with its length before it: no two different sets of parts make one text. */
    fun text(token: Int, index: Int, mode: String, pkg: String, site: String, at: Long): String =
        listOf(token.toString(), index.toString(), mode, pkg, site, at.toString()).joinToString("") { "${it.length}:$it" }

    /** Made at [at], read at [now]: not older than [LIVES_MS], and not from a clock ahead of this one. */
    fun fresh(at: Long, now: Long) = at <= now && now - at <= LIVES_MS

    fun mac(key: ByteArray, text: String): ByteArray =
        javax.crypto.Mac.getInstance("HmacSHA256").apply { init(javax.crypto.spec.SecretKeySpec(key, "HmacSHA256")) }.doFinal(text.toByteArray())

    private fun key(context: Context): ByteArray {
        val prefs = context.getSharedPreferences("fill_seal", Context.MODE_PRIVATE)
        prefs.getString("key", null)?.let { k -> runCatching { android.util.Base64.decode(k, android.util.Base64.NO_WRAP) }.getOrNull()?.takeIf { it.size == 32 }?.let { return it } }
        val made = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        prefs.edit().putString("key", android.util.Base64.encodeToString(made, android.util.Base64.NO_WRAP)).commit()
        return made
    }

    fun put(context: Context, intent: Intent, token: Int, index: Int, mode: String, form: Form) {
        val site = form.webDomain.orEmpty(); val at = System.currentTimeMillis()
        intent.putExtra(EXTRA_PKG, form.packageName).putExtra(EXTRA_SITE, site).putExtra(EXTRA_AT, at)
            .putExtra(EXTRA_SEAL, mac(key(context), text(token, index, mode, form.packageName, site, at)))
    }

    /** Who the line was made for; null where the seal is not eusafe's over exactly what the intent says, or the line is past its time. */
    fun read(context: Context, intent: Intent): Who? {
        val pkg = intent.getStringExtra(EXTRA_PKG) ?: return null
        val site = intent.getStringExtra(EXTRA_SITE) ?: return null
        val seal = intent.getByteArrayExtra(EXTRA_SEAL) ?: return null
        val at = intent.getLongExtra(EXTRA_AT, 0)
        val want = mac(key(context), text(intent.getIntExtra(FillActivity.EXTRA_FILL_TOKEN, -1), intent.getIntExtra(FillActivity.EXTRA_OFFER, -1),
            intent.getStringExtra(FillActivity.EXTRA_MODE).orEmpty(), pkg, site, at))
        return if (java.security.MessageDigest.isEqual(want, seal) && fresh(at, System.currentTimeMillis())) Who(pkg, site) else null
    }
}
