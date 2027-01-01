package com.fsck.k9.mail.store.imap

import java.text.Normalizer

/**
 * eumail (layer file; docs/EUMAIL.md §27): the questions a search asks an IMAP server, which upstream's own search does not.
 * Upstream asks TEXT "anna berg", one phrase: a mail from "Berg, Anna" is not found by it. Here every word has to be in
 * the mail, wherever; a person is asked for by every address known to be theirs; and Gmail is asked in Gmail's own way
 * (X-GM-RAW), so that it answers as its pages do.
 */
object EumailImapAsk {
    /** This folder's line: how long its server may say nothing from now on (the next to take the line has the usual again). */
    fun wait(folder: ImapFolder, ms: Int) = (folder as RealImapFolder).eumailLine().setSocketReadTimeout(ms)

    fun cut(folder: ImapFolder) { runCatching { ((folder as RealImapFolder).eumailLine() as? RealImapConnection)?.eumailCut() } }

    /** The server said no to the question or the folder; the line itself is well. */
    fun refused(e: Throwable): Boolean = e is NegativeImapResponseException

    /** Refused for now: more lines than the server allows, or it is busy. (A folder that is not there has other codes.) */
    fun busy(e: Throwable): Boolean = e is NegativeImapResponseException && ResponseCodeExtractor.getResponseCode(e.lastResponse)?.uppercase() in setOf("ALERT", "LIMIT", "UNAVAILABLE", "INUSE", "THROTTLED")

    /**
     * The numbers of the mails that answer, newest number first. [text] false: by who and subject; true: by the mail's text.
     * Null where the text need not be asked for: one whole address, or a server that looked at everything the first time.
     */
    fun find(folder: ImapFolder, words: List<String>, isAddress: Boolean, addresses: List<String>, text: Boolean): List<Long>? {
        val line = (folder as RealImapFolder).eumailLine()
        val gmail = line.hasCapability("X-GM-EXT-1")
        if (text && (gmail || isAddress)) return null
        val question = when {
            // (Gmail knows whole words only, so "wand" finds Wanda by the addresses known to be hers)
            gmail -> listOf("X-GM-RAW ", Said((if (isAddress) words else listOf("(${words.joinToString(" ")})") + addresses)
                .joinToString(" OR ") { if ('@' in it && ' ' !in it && '(' !in it) "from:$it OR to:$it OR cc:$it OR bcc:$it" else it }))
            isAddress -> person(words[0])
            text -> words.flatMapIndexed { i, w -> listOf(if (i > 0) " TEXT " else "TEXT ", Said(w)) }
            else -> {
                val spread = words.flatMapIndexed { i, w ->
                    listOf(if (i > 0) " OR OR OR SUBJECT " else "OR OR OR SUBJECT ", Said(w), " FROM ", Said(w), " TO ", Said(w), " CC ", Said(w))
                }
                addresses.fold(listOf("(") + spread + ")") { all, a -> listOf("OR ") + all + " (" + person(a) + ")" }
            }
        }
        val answer = try {
            ask(line, question)
        } catch (e: NegativeImapResponseException) {
            // a server that will not take letters as they are gets the plain ones: "Zoë" as "Zoe"
            if (question.none { it is Said && !it.plain }) throw e
            ask(line, question.map { if (it is Said) Said(bare(it.words)) else it })
        }
        return SearchResponse.parse(answer).numbers.distinct().sortedDescending()
    }

    /** [uids] by the day the server took each mail in, newest first. */
    fun newestFirst(folder: ImapFolder, uids: List<Long>): List<Long> {
        val asked = uids.take(DATED)
        val at = HashMap<Long, Long>()
        for (r in (folder as RealImapFolder).eumailLine().executeCommandWithIdSet("UID FETCH", "(INTERNALDATE)", asked.toSet())) {
            if (r.isTagged || r.size < 3 || !ImapResponseParser.equalsIgnoreCase(r[1], "FETCH")) continue
            val of = r.getKeyedValue("FETCH") as? ImapList ?: continue
            runCatching { at[of.getKeyedString("UID").toLong()] = of.getKeyedDate("INTERNALDATE").time }
        }
        return asked.sortedByDescending { at[it] ?: 0L } + uids.drop(DATED)
    }

    private fun person(a: String): List<Any> = listOf("OR OR OR FROM ", Said(a), " TO ", Said(a), " CC ", Said(a), " BCC ", Said(a))

    /** What was typed, apart from IMAP's own words. */
    private class Said(val words: String) { val plain = words.all { it.code in 32..126 } }

    private fun bare(words: String) = Normalizer.normalize(words, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").filter { it.code in 32..126 }

    private fun ask(line: ImapConnection, question: List<Any>): List<ImapResponse> {
        if (question.all { it !is Said || it.plain || line.canSendUTF8QuotedStrings() }) {
            return line.executeSimpleCommand("UID SEARCH NOT DELETED " + question.joinToString("") { if (it is Said) ImapUtility.encodeString(it.words) else it.toString() })
        }
        // letters beyond plain ones go as literals: how long, the server's "go on", then the letters
        val parts = ArrayList<String>()
        val now = StringBuilder("UID SEARCH CHARSET UTF-8 NOT DELETED ")
        for (q in question) {
            if (q is Said) { parts += now.append("{${q.words.toByteArray().size}}").toString(); now.setLength(0); now.append(q.words) } else now.append(q)
        }
        parts += now.toString()
        line.sendCommand(parts[0], false)
        val all = ArrayList<ImapResponse>()
        for (next in parts.drop(1) + null) {
            while (true) {
                val r = line.readResponse()
                all += r
                if (r.isContinuationRequested && next != null) { line.sendContinuation(next); break }
                if (r.isTagged) { if (!ImapResponseParser.equalsIgnoreCase(r[0], Responses.OK)) throw NegativeImapResponseException("UID SEARCH", all); return all }
            }
        }
        return all
    }

    private const val DATED = 5000
}
