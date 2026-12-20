package com.eumeter.common

/**
 * EUMETER'S BELL — the rules, free of Android so they can be tested
 * (NotifBellTest), and shared by every app that reads a notification:
 * euhome (whose listener keeps the bell) and eumessages (whose inbox tells
 * a message from an email the same way).
 *
 * Two settings, apart (Jim, 2026-11-18; one owner, 2026-11-20: "eumeter can
 * simply block notifs, and save their content to the bell screen"):
 *
 *  1. KEEPING — the bell holds a history: off / messages (emails only if the
 *     person says so) / everything, calls included. Global across eumeter,
 *     never tied to rooms. Keeping takes nothing away.
 *  2. ONLY IN THE BELL — notifications show nowhere else: always, or while a
 *     room that asks runs its session (eumeter's FamilyContext).
 *
 * A conversation the person set "always through" (eumessages) overrides
 * only-in-the-bell (Jim, 2026-11-20: "always thru convos should override
 * yes"): its notifications stay up, and are still kept in the bell like
 * every other notification that passes while only-in-the-bell ([Through]).
 *
 * Every switch lives in eumeter's Settings ([Settings], pushed to euhome);
 * euhome's notification listener does the keeping and the taking down.
 */
object NotifBell {

    // ── what a notification is ──────────────────────────────────────────────

    const val MESSAGES = 0
    const val EMAILS = 1

    /** Mail apps, for the ones that do not file their notifications under "email". */
    val mailApps = setOf(
        "com.google.android.gm", "com.google.android.gm.lite", "com.fsck.k9", "net.thunderbird.android", "eu.faircode.email",
        "com.microsoft.office.outlook", "ch.protonmail.android", "com.samsung.android.email.provider", "de.tutao.tutanota",
        "com.yahoo.mobile.client.android.mail", "me.bluemail.mail", "com.fastmail.app", "com.readdle.spark", "org.kman.AquaMail",
        "de.gmx.mobile.android.mail", "de.web.mobile.android.mail", "com.ninefolders.hd3", "com.android.email",
    )

    /** Mail or message: what the notification files itself under, else what the app is. A chat inside a mail app says "msg" and is a message. */
    fun kind(pkg: String, category: String?): Int = when {
        category == "email" -> EMAILS
        category == "msg" -> MESSAGES
        pkg in mailApps -> EMAILS
        else -> MESSAGES
    }

    /**
     * What a notification says about itself — the few facts the rules read.
     * Built from a StatusBarNotification by the app that has one.
     */
    data class Facts(
        val pkg: String,
        val category: String? = null,
        val ongoing: Boolean = false,
        val clearable: Boolean = true,
        val foreground: Boolean = false,
        val groupSummary: Boolean = false,
        val fullScreen: Boolean = false,
        val mediaSession: Boolean = false,
        /** Drawn in the system's messaging layout (every chat app does). */
        val messagingStyle: Boolean = false,
        /** From a conversation the person set "always through" ([Through]): never taken down. */
        val through: Boolean = false,
    )

    /** Categories that are never a message, whatever their layout. */
    private val NOT_MESSAGES = setOf("call", "missed_call", "transport", "progress", "service", "alarm")

    /**
     * A message (or an email): drawn as a conversation, filed under "message"
     * or "email", or from a mail app. Never a group's summary ("5 new
     * messages") or anything ongoing (a call, a sync).
     */
    fun isMessage(f: Facts): Boolean {
        if (f.ongoing || f.groupSummary || f.category in NOT_MESSAGES) return false
        return f.messagingStyle || f.category == "msg" || f.category == "email" || f.pkg in mailApps
    }

    /** Calls, alarms and the like: said once, worth keeping even when ongoing. */
    private val TELLS = setOf("call", "missed_call", "alarm", "reminder", "event")
    /** What merely runs. */
    private val RUNS = setOf("navigation", "transport", "progress", "service", "sys", "stopwatch", "location_sharing")

    /**
     * Worth keeping in the bell: anything that says something once — calls
     * and alarms included — but not what merely runs (media, navigation,
     * progress, a service's standing notification) or a group's summary.
     */
    fun keepable(f: Facts): Boolean {
        if (f.groupSummary) return false
        if (f.category in TELLS) return true
        if (f.ongoing || f.foreground) return false
        if (f.category in RUNS) return false
        if (f.mediaSession) return false
        return true
    }

    /** Never taken down, whatever "only in the bell" says. */
    private val NEVER_TAKEN = setOf(
        "call", "missed_call", "alarm", "navigation", "transport", "progress", "service", "sys", "stopwatch", "location_sharing",
    )

    /**
     * May be taken down while only-in-the-bell: never calls, alarms, timers,
     * navigation, media, anything still running or wanting the whole screen.
     * A group's summary goes when it is plain (its children are what count).
     */
    fun takeable(f: Facts): Boolean {
        if (f.through) return false
        if (f.ongoing || !f.clearable || f.fullScreen) return false
        if (f.groupSummary) return !f.foreground
        if (f.foreground) return false
        if (f.category in NEVER_TAKEN) return false
        if (f.mediaSession) return false
        return true
    }

