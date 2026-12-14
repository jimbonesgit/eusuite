package com.eumeter.keys.fill

import android.app.assist.AssistStructure
import android.view.View
import android.view.autofill.AutofillId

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

class Form(
    val usernames: List<AutofillId>,
    val passwords: List<AutofillId>,
    val webDomain: String?,
    val packageName: String,
    /** The password boxes that ask for a new password ([Classifier.fresh]). */
    val fresh: List<AutofillId> = emptyList(),
    /** What the first of them says a password may be (its length limits, the page's passwordrules). */
    val rules: com.eumeter.keys.core.SiteRules = com.eumeter.keys.core.SiteRules(),
) {
    val isEmpty get() = usernames.isEmpty() && passwords.isEmpty()
    val allIds get() = usernames + passwords
}

object FormParser {
    private class Text(val id: AutofillId, val role: Classifier.Role?, val pw: Classifier.Pw, val rules: com.eumeter.keys.core.SiteRules)

    fun parse(structure: AssistStructure): Form {
        val texts = ArrayList<Text>()
        var domain: String? = null
        for (i in 0 until structure.windowNodeCount) walk(structure.getWindowNodeAt(i).rootViewNode) { node ->
            node.webDomain?.takeIf { it.isNotBlank() }?.let { domain = it }
            val id = node.autofillId ?: return@walk
            if (node.autofillType != View.AUTOFILL_TYPE_TEXT || node.visibility != View.VISIBLE) return@walk
            val html = node.htmlInfo
            val attr = { name: String -> html?.attributes?.firstOrNull { it.first.equals(name, true) }?.second }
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
        // A page's domain is believed only from a browser: any app can CLAIM a web
        // domain in its view tree, and a bank's login must never be offered to an app
        // pretending to be the bank's page. Others are matched by their app id.
        return Form(usernames, passwords, if (Browsers.isBrowser(pkg)) domain else null, pkg,
            fresh.map { it.id }, fresh.firstOrNull()?.rules ?: com.eumeter.keys.core.SiteRules())
    }

    /** The text the person typed into [id], for saving. */
    fun valueOf(structure: AssistStructure, id: AutofillId): String? {
        var found: String? = null
        for (i in 0 until structure.windowNodeCount) walk(structure.getWindowNodeAt(i).rootViewNode) { node ->
            if (node.autofillId == id) found = node.autofillValue?.takeIf { it.isText }?.textValue?.toString()
        }
        return found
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
