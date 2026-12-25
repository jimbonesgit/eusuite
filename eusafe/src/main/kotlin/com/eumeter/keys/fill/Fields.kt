package com.eumeter.keys.fill

import android.app.assist.AssistStructure
import android.view.View
import android.view.autofill.AutofillId
import com.eumeter.keys.core.Forms

/**
 * Finding the username and password boxes on a screen another app shows.
 * [Classifier] holds the rules on plain values (unit-tested); [FormParser]
 * walks Android's view structure and asks it.
 */
object Classifier {
    enum class Role { USERNAME, PASSWORD }

    // android.text.InputType, copied so the rules test without Android.
    private const val CLASS_MASK = 0x0f
    private const val CLASS_TEXT = 0x01
    private const val VARIATION_MASK = 0xff0
    private val PASSWORD_VARIATIONS = setOf(0x80, 0x90, 0xe0)     // password, visible password, web password
    private val EMAIL_VARIATIONS = setOf(0x20, 0xd0)              // email address, web email address

    fun classify(hints: List<String>, inputType: Int, words: String, htmlType: String?, htmlAutocomplete: String?): Role? {
        val h = (hints + listOfNotNull(htmlAutocomplete)).map { it.lowercase() }
        if (h.any { "password" in it }) return Role.PASSWORD
        if (h.any { it == "username" || it == "emailaddress" || it == "email" }) return Role.USERNAME
        if (htmlType?.lowercase() == "password") return Role.PASSWORD
        if (htmlType?.lowercase() == "email") return Role.USERNAME
        if (inputType and CLASS_MASK == CLASS_TEXT) {
            val v = inputType and VARIATION_MASK
            if (v in PASSWORD_VARIATIONS) return Role.PASSWORD
            if (v in EMAIL_VARIATIONS) return Role.USERNAME
        }
        val w = words.lowercase()
        if (htmlType == null || htmlType.lowercase() in setOf("text", "")) {
            if (Regex("pass(word|wd|code)?|pwd|kennwort|mot de passe|contrase").containsMatchIn(w) && !w.contains("passport")) return Role.PASSWORD
            if (Regex("user|e-?mail|login|account|identifier").containsMatchIn(w)) return Role.USERNAME
        }
        return null
    }

    /**
     * What a password box says of itself: [new] true = it asks for a NEW
     * password (the hint "newPassword", autocomplete="new-password"), false =
     * for the one the person has ("current-password"), null = nothing.
     */
    class Pw(val new: Boolean?, val words: String)

    fun saysNew(hints: List<String>, htmlAutocomplete: String?): Boolean? {
        val h = (hints + listOfNotNull(htmlAutocomplete)).map { it.lowercase().replace("-", "") }
        return when {
            h.any { "newpassword" in it } -> true
            h.any { "currentpassword" in it } -> false
            else -> null
        }
    }

    /**
     * Which of a screen's password boxes ask for a NEW password, where eusafe
     * may suggest one (by position in [pws]). The browser layer's rule: the
     * boxes that say so; else, of two or more, those that are not the current
     * password's (said, named "current"/"old", or, of three, the first).
     * One unmarked password box is a sign-in: never.
     */
    fun fresh(pws: List<Pw>): List<Int> {
        val said = pws.indices.filter { pws[it].new == true }
        if (said.isNotEmpty()) return said
        if (pws.size < 2) return emptyList()
        return pws.indices.filter { i ->
            pws[i].new != false && !Regex("current|old|existing").containsMatchIn(pws[i].words.lowercase()) && !(pws.size >= 3 && i == 0)
        }
    }
}

/**
 * Identities and cards on a screen another app shows (docs/EUSAFE.md §14.7):
 * the rules, on plain values so they test without Android.
 *
 * A box is one only if the app or the page SAYS so: an Android autofill hint
 * ("postalAddress", "creditCardNumber", …) or a web autocomplete token
 * ("street-address", "cc-number", …), read by eusafe-core's [Forms.nameOf].
 * Nothing is guessed from a label here but ONE thing (2026-12-15, §14.13): a
 * box that hides what is typed and whose words mean a card's security code is
 * that ([codeByWords]). Taken for a password it turned a checkout into a
 * sign-in: the code was saved as a password, and a site's password went into it.
 */
object FormRules {
    /**
     * One box. [origin]: the web page or frame it sits in, as the browser
     * says it (null in an app's own screen). [https]: that frame and every
     * frame around it are https. [seen]: Android calls it visible and it has
     * a size. [login]: the login rules already took it as a username. [name]: null for any other box of the screen,
     * which is here because the person may be IN it: where they are decides the place, whatever box that is.
     * [top]: the page that frame sits in (the outermost).
     */
    class Box(val name: String?, val origin: String?, val https: Boolean, val focused: Boolean, val seen: Boolean, val login: Boolean = false, val top: String? = origin)

