package com.eumeter.eumessages

/**
 * TEXT MESSAGES, THE RULES — free of Android so they can be tested
 * (SmsRulesTest). Sms.kt does the phone's side.
 */
object SmsRules {

    /**
     * The conversation key for a number or a sender name. The phone writes
     * one person's number several ways (+44 7700 900123, 07700 900123,
     * 447700900123): numbers key by their last nine digits, as eumessages
     * already matches a person across apps (Store.samePerson). A sender
     * that is a name ("BANK", "DHL") keys by the name, lower-cased.
     */
    fun key(address: String): String {
        val a = address.trim()
        val digits = a.filter { it.isDigit() }
        val isNumber = a.isNotEmpty() && a.all { it.isDigit() || it in "+ ()-." } && digits.length >= 3
        return "sms:" + if (isNumber) digits.takeLast(9) else a.lowercase()
    }

    /** A delivered text arrives in parts (one per 160 characters or so), each naming its sender: joined per sender, in order. */
    data class Part(val from: String, val body: String, val time: Long)
    data class Text(val from: String, val body: String, val time: Long)

    fun join(parts: List<Part>): List<Text> =
        parts.groupBy { it.from }.map { (from, ps) -> Text(from, ps.joinToString("") { it.body }, ps.minOf { it.time }) }

    /** Telephony's message types (Telephony.TextBasedSmsColumns.TYPE): inbox and sent are the person's conversation; drafts, outbox and failed are not news. */
    const val TYPE_INBOX = 1
    const val TYPE_SENT = 2
    fun isOut(type: Int) = type != TYPE_INBOX
    fun kept(type: Int) = type == TYPE_INBOX || type == TYPE_SENT
}
