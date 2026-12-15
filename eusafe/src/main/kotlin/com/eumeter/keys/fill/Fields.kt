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
 * Nothing is guessed from a label here.
 */
object FormRules {
    /**
     * One box. [origin]: the web page or frame it sits in, as the browser
     * says it (null in an app's own screen). [https]: that frame and every
     * frame around it are https. [seen]: Android calls it visible and it has
     * a size. [login]: the login rules already took it as a username.
     */
    class Box(val name: String, val origin: String?, val https: Boolean, val focused: Boolean, val seen: Boolean, val login: Boolean = false)

    /** Positions in the list given to [pick]. */
    class Picked(val identity: List<Int>, val card: List<Int>) {
        val isEmpty get() = identity.isEmpty() && card.isEmpty()
    }

    fun name(hints: List<String>, autocomplete: String?): String? =
        hints.firstNotNullOfOrNull { Forms.nameOf(it) } ?: autocomplete?.takeIf { it.isNotBlank() }?.let { Forms.nameOf(it) }

    private val ADDRESS = setOf("street-address", "address-line1", "address-line2", "address-level2", "address-level1", "postal-code")

    /**
     * Which boxes eusafe would fill.
     *  - only boxes that are [Box.seen];
     *  - only the page or frame the person is in: the one holding the focused
     *    box. With no focused box among them and more than one page or frame,
     *    none (which frame is meant cannot be told);
     *  - a card, in a browser, only where the frame and all around it are
     *    https; a browser that does not say is taken as not https;
     *  - an identity only where the screen asks for more than an email: two
     *    different things of an identity, or a part of an address. A lone
     *    email box stays what it was, a login's username.
     */
    fun pick(boxes: List<Box>, browser: Boolean): Picked {
        var at = boxes.indices.filter { boxes[it].seen }
        val focus = at.firstOrNull { boxes[it].focused }
        val origins = at.map { boxes[it].origin }.distinct()
        at = when {
            focus != null -> at.filter { boxes[it].origin == boxes[focus].origin }
            origins.size > 1 -> emptyList()
            else -> at
        }
        val card = at.filter { Forms.kindOf(boxes[it].name) == Forms.CARD && (!browser || boxes[it].https) }
        val ident = at.filter { Forms.kindOf(boxes[it].name) == Forms.IDENTITY }
        val telling = ident.filter { !boxes[it].login && boxes[it].name != "email" }.map { boxes[it].name }.distinct()
        val identity = if (telling.size >= 2 || telling.any { it in ADDRESS }) ident else emptyList()
        return Picked(identity, card)
    }

    /** The shape of [v] a text box of at most [max] characters takes (null = any length): the first that fits, never a cut one. */
    fun text(v: Forms.Value, max: Int?): String? = (listOf(v.value) + v.forms).firstOrNull { it.isNotEmpty() && (max == null || max <= 0 || it.length <= max) }

    /** Which of a list's [options] says [v] (a month as "04" or "April", a country by code or name), or null: nothing is chosen by guess. */
    fun option(v: Forms.Value, options: List<String>): Int? {
        val o = options.map { it.trim().lowercase() }
        return (listOf(v.value) + v.forms).firstNotNullOfOrNull { want -> o.indexOf(want.trim().lowercase()).takeIf { it >= 0 } }
    }
}

/** A box of an identity or a card that eusafe may fill: its field name ([Forms]), how much text it takes, whether it is a list. */
class FormBox(val id: AutofillId, val name: String, val max: Int, val list: Boolean)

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
) {
    val hasForms get() = identity.isNotEmpty() || card.isNotEmpty()
    val isEmpty get() = usernames.isEmpty() && passwords.isEmpty() && !hasForms
    val allIds get() = (usernames + passwords + identity.map { it.id } + card.map { it.id }).distinct()
}

object FormParser {
    private class Text(val id: AutofillId, val role: Classifier.Role?, val pw: Classifier.Pw, val rules: com.eumeter.keys.core.SiteRules)

    private class Found(val box: FormBox, val rule: FormRules.Box)