    /**
     * Positions in the list given to [pick]. [place]: the page or frame they are of, as the app says it (scheme and
     * host; null in an app's own screen). [inside]: the host of the page around it, when that is another site.
     */
    class Picked(val identity: List<Int>, val card: List<Int>, val place: String? = null, val inside: String? = null) {
        val isEmpty get() = identity.isEmpty() && card.isEmpty()
    }

    /**
     * What a box says it is. THE PAGE'S OWN autocomplete COMES FIRST (2026-12-15, docs/EUSAFE.md §14.13): the browsers'
     * hints are made from it or, where it says nothing they know, from the box's type, and a type is no word for what
     * the box takes: GeckoView calls every type="tel" box a phone's, card numbers among them. So a page that says
     * cc-number is believed over the hint "phone", and one that says one-time-code or username is not an identity's
     * box at all. Without a word of the page's, a "phone" hint on a box whose words speak of a card says nothing.
     */
    fun name(hints: List<String>, autocomplete: String?, words: String = ""): String? {
        val said = autocomplete?.trim()?.lowercase()?.split(Regex("\\s+"))?.lastOrNull()?.takeIf { it.isNotEmpty() && it != "on" && it != "off" }
        if (said != null) return Forms.nameOf(autocomplete)
        val hinted = hints.firstNotNullOfOrNull { Forms.nameOf(it) }
        return if (hinted == "tel" && Regex("card|cc.?(num|no)|cvv|cvc|csc|expir|\\bpin\\b|code").containsMatchIn(words.lowercase())) null else hinted
    }

    private val CODE = Regex("(^|[^a-z]|card|credit|cc)(cvv2?|cvc2?|cvn|csc)([^a-z]|$)|card.?(verification|security)")
    private val CODE_BESIDE = Regex("security.?(code|number)|verification.?(code|number|value)|pr(ü|ue?)f(nummer|ziffer)|kartenpr|cryptogram")

    /** A box that hides what is typed, by its words: a card's security code. [beside]: the same page or frame has boxes for a card's number and its expiry, so weaker words are enough. */
    fun codeByWords(words: String, beside: Boolean): Boolean = words.lowercase().let { CODE.containsMatchIn(it) || (beside && CODE_BESIDE.containsMatchIn(it)) }

    private val ADDRESS = setOf("street-address", "address-line1", "address-line2", "address-line3", "address-streetname", "address-housenumber", "address-level2", "address-level1", "postal-code")

    /**
     * Which boxes eusafe would fill.
     *  - only boxes that are [Box.seen];
     *  - only the page or frame the person is in: the one holding the focused
     *    box. With no focused box among them and more than one page or frame,
     *    none (which frame is meant cannot be told);
     *  - a card only where the frame and all around it are https, WHEREVER
     *    there is a page: in a browser, in what calls itself one ([named]:
     *    eusafe need not believe it to see that the page is not https), and in
     *    any app that shows a page inside itself. One that does not say is
     *    taken as not https;
     *  - an identity only where the screen asks for more than an email: two
     *    different things of an identity, or a part of an address. A lone
     *    email box stays what it was, a login's username.
     */
    fun pick(boxes: List<Box>, browser: Boolean, named: Boolean = false): Picked {
        var at = boxes.indices.filter { boxes[it].seen }
        val focus = at.firstOrNull { boxes[it].focused }
        // (the person is in a box that is not in view: which place is meant cannot be told)
        if (focus == null && boxes.any { it.focused }) return Picked(emptyList(), emptyList())
        val origins = at.filter { boxes[it].name != null }.map { boxes[it].origin }.distinct()
        at = when {
            focus != null -> at.filter { boxes[it].origin == boxes[focus].origin }
            origins.size > 1 -> emptyList()
            else -> at
        }
        fun kind(i: Int) = boxes[i].name?.let { Forms.kindOf(it) }
        val card = at.filter { kind(it) == Forms.CARD && (if (browser || named || boxes[it].origin != null) boxes[it].https else true) }
        val ident = at.filter { kind(it) == Forms.IDENTITY }
        val telling = ident.filter { !boxes[it].login && boxes[it].name != "email" }.map { boxes[it].name }.distinct()
        val identity = if (telling.size >= 2 || telling.any { it in ADDRESS }) ident else emptyList()
        val place = (card + identity).firstOrNull()?.let { boxes[it] }
        return Picked(identity, card, place?.origin, LoginRules.around(place?.origin, place?.top))
    }

