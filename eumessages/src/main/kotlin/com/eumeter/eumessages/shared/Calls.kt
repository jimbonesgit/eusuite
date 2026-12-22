package com.eumeter.eumessages

/**
 * CALLS ARE ROUTED, NEVER CARRIED (docs/EUMESSAGES_CLIENTS.md "Calls", Jim
 * 2026-11-26). eumessages shows that a call happened or is happening — who,
 * when, ringing, ongoing, missed, a Discord voice channel and who is in it —
 * and takes the person to the app it belongs to at one tap. It never pretends
 * a call is happening inside eumessages: no audio, no "in call" screen of its
 * own, nothing that logs in as the person anywhere.
 *
 * Where a call is read from: the notifications the apps themselves post (the
 * phone's listener, the desktop's notification bus). Nothing is asked of any
 * service; nothing is scraped.
 *
 * ONE ROW PER CALL (the family's data rule: raw rows per occurrence, views
 * summarise). A call is one message row in its conversation, carrying [Call]
 * encoded in the row's `call` column; its words are [line], so the inbox
 * orders calls among messages and search finds them. The same call seen
 * again — ringing, then answered, then gone, then "missed" a moment later —
 * updates its row ([place]); it never becomes several rows.
 *
 * Plain Kotlin, no Android, one copy for the phone and the desktop (CallsTest).
 */
object Calls {
    /** Ringing now (incoming), or calling out and not yet answered. */
    const val RINGING = 1
    /** Under way: answered (or calling out). */
    const val ONGOING = 2
    /** The app said it was missed. */
    const val MISSED = 3
    /** Its notification went: over (answered or not, as far as was seen). */
    const val ENDED = 4
    /** Somebody (or the person) is in a voice channel now (Discord). */
    const val ROOM = 5

    data class Call(
        val state: Int,
        /** The person called out (the app said "Calling…" / "Ringing…"). */
        val out: Boolean = false,
        val video: Boolean = false,
        /** Seen under way after ringing, or with the app's call clock running. */
        val answered: Boolean = false,
        /** Who: the caller, callee or group, as the notification names them. */
        val who: String = "",
        /** A voice channel's name ("General") and the server it is in ("Friends"), as said. */
        val room: String = "",
        val place: String = "",
        /** Who is in the voice channel, as far as the notification says. */
        val people: List<String> = emptyList(),
        /** Where a tap can go when the notification gave it away (https://discord.com/channels/<guild>/<channel>). */
        val link: String = "",
        /** This sighting's identity: app, notification key, when it began. */
        val tok: String = "",
        /** "3 missed calls": how many the app said. */
        val count: Int = 1,
        /** A voice channel (Discord), not a call to somebody. */
        val voice: Boolean = false,
    ) {
        val isRoom get() = voice || state == ROOM
        /** Still going on, as far as eumessages knows (its notification is up). */
        val live get() = state == RINGING || state == ONGOING || state == ROOM
    }

    // ── keeping ─────────────────────────────────────────────────────────────

    private const val FS = '\u001e'
    private const val LS = '\u001f'
    private fun clean(s: String) = s.replace(FS, ' ').replace(LS, ' ')

    /** What the row's `call` column holds. */
    fun encode(c: Call): String = listOf(
        "c1", c.state.toString(), if (c.out) "1" else "0", if (c.video) "1" else "0", if (c.answered) "1" else "0",
        clean(c.who), clean(c.room), clean(c.place), c.people.joinToString(LS.toString()) { clean(it) }, clean(c.link), clean(c.tok), c.count.toString(), if (c.voice) "1" else "0",
    ).joinToString(FS.toString())

    /** Null when [s] is not a call (an ordinary message's row). */
    fun decode(s: String?): Call? {
        if (s.isNullOrEmpty()) return null
        val f = s.split(FS)
        if (f.size < 12 || f[0] != "c1") return null
        return Call(
            state = f[1].toIntOrNull() ?: return null, out = f[2] == "1", video = f[3] == "1", answered = f[4] == "1",
            who = f[5], room = f[6], place = f[7], people = f[8].split(LS).filter { it.isNotBlank() }, link = f[9], tok = f[10], count = f[11].toIntOrNull() ?: 1, voice = f.getOrNull(12) == "1",
        )
    }

    // ── saying ──────────────────────────────────────────────────────────────