    fun parse(structure: AssistStructure): Form {
        val texts = ArrayList<Text>()
        val found = ArrayList<Found>()
        var domain: String? = null
        for (i in 0 until structure.windowNodeCount) walkIn(structure.getWindowNodeAt(i).rootViewNode, null, true) { node, origin, https ->
            node.webDomain?.takeIf { it.isNotBlank() }?.let { domain = it }
            val id = node.autofillId ?: return@walkIn
            val html = node.htmlInfo
            val attr = { name: String -> html?.attributes?.firstOrNull { it.first.equals(name, true) }?.second }
            // a box of an identity or a card: only one that says so (a hint, or the page's autocomplete)
            val type = node.autofillType
            if (type == View.AUTOFILL_TYPE_TEXT || type == View.AUTOFILL_TYPE_LIST) {
                FormRules.name(node.autofillHints?.toList().orEmpty(), attr("autocomplete"))?.let { name ->
                    val seen = node.visibility == View.VISIBLE && node.width > 0 && node.height > 0 && node.alpha > 0f
                    val max = listOfNotNull(node.maxTextLength.takeIf { it > 0 }, attr("maxlength")?.trim()?.toIntOrNull()?.takeIf { it > 0 }).minOrNull() ?: 0
                    found += Found(FormBox(id, name, max, type == View.AUTOFILL_TYPE_LIST), FormRules.Box(name, origin, https, node.isFocused, seen))
                }
            }
            if (node.autofillType != View.AUTOFILL_TYPE_TEXT || node.visibility != View.VISIBLE) return@walkIn
            val words = listOfNotNull(node.idEntry, node.hint, attr("name"), attr("id"), attr("placeholder"), node.contentDescription?.toString())
                .joinToString(" ")
            val hints = node.autofillHints?.toList().orEmpty()
            val max = listOfNotNull(node.maxTextLength.takeIf { it > 0 }, attr("maxlength")?.trim()?.toIntOrNull()?.takeIf { it > 0 }).minOrNull()
            texts += Text(id, Classifier.classify(hints, node.inputType, words, attr("type"), attr("autocomplete")),
                Classifier.Pw(Classifier.saysNew(hints, attr("autocomplete")), words),
                com.eumeter.keys.core.SiteRules(max, attr("minlength")?.trim()?.toIntOrNull(), attr("passwordrules")?.take(500)))
        }
        val pws = texts.filter { it.role == Classifier.Role.PASSWORD }
        val passwords = pws.map { it.id }
        val fresh = Classifier.fresh(pws.map { it.pw }).map { pws[it] }
        var usernames = texts.filter { it.role == Classifier.Role.USERNAME }.map { it.id }
        // A password box with no recognised username: the text box just before it is the username.
        if (usernames.isEmpty() && passwords.isNotEmpty()) {
            val firstPw = texts.indexOfFirst { it.role == Classifier.Role.PASSWORD }
            texts.subList(0, firstPw).lastOrNull { it.role == null }?.let { usernames = listOf(it.id) }
        }
        val pkg = structure.activityComponent?.packageName.orEmpty()
        // Identities and cards: never beside a password box (that screen is a login's or a sign-up's, and stays so).
        val picked = if (passwords.isNotEmpty()) FormRules.Picked(emptyList(), emptyList())
            else FormRules.pick(found.map { f -> FormRules.Box(f.rule.name, f.rule.origin, f.rule.https, f.rule.focused, f.rule.seen, login = false) }, Browsers.isBrowser(pkg))
        // A page's domain is believed only from a browser: any app can CLAIM a web
        // domain in its view tree, and a bank's login must never be offered to an app
        // pretending to be the bank's page. Others are matched by their app id.
        return Form(usernames, passwords, if (Browsers.isBrowser(pkg)) domain else null, pkg,
            fresh.map { it.id }, fresh.firstOrNull()?.rules ?: com.eumeter.keys.core.SiteRules(),
            picked.identity.map { found[it].box }, picked.card.map { found[it].box })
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
            if (text.isNotEmpty() && box.name !in out) out[box.name] = text.take(Forms.MAX_VALUE)
        }
        return out
    }

    /** The text the person typed into [id], for saving. */
    fun valueOf(structure: AssistStructure, id: AutofillId): String? {
        var found: String? = null
        for (i in 0 until structure.windowNodeCount) walk(structure.getWindowNodeAt(i).rootViewNode) { node ->
            if (node.autofillId == id) found = node.autofillValue?.takeIf { it.isText }?.textValue?.toString()
        }
        return found
    }

    /**
     * As [walk], with where each node sits: the nearest page or frame around
     * it (scheme and host, as the browser says them; a frame inside a page
     * says its own), and whether that and every one around it is https.
     */
    private fun walkIn(node: AssistStructure.ViewNode, origin: String?, https: Boolean, visit: (AssistStructure.ViewNode, String?, Boolean) -> Unit) {
        val host = node.webDomain?.takeIf { it.isNotBlank() }
        val here = if (host != null) "${node.webScheme.orEmpty().lowercase()}://${host.lowercase()}" else origin
        val secure = if (host != null && here != origin) https && node.webScheme.equals("https", true) else https
        // (an app's own screen has no page around it: "https" says nothing there and is never asked)
        visit(node, here, secure && here != null)
        for (i in 0 until node.childCount) walkIn(node.getChildAt(i), here, secure, visit)
    }

    private fun walk(node: AssistStructure.ViewNode, visit: (AssistStructure.ViewNode) -> Unit) {
        visit(node)
        for (i in 0 until node.childCount) walk(node.getChildAt(i), visit)
    }
}

/**
 * Apps whose web domain eusafe believes — the rule every autofill service
 * keeps (Mozilla's own: android-components Browsers.isBrowser). The family's
 * eubrowser first.
 */
object Browsers {
    private val KNOWN = setOf(
        "com.eumeter.eubrowser",
        "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix", "org.mozilla.fenix.nightly",
        "org.mozilla.fennec_fdroid", "org.mozilla.focus", "org.mozilla.klar", "org.mozilla.reference.browser",
        "io.github.forkmaintainers.iceraven", "org.ironfoxoss.ironfox", "us.spotco.fennec_dos", "org.torproject.torbrowser",
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary", "org.chromium.chrome",
        "com.brave.browser", "com.brave.browser_beta", "com.microsoft.emmx", "com.opera.browser", "com.opera.mini.native",
        "com.vivaldi.browser", "com.duckduckgo.mobile.android", "com.sec.android.app.sbrowser", "com.kiwibrowser.browser",
        "org.bromite.bromite", "app.vanadium.browser", "org.cromite.cromite", "com.ecosia.android",
    )
    fun isBrowser(pkg: String): Boolean = pkg in KNOWN
}