    /**
     * The shape of [v] a text box of at most [max] characters takes (null = any length): the first that fits, never a
     * cut one. A box of one line ([lines] false) gets no line break: two street lines go in as one, with a comma
     * between (they used to run together).
     */
    fun text(v: Forms.Value, max: Int?, lines: Boolean = false): String? {
        val all = listOf(v.value) + v.forms
        val fit = if (lines) all else all.filter { '\n' !in it }.ifEmpty { all.map { it.replace(Regex("\\s*\\n\\s*"), ", ") } }
        return fit.firstOrNull { it.isNotEmpty() && (max == null || max <= 0 || it.length <= max) }
    }

    /** Which of a list's [options] says [v] (a month as "04" or "April", a country by code or name), or null: nothing is chosen by guess. */
    fun option(v: Forms.Value, options: List<String>): Int? {
        val o = options.map { it.trim().lowercase() }
        return (listOf(v.value) + v.forms).firstNotNullOfOrNull { want -> o.indexOf(want.trim().lowercase()).takeIf { it >= 0 } }
    }
}

/**
 * The login boxes of a screen, on plain values so the rule tests without Android (as [FormRules] for identities and cards).
 */
/**
 * THE RULE (2026-12-15, docs/EUSAFE.md §14.12, finding 3). A screen a browser shows can hold several pages: the
 * page and the frames in it, each of which may be another site's. Until then the site was "the last web domain
 * in the tree" and every login box of every frame was filled together, so an advertiser's frame could name the
 * site, or collect a password meant for the page around it. Now:
 *  - every box belongs to the page or frame NEAREST around it (scheme and host);
 *  - ONE of them is the place being filled: the one holding the box the person is in; with no box in focus, the
 *    only one there is, else the page itself (the outermost), never a frame;
 *  - only that place's boxes are filled, the site that logins are matched against is that place's own address
 *    with its scheme, and which boxes ask for a new password is judged among its boxes alone;
 *  - where that place is a frame of ANOTHER site than the page around it (by the Public Suffix List eusafe
 *    carries), the sheet is told so ([Picked.inside]) and asks before any fill;
 *  - an app that is not a browser eusafe knows is never believed about a page, and until 2026-12-24 it was "one
 *    place whatever it claims": every box of the screen, matched by the app's id. So a page shown INSIDE an app (a
 *    link opened in a mail or chat app's own web view) got the app's own login, and a browser eusafe does not know
 *    was one place for every site (docs/EUSAFE.md §14.41). Now its boxes are told apart by page and frame all the
 *    same, and the page it names is handed on as a CLAIM ([Picked.claimed]): such a screen never gets a line that
 *    fills, is never matched by the app's id, and the sheet names the claimed page before anything goes in.
 */
object LoginRules {
    /**
     * One text box, in the order of the view tree. [origin]: the page or frame it sits in, scheme and host, as
     * the browser says it (null in an app's own screen). [top]: the page that frame is in (the outermost).
     * [other]: a card's box, or a list: it says where the person is and is never a login's (docs/EUSAFE.md §14.13).
     */
    class Box(val role: Classifier.Role?, val origin: String?, val top: String?, val focused: Boolean, val pw: Classifier.Pw = Classifier.Pw(null, ""), val other: Boolean = false)

    /** Positions in the list given to [pick]. [site]: the page or frame the boxes are of; [inside]: the host of the page around it, when that is another site. */
    /** [claimed]: the same from an app that is no browser eusafe believes: what it SAYS, never matched as if it were so. */
    /**
     * [nowhere]: the boxes are in a page that has NO ADDRESS ([NO_HOST]): a frame written by another page (srcdoc,
     * about:blank filled by script, data:), a page loaded from text. It is nobody's place: not a site, not a claim,
     * and never the app's or the browser's own screen (2026-12-24, docs/EUSAFE.md §14.44).
     */
    class Picked(val usernames: List<Int>, val passwords: List<Int>, val fresh: List<Int>, val site: String?, val inside: String?, val claimed: String? = null, val nowhere: Boolean = false)

    /**
     * The [Box.origin] of a box that sits in a page with no address of its own and none around it. Told apart from
     * null (an app's own screen) so that the two are never one place, and from every real address (which has a scheme).
     */
    const val NO_HOST = ""
    /** What a web engine reports as the host of a frame whose origin is nobody's ([placeOf]). */
    const val OPAQUE = "null"
    /** What the sheet calls the page around a frame when that page has no address. */
    const val NO_ADDRESS_WORDS = "a page with no address"

    /**
     * A node that is a page, whatever it says of its address: the web views' own classes. (A view that only draws
     * like one says nothing here; the engines also mark every box of a page with its HTML, which the walk reads.)
     */
    fun webClass(className: String?): Boolean =
        className != null && (className == "android.webkit.WebView" || className.endsWith(".GeckoView") || className.endsWith("WebView"))