    /** The row's words, as the inbox and the thread show them (and search finds). */
    fun line(c: Call): String {
        val kind = if (c.video) "video call" else "voice call"
        if (c.isRoom) {
            val where = listOfNotNull(c.room.ifBlank { null }, c.place.ifBlank { null }?.let { "($it)" }).joinToString(" ")
            val who = if (c.people.isEmpty()) "" else ", with " + c.people.joinToString(", ")
            return (if (c.live) "In a voice channel" else "Was in a voice channel") + (if (where.isNotEmpty()) ": $where" else "") + who
        }
        return when (c.state) {
            RINGING -> if (c.out) "Calling…" else "Incoming $kind"
            ONGOING -> if (c.out && !c.answered) "Calling…" else "On a $kind"
            MISSED -> if (c.count > 1) "${c.count} missed ${kind}s" else "Missed $kind"
            else -> when {
                c.answered -> (if (c.out) "Outgoing " else "") + kind.replaceFirstChar { it.uppercase() }
                c.out -> "Outgoing $kind, not answered"
                else -> "Incoming $kind, ended"
            }
        }
    }

    // ── reading a notification ──────────────────────────────────────────────

    /**
     * One notification, as plain fields (the phone's listener and the desktop's bus fill them in).
     * [callType] = Android's CallStyle type (1 incoming, 2 ongoing, 3 screening; 0 = not said).
     */
    class Seen(
        val pkg: String,
        val category: String? = null,
        val template: String? = null,
        val callType: Int = 0,
        val ongoing: Boolean = false,
        val title: String = "",
        val text: String = "",
        val subText: String = "",
        /** CallStyle's own person: their name and address (tel:…), the surest "who". */
        val person: String? = null,
        val personUri: String? = null,
        val actions: List<String> = emptyList(),
        val hasAnswer: Boolean = false,
        val hasHangUp: Boolean = false,
        val chronometer: Boolean = false,
        val channel: String? = null,
        /** Every other string the notification carries (tag, shortcut, group, extras): only searched for a channel link. */
        val more: List<String> = emptyList(),
        val key: String = "",
        val begin: Long = 0,
    )

    const val DISCORD = "com.discord"
    val WHATSAPP = setOf("com.whatsapp", "com.whatsapp.w4b")
    const val SIGNAL_PKG = "org.thoughtcrime.securesms"
    const val TELEGRAM = "org.telegram.messenger"

    /** The phone's own line: its dialer / in-call screen, by any maker. */
    fun isPhoneLine(pkg: String): Boolean = pkg in setOf("com.android.phone", "com.android.server.telecom") ||
        "dialer" in pkg.lowercase() || "incallui" in pkg.lowercase() || pkg.endsWith(".contacts.dialer")

    private val missedPhrase = Regex("""^(?:(\d+)\s+)?missed\s+(?:(?:voice|video|whatsapp|signal|telegram|discord|group)\s+)*calls?(?:\s+from\s+.+)?$|^appels?\s+manqu[ée]s?|^(?:verpasste[rn]?|entgangene[rn]?)\s+(?:sprach|video)?anruf|不在着信""", RegexOption.IGNORE_CASE)
    private val countIn = Regex("""^(\d+)\s+missed""", RegexOption.IGNORE_CASE)
    /** A title or text that only says "a call", naming nobody ("Incoming voice call", "Ongoing call", "WhatsApp video call"). */
    private val callPhrase = Regex("""^(?:incoming|ongoing|outgoing|missed|current|active|declined|ended|whatsapp|signal|telegram|discord|group|\d+)?\s*(?:voice\s+|video\s+|whatsapp\s+|signal\s+|group\s+)*(?:call|calls|calling…?|calling\.\.\.|ringing…?|ringing\.\.\.|call ended|on hold)(?:\s+(?:ended|in progress|from\s+.*))?$|^(?:anruf|eingehender\s+anruf|appel(?:\s+entrant)?|着信)$""", RegexOption.IGNORE_CASE)
    private val outWords = Regex("""^(?:calling|ringing|outgoing|dialing|dialling)\b""", RegexOption.IGNORE_CASE)
    private val videoWord = Regex("""\bvideo\b|\bvidéo\b|ビデオ""", RegexOption.IGNORE_CASE)
    private val answerWords = setOf("answer", "accept", "join", "pick up", "annehmen", "répondre", "accepter", "応答")
    private val hangUpWords = setOf("hang up", "end call", "end", "leave", "disconnect", "auflegen", "raccrocher")
    private val phoneLike = Regex("""^[+(]?[\d\s().-]{6,}$""")

