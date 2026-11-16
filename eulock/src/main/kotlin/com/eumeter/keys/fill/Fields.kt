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
}

class Form(
    val usernames: List<AutofillId>,
    val passwords: List<AutofillId>,
    val webDomain: String?,
    val packageName: String,
) {
    val isEmpty get() = usernames.isEmpty() && passwords.isEmpty()
    val allIds get() = usernames + passwords
}

object FormParser {
    private class Text(val id: AutofillId, val role: Classifier.Role?)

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
            texts += Text(id, Classifier.classify(node.autofillHints?.toList().orEmpty(), node.inputType, words, attr("type"), attr("autocomplete")))
        }
        val passwords = texts.filter { it.role == Classifier.Role.PASSWORD }.map { it.id }
        var usernames = texts.filter { it.role == Classifier.Role.USERNAME }.map { it.id }
        // A password box with no recognised username: the text box just before it is the username.
        if (usernames.isEmpty() && passwords.isNotEmpty()) {
            val firstPw = texts.indexOfFirst { it.role == Classifier.Role.PASSWORD }
            texts.subList(0, firstPw).lastOrNull { it.role == null }?.let { usernames = listOf(it.id) }
        }
        return Form(usernames, passwords, domain, structure.activityComponent?.packageName.orEmpty())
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