    /**
     * Where a node is, from where the node around it is ([origin]; null: an app's own screen): its own address
     * where it names a host; else, where it is a page or a page's box ([page]: a web view's class, or HTML told for
     * it) with no page around it, [NO_HOST]; else as around it. A frame that reports no host at all INSIDE a page
     * that has one stays that page's: it was written by it, and the engine reports that page's host for it when it
     * reports one (seen for srcdoc and for about:blank written by script). A frame that reports the host "null" is
     * [NO_HOST] wherever it sits.
     */
    fun placeOf(origin: String?, scheme: String?, host: String?, page: Boolean): String? = when {
        // SEEN on the emulator (Android System WebView 145, 2026-12-24): a frame whose origin is nobody's (a sandboxed
        // frame; data: is the same kind) reports the WORD "null" for its host and no scheme. That is no address: taken
        // as a host it was a site called "null", in an app a claim called "null". It is a page with no address, and
        // not the page's around it either (a sandboxed frame is how a page holds what it does not trust).
        host != null && host.trim().equals(OPAQUE, ignoreCase = true) -> NO_HOST
        !host.isNullOrBlank() -> "${scheme.orEmpty().lowercase()}://${host.lowercase()}"
        origin == null && page -> NO_HOST
        else -> origin
    }

    fun pick(boxes: List<Box>, browser: Boolean): Picked {
        fun place(i: Int) = boxes[i].origin
        val focus = boxes.indices.firstOrNull { boxes[it].focused }
        val places = boxes.indices.filter { boxes[it].role != null }.map(::place).distinct()
        val at: String? = when {
            focus != null -> place(focus)
            places.size <= 1 -> places.firstOrNull()
            else -> boxes.firstNotNullOfOrNull { it.top }
        }
        val here = boxes.indices.filter { place(it) == at }
        val pws = here.filter { boxes[it].role == Classifier.Role.PASSWORD }
        val fresh = Classifier.fresh(pws.map { boxes[it].pw }).map { pws[it] }
        var usernames = here.filter { boxes[it].role == Classifier.Role.USERNAME }
        // A password box with no recognised username: the text box just before it, in the same place, is the username.
        if (usernames.isEmpty() && pws.isNotEmpty()) here.lastOrNull { it < pws.first() && boxes[it].role == null && !boxes[it].other }?.let { usernames = listOf(it) }
        val top = here.firstNotNullOfOrNull { boxes[it].top }
        // (a page with no address is no site and no claim: [Picked.nowhere])
        val named = at?.takeIf { it != NO_HOST }
        return Picked(usernames, pws, fresh, if (browser) named else null, around(at, top), if (browser) null else named, nowhere = at == NO_HOST)
    }

    /** The host of the page [top] around the frame [at], when that is another site; null when it is the same one, or there is none. */
    fun around(at: String?, top: String?): String? = when {
        at == null || top == null || top == at -> null
        // (a frame that names a site, in a page that has no address: said, and asked about like any other frame)
        top == NO_HOST -> NO_ADDRESS_WORDS
        oneSite(at, top) -> null
        else -> com.eumeter.keys.core.Import.hostOf(top)
    }

    /** Two addresses of one registrable domain (login.bank.com in a page of bank.com), by the list eusafe carries. */
    private fun oneSite(a: String, b: String): Boolean {
        val x = com.eumeter.keys.core.Import.hostOf(a) ?: return false; val y = com.eumeter.keys.core.Import.hostOf(b) ?: return false
        if (x == y) return true
        val r = runCatching { com.eumeter.keys.core.Psl.registrable(x) }.getOrNull() ?: return false
        return r == runCatching { com.eumeter.keys.core.Psl.registrable(y) }.getOrNull()
    }
}

/**
 * WHAT A SCREEN IS, decided once over ALL its boxes, on plain values (2026-12-15, docs/EUSAFE.md §14.13). Two rules used
 * to look each at its own boxes, so the sheet could name the page one of them meant and fill the frame the other did.
 *  - A CARD'S BOX FIRST: one that says cc-…, or hides what is typed and has a security code's words
 *    ([FormRules.codeByWords]), is never a username's nor a password's.
 *  - ONE PLACE: the page or frame of the box the person is in, whatever box that is, for logins and forms alike.
 *  - In that place a login's boxes come first where there is a password box (a sign-in, a sign-up), but for a person
 *    who is in a card's box: a checkout that also offers an account is a checkout there.
 */