    // ── "always through" conversations ───────────────────────────────────────

    /**
     * WHICH CONVERSATIONS ARE ALWAYS THROUGH, as eumessages names them: its
     * conversation key is the notification's shortcut id, else "t:" + the
     * conversation's title (InboxService.parse). eumessages hands the list
     * over (`through` on its family seam: [format]); the listener matches a
     * notification against it with [matches]. eumessages' OWN notification
     * of such a conversation carries [EXTRA] instead.
     */
    object Through {
        /** Set (true) on eumessages' own notification of an always-through conversation. */
        const val EXTRA = "com.eumeter.ALWAYS_THROUGH"

        /** The seam method eumessages answers: `keys` = [format]'s text. */
        const val METHOD = "through"
        const val KEY_KEYS = "keys"

        private val countSuffix = Regex("""\s*\(\d+ [^)]+\)$""")

        /** One conversation's identity: its app and eumessages' key for it. */
        fun id(pkg: String, key: String): String = "$pkg\u0000$key"

        /** The keys a notification may stand for: its shortcut id, else "t:" + its conversation title or its title ("Ana (3 messages)" counts as "Ana"). */
        fun keysOf(shortcutId: String?, conversationTitle: String?, title: String?): List<String> = buildList {
            if (!shortcutId.isNullOrBlank()) add(shortcutId)
            for (t in listOf(conversationTitle, title)) {
                val clean = t?.trim()?.replace(countSuffix, "")?.takeIf { it.isNotEmpty() } ?: continue
                add("t:$clean")
            }
        }.distinct()

        /** Is this notification from an always-through conversation? */
        fun matches(through: Set<String>, pkg: String, shortcutId: String?, conversationTitle: String?, title: String?): Boolean =
            through.isNotEmpty() && keysOf(shortcutId, conversationTitle, title).any { id(pkg, it) in through }

        /** The list as one text for the seam: one "pkg<TAB>key" per line. */
        fun format(convs: Collection<Pair<String, String>>): String =
            convs.filter { (p, k) -> p.isNotBlank() && k.isNotBlank() && '\n' !in p + k && '\t' !in p }
                .joinToString("\n") { (p, k) -> "$p\t$k" }

        /** [format]'s text back as ids ([id]); anything malformed is dropped. */
        fun parse(text: String?): Set<String> =
            text.orEmpty().lineSequence().mapNotNull { l -> l.split('\t', limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() && it[1].isNotBlank() }?.let { id(it[0], it[1]) } }.toSet()
    }

    // ── the settings ─────────────────────────────────────────────────────────

    const val KEEP_OFF = "off"
    const val KEEP_MESSAGES = "messages"
    const val KEEP_ALL = "all"

    /**
     * eumeter's switches, as euhome is told them. Device behaviour, not the
     * record: kept on the phone by eumeter, pushed to euhome whenever they
     * change and on every read of the bell, kept by euhome so it acts on them
     * while eumeter isn't running.
     */
    data class Settings(
        /** [KEEP_OFF] | [KEEP_MESSAGES] | [KEEP_ALL]. */
        val keep: String = KEEP_OFF,
        /** With [KEEP_MESSAGES]: emails count as messages. */
        val emails: Boolean = false,
        /** Notifications only in the bell, always. */
        val always: Boolean = false,
        /** The bell wears a count when something new came. Off unless switched on (Jim, 2026-12-20: "just have it silent"). */
        val orb: Boolean = false,
    ) {
        /** One line for the seam: `keep=messages;emails=1;always=0`, and `;orb=1` when it is on. */
        fun format(): String = "keep=$keep;emails=${if (emails) 1 else 0};always=${if (always) 1 else 0}${if (orb) ";orb=1" else ""}"

        companion object {
            val DEFAULT = Settings()

            /** Reads [format]'s line; anything unknown or missing is its default. */
            fun parse(text: String?): Settings {
                if (text.isNullOrBlank()) return DEFAULT
                val m = text.split(';').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() } }.toMap()
                val keep = m["keep"]?.takeIf { it in setOf(KEEP_OFF, KEEP_MESSAGES, KEEP_ALL) } ?: KEEP_OFF
                return Settings(keep, m["emails"] == "1", m["always"] == "1", m["orb"] == "1")
            }
        }
    }

    /** Only in the bell right now: always, or a room's session asks. */
    fun onlyInBell(s: Settings, roomAsks: Boolean): Boolean = s.always || roomAsks

    /**
     * Is this notification kept in the bell? While only-in-the-bell, all that
     * is keepable is kept (nothing may vanish); otherwise as the person set it.
     */
    fun keeps(s: Settings, onlyInBell: Boolean, f: Facts): Boolean {
        if (!keepable(f)) return false
        if (onlyInBell) return true
        return when (s.keep) {
            KEEP_ALL -> true
            KEEP_MESSAGES -> isMessage(f) && (kind(f.pkg, f.category) != EMAILS || s.emails)
            else -> false
        }
    }

    /** Does the listener need to read notifications' words at all? (Nothing is read while the bell is off.) */
    fun reads(s: Settings, onlyInBell: Boolean): Boolean = onlyInBell || s.keep != KEEP_OFF
}