    /**
     * The words in which Discord tells of a voice channel: its own "Voice Connected" line, or somebody being in,
     * joining or streaming in one — a presence verb AND a voice word, and never a question (on the desktop,
     * where no messaging layout tells a message apart, "are you in voice?" is somebody's words, not a channel).
     */
    private val roomSaid = Regex("""voice\s+connected""", RegexOption.IGNORE_CASE)
    private val roomPresence = Regex("""\b(?:is|are|joined|has\s+joined|have\s+joined|started|is\s+now|are\s+now)\b""", RegexOption.IGNORE_CASE)
    private val roomWord = Regex("""\bvoice\b|\bstage\b|\bstreaming\b|\bgo(?:ing)?\s+live\b|\bis\s+live\b""", RegexOption.IGNORE_CASE)
    private fun saysRoom(s: String) = roomSaid.containsMatchIn(s) || ('?' !in s && roomPresence.containsMatchIn(s) && roomWord.containsMatchIn(s) && Regex("""\s+in\s+\S""").containsMatchIn(s))

    private fun isCallPhrase(s: String) = s.isNotBlank() && callPhrase.matches(s.trim())

    /** A channel link anywhere in the notification: https://discord.com/channels/<guild or @me>/<channel>. */
    fun discordLink(vararg texts: String?): String = texts.firstNotNullOfOrNull { t ->
        t?.let { Regex("""https?://(?:ptb\.|canary\.)?discord(?:app)?\.com/channels/(\d{15,21}|@me)/(\d{15,21})""").find(it) }
    }?.let { "https://discord.com/channels/${it.groupValues[1]}/${it.groupValues[2]}" }.orEmpty()

    /**
     * Is this notification a call (or a voice channel), and which? Null = it is not one: a message, or anything else.
     * A chat message that MENTIONS a call ("I missed your call") is never read as one: a call is known by what the
     * app files it under (the call categories, the call layout, a "missed calls" channel), or by a title or text
     * that is nothing but the call's own words, outside the messaging layout.
     */
    fun read(s: Seen, appLabel: String = ""): Call? {
        val messaging = s.template?.endsWith("MessagingStyle") == true
        val callStyle = s.template?.endsWith("CallStyle") == true
        val cat = s.category
        val title = s.title.trim(); val text = s.text.trim()
        val tok = s.pkg + "|" + s.key + "|" + s.begin
        val channel = s.channel.orEmpty().lowercase()
        val link = discordLink(text, title, s.subText, *s.more.toTypedArray())

        // A DISCORD VOICE CHANNEL: who is in it and where, only as far as its notification says
        if (s.pkg == DISCORD && !messaging && cat != "call" && !callStyle && (saysRoom(title) || saysRoom(text))) {
            return room(title, text, s.subText, link, tok)
        }

        val missed = cat == "missed_call" || "missed" in channel || (!messaging && (missedPhrase.containsMatchIn(title) || missedPhrase.containsMatchIn(text)))
        val callish = missed || cat == "call" || callStyle || s.callType > 0 ||
            (!messaging && ("call" in channel && "callback" !in channel) && (isCallPhrase(title) || isCallPhrase(text) || s.hasAnswer || s.hasHangUp)) ||
            (!messaging && (isCallPhrase(title) || isCallPhrase(text)) && (s.ongoing || s.hasAnswer || s.hasHangUp || isPhoneLine(s.pkg) || s.pkg in WHATSAPP || s.pkg == SIGNAL_PKG || s.pkg == TELEGRAM || s.pkg == DISCORD))
        if (!callish || messaging && !callStyle && cat != "call" && cat != "missed_call") return null

        val answer = s.hasAnswer || s.actions.any { it.trim().lowercase() in answerWords }
        val hangUp = s.hasHangUp || s.actions.any { it.trim().lowercase() in hangUpWords }
        val words = "$title $text"
        val video = videoWord.containsMatchIn(words) || "video" in channel
        val out = !answer && (outWords.containsMatchIn(text) || outWords.containsMatchIn(title))
        val state = when {
            missed -> MISSED
            answer || s.callType == 1 || s.callType == 3 -> RINGING
            s.callType == 2 || hangUp || s.chronometer || s.ongoing -> ONGOING
            else -> ENDED
        }
        val answered = state == ONGOING && (!out || s.chronometer)
        // who: the call's own person; else the title, unless it only says "a call" (then the text names them)
        val who = s.person?.trim()?.takeIf { it.isNotEmpty() }
            ?: listOf(title, text).map { it.replace(Regex("""^(?:\d+\s+)?missed\s+(?:voice\s+|video\s+)?calls?\s+from\s+""", RegexOption.IGNORE_CASE), "").trim() }
                .firstOrNull { it.isNotEmpty() && !isCallPhrase(it) && !missedPhrase.containsMatchIn(it) && !it.equals(appLabel, ignoreCase = true) && it.length <= 80 }
            ?: return null
        val count = if (state == MISSED) (countIn.find(text) ?: countIn.find(title))?.groupValues?.get(1)?.toIntOrNull() ?: 1 else 1
        return Call(state, out = out && state != MISSED, video = video, answered = answered, who = who, link = link, tok = tok, count = count)
    }