object ScreenRules {
    /** One box as Android gives it. [text]: it takes text (else it is a list). [seen]: as [FormRules.Box]. */
    class Raw(val hints: List<String>, val autocomplete: String?, val htmlType: String?, val inputType: Int, val words: String, val text: Boolean,
        val origin: String?, val top: String?, val https: Boolean, val focused: Boolean, val seen: Boolean, val visible: Boolean = true)

    class Picked(val login: LoginRules.Picked, val forms: FormRules.Picked, val names: List<String?>)

    /** The box hides what is typed, as a password's does: by the page's type, or Android's (a text's or a number's password variation). */
    private fun hides(r: Raw): Boolean {
        val kind = r.inputType and 0x0f; val variation = r.inputType and 0xff0
        return r.htmlType.equals("password", true) || (kind == 0x01 && variation in setOf(0x80, 0x90, 0xe0)) || (kind == 0x02 && variation == 0x10)
    }

    fun names(boxes: List<Raw>): List<String?> {
        val said = boxes.map { FormRules.name(it.hints, it.autocomplete, it.words) }
        return boxes.mapIndexed { i, b ->
            // (a box that says it is a password, new or current, is one whatever its words)
            val password = Classifier.saysNew(b.hints, b.autocomplete) != null
            if (said[i] != null || !b.text || !hides(b) || password) return@mapIndexed said[i]
            val near = boxes.indices.filter { boxes[it].origin == b.origin }.mapNotNull { said[it] }
            if (FormRules.codeByWords(b.words, beside = "cc-number" in near && near.any { it.startsWith("cc-exp") })) "cc-csc" else null
        }
    }

    /**
     * The screen is a page eusafe cannot vouch for ([Form.unproven]). An app that is no believed browser: where it
     * is a browser by name, names a page, or shows one with no address. A believed browser: wherever its login
     * boxes are at no address ([LoginRules.Picked.site] null), a hostless frame or its own screen alike.
     */
    fun unproven(browser: Boolean, named: Boolean, login: LoginRules.Picked): Boolean =
        if (browser) login.site == null && (login.usernames.isNotEmpty() || login.passwords.isNotEmpty() || login.nowhere)
        else named || login.claimed != null || login.nowhere

    fun pick(boxes: List<Raw>, browser: Boolean, named: Boolean): Picked {
        val names = names(boxes)
        fun card(i: Int) = names[i]?.startsWith("cc-") == true
        val forms = FormRules.pick(boxes.mapIndexed { i, b -> FormRules.Box(names[i], b.origin, b.https, b.focused, b.seen, top = b.top) }, browser, named)
        val login = LoginRules.pick(boxes.mapIndexed { i, b ->
            val other = !b.text || !b.visible || card(i)
            LoginRules.Box(if (other) null else Classifier.classify(b.hints, b.inputType, b.words, b.htmlType, b.autocomplete), b.origin, b.top, b.focused,
                Classifier.Pw(Classifier.saysNew(b.hints, b.autocomplete), b.words), other)
        }, browser)
        val inCard = boxes.indices.any { boxes[it].focused && card(it) } && forms.card.isNotEmpty()
        val none = FormRules.Picked(emptyList(), emptyList())
        return when {
            login.passwords.isEmpty() -> Picked(login, forms, names)
            inCard -> Picked(LoginRules.Picked(emptyList(), emptyList(), emptyList(), login.site, login.inside, login.claimed, login.nowhere), FormRules.Picked(emptyList(), forms.card, forms.place, forms.inside), names)
            else -> Picked(login, none, names)
        }
    }
}

/** A box of an identity or a card that eusafe may fill: its field name ([Forms]), how much text it takes, whether it is a list, whether it takes several lines. */
class FormBox(val id: AutofillId, val name: String, val max: Int, val list: Boolean, val lines: Boolean = false)

