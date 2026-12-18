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

    /** What a delivery report says: [DELIVERED], [PENDING] (the network is still trying), or [FAILED]. */
    const val DELIVERED = 1; const val PENDING = 0; const val FAILED = -1

    /**
     * A delivery report's status ([status] = SmsMessage.getStatus of the report, [format] "3gpp" or "3gpp2"). GSM's
     * TP-Status (3GPP TS 23.040 §9.2.3.15): below 0x20 the message was delivered, 0x20–0x3F the network is still
     * trying, above that it gave up. CDMA (Android keeps the error class in bits 24–25): 0 delivered, 2 still trying,
     * 3 gave up.
     */
    fun report(status: Int, format: String?): Int = if (format == "3gpp2") {
        when ((status shr 24) and 0x03) { 0 -> DELIVERED; 2 -> PENDING; else -> FAILED }
    } else when {
        status < 0 -> PENDING
        status < 0x20 -> DELIVERED
        status < 0x40 -> PENDING
        else -> FAILED
    }

    fun join(parts: List<Part>): List<Text> =
        parts.groupBy { it.from }.map { (from, ps) -> Text(from, ps.joinToString("") { it.body }, ps.minOf { it.time }) }

    /** Telephony's message types (Telephony.TextBasedSmsColumns.TYPE): inbox and sent are the person's conversation; drafts, outbox and failed are not news. */
    const val TYPE_INBOX = 1
    const val TYPE_SENT = 2
    const val TYPE_FAILED = 5
    fun isOut(type: Int) = type != TYPE_INBOX
    fun kept(type: Int) = type == TYPE_INBOX || type == TYPE_SENT

    // ── a picture message's announcement ────────────────────────────────────

    private val plmn = "/TYPE=PLMN".toByteArray(Charsets.US_ASCII)

    /**
     * Who a picture message is from, read out of its announcement (the WAP push's bytes, an MMS
     * "notification.ind"). The sender stands in it as text, "+447700900123/TYPE=PLMN"; an announcement
     * names no recipient, so the first such address is the sender. Null = it named nobody (a sender who
     * hides their number), or the bytes are not what was expected — the line then goes to a conversation
     * of its own rather than to a wrong person.
     */
    fun mmsFrom(pdu: ByteArray?): String? {
        if (pdu == null) return null
        var at = -1
        search@ for (i in 0..pdu.size - plmn.size) { for (j in plmn.indices) if (pdu[i + j] != plmn[j]) continue@search; at = i; break }
        if (at <= 0) return null
        var start = at
        while (start > 0 && pdu[start - 1].toInt().toChar().let { it.isDigit() || it == '+' }) start--
        val number = String(pdu, start, at - start, Charsets.US_ASCII)
        return number.takeIf { n -> n.count { it.isDigit() } >= 3 }
    }

    /** The line put in the sender's conversation; [former] = the SMS app before eumessages, by name, if known. */
    fun mmsLine(former: String?): String =
        "A picture message arrived that eumessages can't show yet. To receive it, ask for it another way, or make " +
            (former ?: "your earlier SMS app") + " the SMS app again (Settings › Text messages) and ask them to send it again."
}