    /** The number a call came from, where the notification gives it away (tel: address, or a title that is a number). */
    fun number(s: Seen, c: Call): String =
        s.personUri?.takeIf { it.startsWith("tel:") }?.removePrefix("tel:")?.filter { it.isDigit() || it == '+' }
            ?: c.who.takeIf { phoneLike.matches(it) && it.count(Char::isDigit) >= 6 }?.filter { it.isDigit() || it == '+' }
            ?: ""

    private fun room(title: String, text: String, subText: String, link: String, tok: String): Call {
        // "Voice Connected" (the person's own presence): the text names the channel ("General / Friends")
        if (Regex("""voice\s+connected""", RegexOption.IGNORE_CASE).containsMatchIn(title)) {
            val (r, p) = splitPlace(text)
            return Call(ROOM, who = "You", room = r, place = p.ifBlank { subText }, people = listOf("You"), link = link, tok = tok, voice = true)
        }
        // "<people> is / are in <channel>", "<who> joined voice in <channel>", "<who> started streaming in <channel>"
        val line = if (saysRoom(text)) text else title
        val m = Regex("""^(.+?)\s+(?:is|are|joined|started|has\s+joined|have\s+joined)\b.*\s+in\s+(.+?)\s*[.!]?$""", RegexOption.IGNORE_CASE).find(line)
        val people = m?.groupValues?.get(1)?.let(::names).orEmpty()
        val (r, p) = m?.groupValues?.get(2)?.let(::splitPlace) ?: ("" to "")
        val place = p.ifBlank { subText.ifBlank { if (line == text && title.isNotBlank() && !saysRoom(title)) title else "" } }
        return Call(ROOM, who = people.firstOrNull().orEmpty(), room = r, place = place, people = people, link = link, tok = tok, voice = true)
    }

    /** "General / Friends", "#General (Friends)", "General in Friends" → channel and server. */
    private fun splitPlace(s: String): Pair<String, String> {
        val t = s.trim().removePrefix("#").trim()
        Regex("""^(.+?)\s*(?:/|—|–|\|| in | on )\s*(.+)$""").find(t)?.let { return it.groupValues[1].trim().removePrefix("#") to it.groupValues[2].trim() }
        Regex("""^(.+?)\s*\((.+)\)$""").find(t)?.let { return it.groupValues[1].trim() to it.groupValues[2].trim() }
        return t to ""
    }

    /** "Ana, Ben and 2 others" → Ana, Ben (a count of others names nobody). */
    private fun names(s: String): List<String> = s.split(Regex(""",\s*|\s+and\s+|\s*&\s*"""))
        .map { it.trim() }.filter { it.isNotEmpty() && !Regex("""^\d+\s+others?$|^others$""", RegexOption.IGNORE_CASE).matches(it) }

    // ── one row per call ────────────────────────────────────────────────────

    /** A call row already held in the conversation: its row id, its time (when the call began), its call. */
    class Kept(val id: Long, val time: Long, val call: Call)

    /** What to do with a sighting: update row [update] (or write a new row when null) to [call]. */
    data class Place(val update: Long?, val call: Call)

    /** A call seen ringing turns into the call under way, or "missed", within this long of its start. */
    const val FOLLOWS = 3 * 60_000L

    /**
     * Where a sighting [c] at [at] lands among the conversation's call rows [kept] (newest first is not assumed):
     *  - the same notification again (same [Call.tok]): that row, updated;
     *  - a call still under way, seen again under another notification: that row;
     *  - the call that rang (or rang and went unanswered) moments ago, now under way or "missed": that row;
     *  - the same voice channel seen again while it is up: that row;
     *  - anything else: a new row. A missed-call notice after a call that WAS answered is another call.
     */
    fun place(kept: List<Kept>, c: Call, at: Long): Place {
        kept.firstOrNull { it.call.tok == c.tok }?.let { return Place(it.id, merge(it.call, c)) }
        val latest = kept.maxByOrNull { it.time } ?: return Place(null, c)
        val p = latest.call
        val near = at - latest.time in -10_000L..FOLLOWS
        val follows = when {
            // the same notification, posted again with another clock (an app restamps it): the same call while it lasts
            p.live && p.tok.substringBeforeLast('|') == c.tok.substringBeforeLast('|') && p.isRoom == c.isRoom -> true
            c.isRoom || p.isRoom -> c.isRoom && p.isRoom && p.live && c.room == p.room && c.place == p.place
            p.state == ONGOING -> c.state == ONGOING || c.state == ENDED
            p.state == RINGING -> near && c.state != RINGING
            p.state == ENDED && !p.answered && !p.out -> near && (c.state == MISSED || c.state == ONGOING)
            else -> false
        }
        return if (follows) Place(latest.id, merge(p, c)) else Place(null, c)
    }