class Form(
    val usernames: List<AutofillId>,
    val passwords: List<AutofillId>,
    val webDomain: String?,
    val packageName: String,
    /** The password boxes that ask for a new password ([Classifier.fresh]). */
    val fresh: List<AutofillId> = emptyList(),
    /** What the first of them says a password may be (its length limits, the page's passwordrules). */
    val rules: com.eumeter.keys.core.SiteRules = com.eumeter.keys.core.SiteRules(),
    /** The identity's and the card's boxes ([FormRules.pick]). Empty where the screen has a password box: that is a login's. */
    val identity: List<FormBox> = emptyList(),
    val card: List<FormBox> = emptyList(),
    /** The login boxes are in a frame of [webDomain] that sits in a page of ANOTHER site: that page's host ([LoginRules.Picked.inside]). */
    val inside: String? = null,
    /**
     * The app is not a browser eusafe believes ([Browsers]) and yet shows a page, or is a browser by its name: the page
     * it names is not believed, and the app's id says nothing about which site asks. No line that fills, no match by
     * the app's id, nothing saved or remembered under it ([Unproven]).
     */
    val unproven: Boolean = false,
    /** What such an app says the page or frame of the login boxes is (scheme and host); null where it names none. Shown as its claim. */
    val claimed: String? = null,
    /** A browser by its name alone ([Browsers.named]), not believed. */
    val named: Boolean = false,
    /**
     * A browser eusafe believes, and the boxes are at no address it could be believed about: a frame or page with no
     * address, or the browser's own screen. [unproven] is true with it: the browser's id is never a place
     * (2026-12-24, docs/EUSAFE.md §14.44: it was, and one "remember" put the browser itself on a bank's login).
     */
    val browser: Boolean = false,
    /** The identity's and card's boxes are of THIS page or frame, as the app says it (scheme and host), and the page around it is [formInside]'s when that is another site. Believed only where [webDomain] is. */
    val formPlace: String? = null,
    val formInside: String? = null,
    /** The identity's and card's boxes are in a page that has NO ADDRESS ([LoginRules.NO_HOST]): nobody's page, said as that on the sheet (2026-12-24, docs/EUSAFE.md §14.45). */
    val formNowhere: Boolean = false,
    /** Every box in view that says what it takes, and whether the person is in any box: for the second look at the pick ([FillActivity]). */
    val inView: Map<AutofillId, String> = emptyMap(),
    val focused: Boolean = true,
) {
    val hasForms get() = identity.isNotEmpty() || card.isNotEmpty()
    val isEmpty get() = usernames.isEmpty() && passwords.isEmpty() && !hasForms
    val allIds get() = (usernames + passwords + identity.map { it.id } + card.map { it.id }).distinct()
}

object FormParser {
    private class Found(val id: AutofillId, val raw: ScreenRules.Raw, val rules: com.eumeter.keys.core.SiteRules, val max: Int, val lines: Boolean)

    /** The smallest side a box in view has (pixels): a person cannot see or tap less. */
    private const val MIN_SIDE = 8

    /**
     * [isBrowser]: whether the app of that package is a browser eusafe believes ([Browsers.isBrowser]: by name AND
     * signing certificate). Only such an app's word for which page a box is in counts.
     */
    fun parse(structure: AssistStructure, isBrowser: (String) -> Boolean): Form {
        val found = ArrayList<Found>()
        val pkg = structure.activityComponent?.packageName.orEmpty()
        val browser = isBrowser(pkg); val named = Browsers.named(pkg)
        for (i in 0 until structure.windowNodeCount) walkIn(structure.getWindowNodeAt(i).rootViewNode, null, null, true, true) { node, origin, top, https, shown ->
            val id = node.autofillId ?: return@walkIn
            val type = node.autofillType
            if (type != View.AUTOFILL_TYPE_TEXT && type != View.AUTOFILL_TYPE_LIST) return@walkIn
            val html = node.htmlInfo
            val attr = { name: String -> html?.attributes?.firstOrNull { it.first.equals(name, true) }?.second }
            val words = listOfNotNull(node.idEntry, node.hint, attr("name"), attr("id"), attr("placeholder"), attr("label"), node.contentDescription?.toString())
                .joinToString(" ")
            val max = listOfNotNull(node.maxTextLength.takeIf { it > 0 }, attr("maxlength")?.trim()?.toIntOrNull()?.takeIf { it > 0 }).minOrNull()
            val visible = node.visibility == View.VISIBLE
            found += Found(id, ScreenRules.Raw(node.autofillHints?.toList().orEmpty(), attr("autocomplete"), attr("type"), node.inputType, words, type == View.AUTOFILL_TYPE_TEXT,
                origin, top, https, node.isFocused, seen = shown && visible && node.width >= MIN_SIDE && node.height >= MIN_SIDE && node.alpha >= 0.3f, visible = visible),
                com.eumeter.keys.core.SiteRules(max, attr("minlength")?.trim()?.toIntOrNull(), attr("passwordrules")?.take(500)), max ?: 0,
                lines = html?.tag.equals("textarea", true) || (html == null && node.inputType and android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0))
        }
        // Which boxes, of which page or frame, for which site: [ScreenRules] (one place, never every frame's boxes together).
        // A page's address is believed only from a browser: any app can CLAIM a web domain in its view tree, and a
        // bank's login must never be offered to an app pretending to be the bank's page. An app's OWN screen (no page
        // named around the box the person is in) is matched by the app and who signed it; an app that shows a page is
        // neither: [Form.unproven].
        val p = ScreenRules.pick(found.map { it.raw }, browser, named)
        val fresh = p.login.fresh.map { found[it] }
        fun boxes(at: List<Int>) = at.map { i -> FormBox(found[i].id, p.names[i]!!, found[i].max, !found[i].raw.text, found[i].lines) }
        return Form(p.login.usernames.map { found[it].id }, p.login.passwords.map { found[it].id }, if (browser) p.login.site else null, pkg,
            fresh.map { it.id }, fresh.firstOrNull()?.rules ?: com.eumeter.keys.core.SiteRules(), boxes(p.forms.identity), boxes(p.forms.card),
            inside = p.login.inside, unproven = ScreenRules.unproven(browser, named, p.login), claimed = p.login.claimed, named = !browser && named,
            browser = browser && p.login.site == null, formPlace = p.forms.place?.takeIf { it != LoginRules.NO_HOST }, formInside = p.forms.inside,
            formNowhere = p.forms.place == LoginRules.NO_HOST,
            inView = found.indices.filter { found[it].raw.seen && p.names[it] != null }.associate { found[it].id to p.names[it]!! }, focused = found.any { it.raw.focused })
    }