    /** The call as now known: what was seen before, told more by [c]. */
    fun merge(p: Call, c: Call): Call = c.copy(
        out = if (p.state == RINGING && !p.out) false else p.out || c.out,
        video = p.video || c.video,
        voice = p.voice || c.voice,
        answered = p.answered || c.answered,
        who = c.who.ifBlank { p.who },
        room = c.room.ifBlank { p.room }, place = c.place.ifBlank { p.place },
        people = c.people.ifEmpty { p.people },
        link = c.link.ifBlank { p.link },
        count = maxOf(p.count, c.count),
    )

    /** Its notification went: what that says of the call. A missed call stays missed; anything still going is over. */
    fun ended(c: Call): Call = when (c.state) {
        RINGING, ONGOING -> c.copy(state = ENDED)
        ROOM -> c.copy(state = ENDED, voice = true)
        else -> c
    }

    /** Should this sighting count as news (unread)? A call the person missed; nothing else (the app rings for itself). */
    fun isNews(before: Call?, now: Call): Boolean = now.state == MISSED && before?.state != MISSED

    // ── where a tap goes ────────────────────────────────────────────────────

    /**
     * A door into the owning app: [uri] to open, whether it [starts] the call itself (or only opens the chat or the
     * dialer), the button's [label], and the [honest] line said under it when it does less than the label could suggest.
     */
    data class Way(val uri: String, val starts: Boolean, val label: String, val honest: String = "")

    /**
     * Calling back, or starting a call, by the app's own public links — where they exist:
     *  - the phone's line: `tel:` opens the dialer with the number ready; the person presses call there;
     *  - WhatsApp: `https://wa.me/<number>` opens the chat. WhatsApp publishes no link that starts a call;
     *  - Signal: `sgnl://signal.me/#p/+<number>` opens the chat. Signal has no link that starts a call either;
     *  - Telegram: `tg://resolve?phone=<number>` opens the chat (when the person lets their number be found);
     *  - Discord: the channel's own address, when it is known.
     * (On the phone, a contact's own "Voice call in WhatsApp / Signal" entry DOES start the call; that needs the
     * address book and is tried first there — Contacts.actions.)
     */
    fun callBack(pkg: String, addr: String, c: Call? = null): Way? {
        val digits = addr.filter { it.isDigit() }
        return when {
            c?.link?.isNotBlank() == true -> Way(c.link, false, "Open in Discord")
            isPhoneLine(pkg) && digits.length >= 3 -> Way("tel:" + addr.filter { it.isDigit() || it == '+' }, false, "Call back", "Opens the phone app with the number ready: the call starts when you press call there.")
            pkg in WHATSAPP && digits.length >= 7 -> Way("https://wa.me/$digits", false, "Open chat in WhatsApp", "WhatsApp has no public link that starts a call: this opens the chat, and its call button is at the top.")
            pkg == SIGNAL_PKG && digits.length >= 7 -> Way("sgnl://signal.me/#p/+$digits", false, "Open chat in Signal", "Signal has no link that starts a call: this opens the chat, and its call button is at the top.")
            pkg == TELEGRAM && digits.length >= 7 -> Way("tg://resolve?phone=$digits", false, "Open chat in Telegram", "Telegram has no public link that starts a call: this opens the chat (if the number can be found there).")
            else -> null
        }
    }

    /**
     * The same door on the computer, where the program is often a web page: WhatsApp Web's own chat address,
     * Discord's channel address. Null = only raising the program's window can be done.
     */
    fun deskWay(pkg: String, addr: String, c: Call?): Way? {
        val digits = addr.filter { it.isDigit() }
        return when {
            c?.link?.isNotBlank() == true -> Way(c.link, false, "Open in Discord")
            pkg in WHATSAPP && digits.length >= 7 -> Way("https://web.whatsapp.com/send/?phone=$digits", false, "Open chat in WhatsApp", "WhatsApp has no link that starts a call: this opens the chat (calls start from the WhatsApp program, not the web page).")
            pkg == SIGNAL_PKG && digits.length >= 7 -> Way("sgnl://signal.me/#p/+$digits", false, "Open chat in Signal", "Signal has no link that starts a call: this opens the chat, and its call button is at the top.")
            else -> null
        }
    }
}