    /** What a list box offers, in its order (for choosing a month, a year, a country). */
    fun optionsOf(structure: AssistStructure, id: AutofillId): List<String> {
        var found: List<String> = emptyList()
        for (i in 0 until structure.windowNodeCount) walk(structure.getWindowNodeAt(i).rootViewNode) { node ->
            if (node.autofillId == id) found = node.autofillOptions?.map { it.toString() }.orEmpty()
        }
        return found
    }

    /** What the person typed or chose in the boxes of [boxes], by field name (the first box of a name), for saving. */
    fun valuesOf(structure: AssistStructure, boxes: List<FormBox>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val by = boxes.associateBy { it.id }
        for (i in 0 until structure.windowNodeCount) walk(structure.getWindowNodeAt(i).rootViewNode) { node ->
            val box = by[node.autofillId ?: return@walk] ?: return@walk
            val v = node.autofillValue ?: return@walk
            val text = when {
                v.isText -> v.textValue?.toString()
                v.isList -> node.autofillOptions?.getOrNull(v.listValue)?.toString()
                else -> null
            }?.trim().orEmpty()
            // THE DOOR (2026-12-25, docs/EUSAFE.md §14.47): what another app's boxes hold is cleaned here, once, as it
            // is read ([Shown.kept]: by code point, no marks that steer the text), so no screen can show it raw
            // whatever it calls the value. A list's options are the page's own words as well.
            val kept = com.eumeter.keys.core.Shown.kept(text, Forms.MAX_VALUE, lines = true)
            if (kept.isNotEmpty() && box.name !in out) out[box.name] = kept
        }
        return out
    }

    /**
     * The WORDS typed into [id] (a username), for saving and for a name on a row: read through the door, as
     * [valuesOf] reads ([Shown.kept]; 2026-12-25, §14.47). Until then a page's "username" went as it came into
     * the Username box, was saved, and was drawn on the rows and chips eusafe shows over other apps.
     */
    fun wordsOf(structure: AssistStructure, id: AutofillId): String? = valueOf(structure, id)?.let { com.eumeter.keys.core.Shown.kept(it, MAX_WORDS) }

    /** The SECRET typed into [id] (a password): exactly as typed, never cleaned, and never shown but hidden or by the person's own press. */
    fun secretOf(structure: AssistStructure, id: AutofillId): String? = valueOf(structure, id)

    /** No username is near this long. */
    const val MAX_WORDS = 256

    private fun valueOf(structure: AssistStructure, id: AutofillId): String? {
        var found: String? = null
        for (i in 0 until structure.windowNodeCount) walk(structure.getWindowNodeAt(i).rootViewNode) { node ->
            if (node.autofillId == id) found = node.autofillValue?.takeIf { it.isText }?.textValue?.toString()
        }
        return found
    }

    /**
     * As [walk], with where each node sits: the nearest page or frame around
     * it (scheme and host, as the browser says them; a frame inside a page
     * says its own), whether that and every one around it is https, and
     * whether everything it is in is in view ([shown]).
     */
    private fun walkIn(node: AssistStructure.ViewNode, origin: String?, top: String?, https: Boolean, shown: Boolean, visit: (AssistStructure.ViewNode, String?, String?, Boolean, Boolean) -> Unit) {
        val host = node.webDomain?.takeIf { it.isNotBlank() }
        // A PAGE WITH NO ADDRESS IS STILL A PAGE (2026-12-24, §14.44): until then only a web domain made a box "in a
        // page", so a form in a frame the engine reports no host for read as the app's own screen, and got the app's
        // own login at the unlock. A web view's class, or HTML told for the node, says page as well.
        val here = LoginRules.placeOf(origin, node.webScheme, host, page = node.htmlInfo != null || LoginRules.webClass(node.className))
        // the page all of it sits in: the first one met on the way down (the outermost)
        val outer = top ?: here
        val secure = if (here != origin) https && host != null && node.webScheme.equals("https", true) else https
        // (an app's own screen has no page around it: "https" says nothing there and is never asked)
        visit(node, here, outer, secure && here != null, shown)
        val within = shown && node.visibility == View.VISIBLE && node.alpha >= 0.3f
        for (i in 0 until node.childCount) walkIn(node.getChildAt(i), here, outer, secure, within, visit)
    }

    private fun walk(node: AssistStructure.ViewNode, visit: (AssistStructure.ViewNode) -> Unit) {
        visit(node)
        for (i in 0 until node.childCount) walk(node.getChildAt(i), visit)
    }
}

/**
 * Apps whose word for "this box is in a page of that site" eusafe believes.
 *
 * Until 2026-12-15 that was a list of package NAMES. A name proves nothing: on a phone where the real browser
 * is not installed, any app can be installed under its name, claim a bank's page in its view tree and be offered
 * the bank's login (docs/EUSAFE.md §14.12, finding 8c). Now an app is a browser only by name AND signing
 * certificate, the check the passkey path already makes ([PasskeyCallers]): the browsers of
 * `assets/passkey_browsers.json`, and the family's eubrowser, known by eusafe's own certificate. Any other app,
 * a browser not on that list among them, is an app: matched by its app id, and "Another login" stays there for it.
 * [NAMED] is kept only to say that in words to somebody whose browser is not on the list.
 */
object Browsers {
    /** Whether [pkg], signed with [cert] (hex SHA-256; null: Android did not say), is a browser of [list] or the family's own, signed as eusafe is ([own]). */
    fun believed(list: List<com.eumeter.keys.core.PasskeyCallers.Browser>, own: String?, pkg: String, cert: String?, system: Boolean = false): Boolean {
        // A BROWSER THAT CAME WITH THE PHONE (2026-12-24, docs/EUSAFE.md §14.41): an app of a browser's name that is part of
        // the phone's own system image is that browser. Nobody can install another app under the id of one the phone
        // came with (Android takes an update to it only from the same signer), so here the name is proof, with no
        // certificate to carry: eusafe has none for Samsung Internet that it could check, and guesses none.
        if (system && named(pkg) && pkg != com.eumeter.keys.core.PasskeyCallers.FAMILY_BROWSER) return true
        val c = com.eumeter.keys.core.PasskeyCallers.hex(cert ?: return false) ?: return false
        // (the family's browser is never taken from the list: it is the app of that name signed with eusafe's own certificate)
        if (pkg == com.eumeter.keys.core.PasskeyCallers.FAMILY_BROWSER) return own != null && com.eumeter.keys.core.PasskeyCallers.hex(own) == c
        return list.any { it.pkg == pkg && c in it.certs }
    }

    fun isBrowser(context: android.content.Context, pkg: String): Boolean {
        if (pkg.isEmpty()) return false
        val pm = context.packageManager
        fun cert(p: String): String? = runCatching {
            pm.getPackageInfo(p, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.takeIf { !it.hasMultipleSigners() }
                ?.apkContentsSigners?.singleOrNull()?.let { s -> java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }
        }.getOrNull()
        val list = com.eumeter.keys.core.PasskeyCallers.browsers(runCatching { context.assets.open("passkey_browsers.json").bufferedReader().use { it.readText() } }.getOrDefault("{}"))
        val system = runCatching { pm.getApplicationInfo(pkg, 0).flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0 }.getOrDefault(false)
        return believed(list, cert(context.packageName), pkg, cert(pkg), system)
    }

    /** A browser by its name alone: for the words only, never for trust. */
    fun named(pkg: String): Boolean = pkg in NAMED

    private val NAMED = setOf(
        "com.eumeter.eubrowser",
        "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix", "org.mozilla.fenix.nightly",
        "org.mozilla.fennec_fdroid", "org.mozilla.focus", "org.mozilla.klar", "org.mozilla.reference.browser",
        "io.github.forkmaintainers.iceraven", "org.ironfoxoss.ironfox", "us.spotco.fennec_dos", "org.torproject.torbrowser",
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary", "org.chromium.chrome",
        "com.brave.browser", "com.brave.browser_beta", "com.microsoft.emmx", "com.opera.browser", "com.opera.mini.native",
        "com.vivaldi.browser", "com.duckduckgo.mobile.android", "com.sec.android.app.sbrowser", "com.kiwibrowser.browser",
        "org.bromite.bromite", "app.vanadium.browser", "org.cromite.cromite", "com.ecosia.android",
    )
}
