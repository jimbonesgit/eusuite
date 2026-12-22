package com.eumeter.eumessages.desktop

import com.eumeter.eumessages.Calls

import org.json.JSONArray
import org.json.JSONObject
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

/** One notification as a program handed it to the desktop. */
data class Note(
    val app: String, val summary: String, val body: String,
    /** Who sent it on the bus (":1.234") and the call's number: the pair its answer (the notification's id) comes back under. */
    val sender: String, val cookie: Long,
    /** The program's desktop entry and picture, when it named them. */
    val entry: String = "", val iconPath: String = "", val image: BufferedImage? = null,
    /** The program behind it, once looked up (its executable's path). */
    val exe: String = "",
    /** What it says about itself (freedesktop hints): its category, urgency (2 = critical), whether it stays. Read by the bell. */
    val category: String = "", val urgency: Int = 1, val resident: Boolean = false,
    /** The id of the program's earlier notification this one replaces (0 = a new one), and its buttons' words. */
    val replaces: Long = 0, val actions: List<String> = emptyList(),
)

/** What a notification's program is, to eumessages. */
data class Src(val pkg: String, val label: String, val browser: Boolean = false)

/**
 * WHICH PROGRAM IS WHAT. Only programs known to carry messages are taken in
 * by themselves; any other program that notifies is merely listed by name in
 * Settings (none of its text is kept) until the person switches it on.
 * Where the phone has the same service, its id there is used here too.
 */
object Sources {
    const val SIGNAL = "org.thoughtcrime.securesms"
    const val WHATSAPP = "com.whatsapp"

    private val labels = linkedMapOf(
        SIGNAL to "Signal", WHATSAPP to "WhatsApp", "org.telegram.messenger" to "Telegram", "com.facebook.orca" to "Messenger",
        "com.discord" to "Discord", "com.Slack" to "Slack", "im.vector.app" to "Element", "desktop:thunderbird" to "Thunderbird",
        "com.google.android.gm" to "Gmail", "com.microsoft.office.outlook" to "Outlook", "com.microsoft.teams" to "Teams",
        "com.google.android.apps.messaging" to "Messages", "com.instagram.android" to "Instagram",
    )
    /** A web messenger by the address its tab notifies from. */
    private val sites = mapOf(
        "web.whatsapp.com" to WHATSAPP, "web.telegram.org" to "org.telegram.messenger", "www.messenger.com" to "com.facebook.orca", "messenger.com" to "com.facebook.orca",
        "discord.com" to "com.discord", "app.slack.com" to "com.Slack", "app.element.io" to "im.vector.app", "mail.google.com" to "com.google.android.gm",
        "outlook.live.com" to "com.microsoft.office.outlook", "outlook.office.com" to "com.microsoft.office.outlook", "teams.microsoft.com" to "com.microsoft.teams",
        "messages.google.com" to "com.google.android.apps.messaging", "www.instagram.com" to "com.instagram.android",
    )
    /** What a browser's notifications can be said to be, in the order offered. */
    val browserChoices = listOf(WHATSAPP, "org.telegram.messenger", "com.facebook.orca", "com.discord", "com.Slack", "im.vector.app", "com.google.android.gm")

    /** Names the phone uses for its apps, learnt over the link. */
    val learnt = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun label(pkg: String): String = labels[pkg] ?: learnt[pkg] ?: pkg.substringAfter(':')
    /** The address a web messenger lives at (its own page), when it is one: "https://web.whatsapp.com/". */
    fun siteOf(pkg: String): String? = sites.entries.filter { it.value == pkg }.minByOrNull { if (it.key.startsWith("www.")) 1 else 0 }?.key?.let { "https://$it/" }

    private fun exeName(exe: String) = exe.substringAfterLast('/').lowercase()
    fun isBrowser(n: Note): Boolean {
        val e = exeName(n.exe); val a = n.app.lowercase()
        return listOf("firefox", "chrome", "chromium", "brave", "vivaldi", "opera", "msedge", "epiphany", "librewolf").any { e.startsWith(it) || a.contains(it) } ||
            a.contains("eubrowser") || a.contains("mozilla") || a.contains("edge")
    }
    /** What a browser is called: eubrowser is a Firefox by its executable, and itself by where it lives. */
    fun browserName(n: Note): String = when {
        "/eubrowser/" in n.exe -> "eubrowser"
        n.app.isNotBlank() -> n.app
        else -> exeName(n.exe)
    }

    /** The address a browser wrote above the message (Chrome does; with or without a link round it), and the message without it. */
    fun splitSite(body: String): Pair<String?, String> {
        val first = body.substringBefore('\n').trim()
        val host = Regex("""^(?:<a href="[^"]*">)?([a-z0-9][a-z0-9.-]*\.[a-z]{2,})(?:</a>)?$""").find(first)?.groupValues?.get(1)
        return if (host != null && '\n' in body) host to body.substringAfter('\n').trimStart('\n') else null to body
    }

    /**
     * [chosen] = what the person said a browser's notifications are (by the
     * browser's name), [included] = other programs they switched on.
     */
    fun identify(n: Note, chosen: (String) -> String?, included: (String) -> Boolean): Src? {
        val a = n.app.lowercase(); val e = exeName(n.exe); val d = n.entry.lowercase()
        fun known(pkg: String) = Src(pkg, label(pkg))
        if (a == "signal" || e.startsWith("signal-desktop") || d.startsWith("signal")) return known(SIGNAL)
        if (isBrowser(n)) {
            val site = splitSite(n.body).first
            if (site != null) return sites[site]?.let { Src(it, label(it), browser = true) } ?: Src("web:$site", site, browser = true).takeIf { included(it.pkg) }
            return chosen(browserName(n))?.let { Src(it, label(it), browser = true) }
        }
        if ("telegram" in a || "telegram" in e) return known("org.telegram.messenger")
        if ("thunderbird" in a || "thunderbird" in e || "thunderbird" in d) return known("desktop:thunderbird")
        if (a == "element" || e.startsWith("element-desktop")) return known("im.vector.app")
        if (a == "slack" || e == "slack") return known("com.Slack")
        if (a == "discord" || e.startsWith("discord")) return known("com.discord")
        if ("whatsapp" in a || "whatsapp" in e || "whatsapp" in d) return known(WHATSAPP)   // a wrapper window round WhatsApp Web
        // the family's own notifications (eumeter's reminders, eusync's notes) are never messages, even if switched on
        if (com.eumeter.common.EuApps.ALL.any { it.name == a || it.name == e }) return null
        val other = "desktop:" + n.app.ifBlank { e }.lowercase()
        return Src(other, n.app.ifBlank { e }).takeIf { included(other) }
    }

    /** The name another program is listed under until the person switches it on. */
    fun otherName(n: Note): String = if (isBrowser(n)) browserName(n) else n.app.ifBlank { exeName(n.exe) }
}

/** Turning what a notification says into a conversation and a message. */
object Parse {
    private val entities = mapOf("&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&apos;" to "'", "&#39;" to "'", "&nbsp;" to " ")

    /** Notification text may carry light markup; what the person reads is the text. */
    fun plain(s: String): String {
        var t = s.replace(Regex("""</?(?:b|i|u|a|tt)(?:\s[^>]*)?>""", RegexOption.IGNORE_CASE), "").replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        if ('&' in t) for ((k, v) in entities) t = t.replace(k, v)
        return t.trim()
    }

    /** True when the program posted that there IS a message without saying what (a privacy setting of its own). */
    fun withheld(src: Src, n: Note): Boolean =
        src.pkg == Sources.SIGNAL && (n.summary.equals("Signal", true) || n.body.equals("New message", true) && n.summary.isBlank())

    /**
     * [isGroup] = whether the conversation of that name is already known to
     * be a group (the person can say so): only then is "Name: text" read as
     * a sender and their words, because a message between two people may
     * itself begin "Dinner: 7pm".
     */
    const val NOT_A_MESSAGE = "It had no title or no text, so it was not taken as a message."

    /** How a notification described itself, WITHOUT its words: the program, its title, and only how long its text was. */
    fun describe(n: Note): String = buildString {
        append("program: ").append(n.app.ifBlank { "(unnamed)" }).append('\n')
        if (n.entry.isNotBlank()) append("desktop entry: ").append(n.entry).append('\n')
        if (n.category.isNotBlank()) append("category: ").append(n.category).append('\n')
        append("title: ").append(n.summary).append('\n')
        append("text: ").append(n.body.length).append(" characters")
    }

    fun parse(src: Src, n: Note, now: Long, isGroup: (String) -> Boolean): Parsed? {
        var title = plain(n.summary)
        var text = plain(if (src.browser) Sources.splitSite(n.body).second else n.body)
        if (title.isBlank() || text.isBlank()) return null
        var sender = title
        var group = false
        if (src.pkg == Sources.SIGNAL && " in " in title) {
            // Signal names a group message "<who> in <group>"
            sender = title.substringBefore(" in "); title = title.substringAfter(" in "); group = true
        } else if (isGroup(title)) {
            group = true
            val who = text.substringBefore(": ", "")
            if (who.isNotBlank() && who.length <= 40 && '\n' !in who) { sender = who; text = text.substringAfter(": ") } else sender = ""
        }
        val raw = buildString {
            append("program: ").append(n.app).append('\n')
            if (n.exe.isNotBlank()) append("executable: ").append(n.exe).append('\n')
            if (n.entry.isNotBlank()) append("desktop entry: ").append(n.entry).append('\n')
            append("title: ").append(n.summary).append('\n')
            append("text: ").append(n.body)
        }
        return Parsed("t:$title", title, group, styled = true, messages = listOf(Incoming(sender, text, now, false)), raw = raw)
    }

    /**
     * A notification's fields as the shared Calls rules read them. The freedesktop call categories say most
     * ("call.incoming", "call.unanswered", "call.ended"); otherwise the words, the buttons, and how the
     * program shows it (a resident or critical notification stands for one still going) decide.
     */
    fun callSeen(src: Src, n: Note, key: String, now: Long): com.eumeter.eumessages.Calls.Seen {
        val cat = n.category.lowercase()
        return com.eumeter.eumessages.Calls.Seen(
            pkg = src.pkg,
            category = when { cat == "call.unanswered" -> "missed_call"; cat.startsWith("call") -> "call"; else -> null },
            callType = when (cat) { "call.incoming" -> 1; else -> 0 },
            ongoing = n.resident || n.urgency == 2 && cat.startsWith("call") && cat != "call.ended" && cat != "call.unanswered",
            title = plain(n.summary), text = plain(if (src.browser) Sources.splitSite(n.body).second else n.body),
            actions = n.actions, key = key, begin = now, more = listOf(n.body),
        )
    }

    // org.freedesktop.Notifications NotificationClosed reasons
    const val CLOSED_EXPIRED = 1
    const val CLOSED_DISMISSED = 2
    const val CLOSED_BY_CALL = 3
    const val CLOSED_UNDEFINED = 4

    /**
     * READ THERE, on the desktop: a program's notification closed by a CloseNotification call — the program
     * withdrawing it (the chat was opened in its window, or read on another device) — is reading.
     * Dismissed by the person, run out, or "undefined" is not; nor is eumessages' own closing ([ours]: taking the
     * program's notification over, or the person reading it here). A program that closes the old notification to
     * post a NEW message ([newsSince] at or after [closedAt]) has read nothing.
     *
     * [closedAt] and [newsSince] are PLACES IN THE ORDER the bus told things in (Bus.order), not clock times: a
     * message and the closing of its notification can fall in the same millisecond, where a clock cannot say
     * which came first and the closing was taken for "closed to post a new one" (2026-12-22: read there was
     * missed, and a test failed one run in three).
     */
    fun closedReads(reason: Int, ours: Boolean, closedAt: Long, newsSince: Long?): Boolean =
        !ours && reason == CLOSED_BY_CALL && (newsSince == null || newsSince < closedAt)
}

/**
 * THE LISTENER. Every program that wants to show the person something hands
 * it to the session's notification service; a monitor on the person's own
 * session bus sees those hand-overs as they pass (`busctl monitor`, which
 * every systemd desktop has). Nothing is asked of any program or service,
 * nothing is sent anywhere: it is the same text the desktop is about to
 * show. Reading stops when eumessages does.
 */
class Bus(private val store: Store, private val only: String? = System.getProperty("eumessages.only")) {

    @Volatile private var proc: Process? = null
    @Volatile var listening = false; private set
    /** Why it is not listening, in words for the person; "" while it is. */
    @Volatile var trouble = ""; private set
    /** A click on eumessages' own notification: the conversation to show. */
    @Volatile var onOpen: ((Long) -> Unit)? = null
    /** Eumeter's bell (Bell.kt): every notification passes it first. */
    @Volatile var bell: DeskBellKeeper? = null
    /** Notify calls the bell takes down, waiting for the id the desktop gives them. */
    private val bellTake = ConcurrentHashMap.newKeySet<String>()
    /** Sources somebody better placed is carrying right now (the linked phone): their desktop notifications are then not taken in twice. */
    @Volatile var carried: (String) -> Boolean = { false }

    /** Notify calls still waiting for their answer: (sender, cookie) → conversation. */
    private val awaiting = ConcurrentHashMap<String, Long>()
    /** The program's own notification per conversation, as its id on the desktop. */
    private val theirs = ConcurrentHashMap<Long, Long>()
    /** eumessages' own notification per conversation. */
    internal val ours = ConcurrentHashMap<Long, Long>()
    /** Where in the bus's order each conversation last brought a new message (read-there waits on it). */
    private val news = ConcurrentHashMap<Long, Long>()
    /** The order things were heard in: one step for each new message and each closing. A clock ties within a millisecond; this never does. */
    private val order = java.util.concurrent.atomic.AtomicLong()
    /** Runs a check a moment later (a test runs it at once). */
    internal var later: (Long, () -> Unit) -> Unit = { ms, f -> timer.schedule(f, ms, TimeUnit.MILLISECONDS) }
    private val timer by lazy { java.util.concurrent.Executors.newSingleThreadScheduledExecutor { Thread(it, "eumessages-read").apply { isDaemon = true } } }

    /**
     * A program's notification closed: when the program withdrew it ([Parse.closedReads]) the conversation was
     * read there. Waited on a moment, because a program may close the old notification only to post the new message.
     */
    private fun closedThere(id: Long, reason: Int, at: Long) {
        val conv = theirs.entries.firstOrNull { it.value == id }?.key ?: return
        theirs.remove(conv, id)
        val ours = id in closed
        if (ours || reason != Parse.CLOSED_BY_CALL) return
        later(1500) { if (Parse.closedReads(reason, false, at, news[conv]) && (store.conv(conv)?.unread ?: 0) > 0) { store.noteUse(conv, com.eumeter.eumessages.ByApp.ELSEWHERE); store.markRead(conv) } }
    }

    /** Call notifications waiting for their id: (sender, cookie) → (row, its key); and those shown: id → (row, key). */
    private val callAwait = ConcurrentHashMap<String, Pair<Long, String>>()
    private val callShown = ConcurrentHashMap<Long, Pair<Long, String>>()

    /** Ids taken down so far (a test reads it). */
    internal val closed = java.util.concurrent.CopyOnWriteArrayList<Long>()
    private val pids = ConcurrentHashMap<String, String>()

    fun start() {
        store.onRead = { conv -> ours.remove(conv)?.let(::close); com.eumeter.desk.FamilyNotify.withdraw("c$conv") }
        Thread({ while (true) { runOnce(); Thread.sleep(5000) } }, "eumessages-bus").apply { isDaemon = true }.start()
    }

    private fun runOnce() {
        val notify = "type='method_call',interface='org.freedesktop.Notifications',member='Notify'" + (only?.let { ",arg0='$it'" } ?: "")
        val cmd = listOf(
            "busctl", "--user", "monitor", "--json=short", "--match", notify,
            "--match", "type='method_return',sender='org.freedesktop.Notifications'",
            "--match", "type='signal',interface='org.freedesktop.Notifications',member='ActionInvoked'",
            "--match", "type='signal',interface='org.freedesktop.Notifications',member='NotificationClosed'",
        )
        try {
            val p = ProcessBuilder(cmd).redirectErrorStream(false).start()
            proc = p
            Runtime.getRuntime().addShutdownHook(Thread { p.destroy() })
            p.inputStream.bufferedReader().useLines { lines ->
                listening = true; trouble = ""; store.bump()
                for (line in lines) runCatching { line(line) }
            }
            trouble = p.errorStream.bufferedReader().readText().trim().lineSequence().lastOrNull().orEmpty().ifBlank { "The session's message bus closed the listener." }
        } catch (t: Throwable) {
            trouble = "This desktop has no bus monitor (busctl) to listen with."
        }
        listening = false; store.bump()
    }

    internal fun line(line: String) {
        if (!line.startsWith("{")) return
        // answers pass by the thousand; only the ones carrying a single number can be a notification's id
        if (line.startsWith("{\"type\":\"method_return\"") && "\"type\":\"u\"" !in line) return
        val o = JSONObject(line)
        val data = o.optJSONObject("payload")?.optJSONArray("data") ?: return
        when (o.optString("type")) {
            "method_call" -> note(o, data)?.let(::take)
            "method_return" -> {
                val key = o.optString("destination") + "/" + o.optLong("reply_cookie")
                val taken = bellTake.remove(key)
                callAwait.remove(key)?.let { callShown[data.optLong(0)] = it; if (callShown.size > 200) callShown.clear(); return }
                val conv = awaiting.remove(key)
                // only in the bell: closed the moment the desktop names it (kept in the bell already)
                if (taken) { close(data.optLong(0)); return }
                conv ?: return
                val id = data.optLong(0)
                if (store.takeOver) close(id) else theirs[conv] = id
            }
            "signal" -> {
                val id = data.optLong(0)
                when (o.optString("member")) {
                    "ActionInvoked" -> {
                        ours.entries.firstOrNull { it.value == id }?.let { onOpen?.invoke(it.key) }
                        // the person clicked the program's own notification: it opened the conversation there
                        theirs.entries.firstOrNull { it.value == id }?.let { theirs.remove(it.key, id); store.markRead(it.key) }
                    }
                    "NotificationClosed" -> {
                        // a call's notification went: the call is over (or stays missed)
                        callShown.remove(id)?.let { (row, _) -> store.endCall(row); return }
                        closedThere(id, data.optInt(1), order.incrementAndGet())
                    }
                }
            }
        }
    }

    private fun note(o: JSONObject, d: JSONArray): Note? {
        if (d.length() < 8) return null
        val hints = d.optJSONObject(6) ?: JSONObject()
        if (hints.has("x-shell-sender")) return null          // the desktop passing the same notification on to its own shell
        fun hint(k: String) = hints.optJSONObject(k)?.opt("data")?.toString().orEmpty()
        val app = d.optString(0)
        if (app.equals("eumessages", true)) return null       // our own
        val icon = listOf(hint("image-path"), hint("image_path"), d.optString(2)).firstOrNull { it.startsWith("/") || it.startsWith("file://") }.orEmpty().removePrefix("file://")
        val image = (hints.optJSONObject("image-data") ?: hints.optJSONObject("image_data") ?: hints.optJSONObject("icon_data"))?.optJSONArray("data")?.let(::picture)
        val urgency = hints.optJSONObject("urgency")?.optInt("data", 1) ?: 1
        val resident = hints.optJSONObject("resident")?.optBoolean("data") ?: false
        val actions = d.optJSONArray(5)?.let { a -> (1 until a.length() step 2).map { a.optString(it) } }.orEmpty()
        return Note(app, d.optString(3), d.optString(4), o.optString("sender"), o.optLong("cookie"), hint("desktop-entry"), icon, image,
            category = hint("category"), urgency = urgency, resident = resident, replaces = d.optLong(1), actions = actions)
    }

    /** The raw picture a notification can carry: width, height, row length, has-alpha, bits, channels, bytes. */
    private fun picture(a: JSONArray): BufferedImage? = runCatching {
        val w = a.getInt(0); val h = a.getInt(1); val row = a.getInt(2); val alpha = a.getBoolean(3); val ch = a.getInt(5); val px = a.getJSONArray(6)
        if (w <= 0 || h <= 0 || w > 1024 || h > 1024) return null
        BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { img ->
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * row + x * ch
                val al = if (alpha && ch >= 4) px.getInt(i + 3) else 255
                img.setRGB(x, y, (al shl 24) or (px.getInt(i) shl 16) or (px.getInt(i + 1) shl 8) or px.getInt(i + 2))
            }
        }
    }.getOrNull()

    /** Set by [Own]: the service a sending process belongs to, when eumessages itself keeps that program. */
    @Volatile var owned: (Long) -> String? = { null }
    private val senderPid = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun exeOf(sender: String): String = pids.getOrPut(sender) {
        runCatching {
            val out = run("gdbus", "call", "--session", "--dest", "org.freedesktop.DBus", "--object-path", "/org/freedesktop/DBus",
                "--method", "org.freedesktop.DBus.GetConnectionUnixProcessID", sender)
            val pid = Regex("""\d+""").find(out.substringAfter("uint32"))?.value ?: return@runCatching ""
            senderPid[sender] = pid.toLong()
            // a sender that has already gone (a one-shot tool) has no executable left to name
            File("/proc/$pid/exe").canonicalPath.takeUnless { it.startsWith("/proc/") }.orEmpty()
        }.getOrDefault("")
    }

    internal fun take(first: Note) {
        val n = first.copy(exe = first.exe.ifBlank { exeOf(first.sender) })
        val off = store.excluded()
        val mine = senderPid[first.sender]?.let(owned)
        val src = mine?.let { Src(it, Sources.label(it), browser = true) }
            ?: Sources.identify(n, chosen = { store.pref("browser.$it").ifBlank { null } }, included = { store.pref("on.$it") == "1" })
        val kept = bell?.let { runCatching { toBell(it, n, src) }.getOrNull() }
        if (src == null) {
            // not a program known to carry messages: its name is remembered so it can be switched on, its text is not kept
            val name = Sources.otherName(n)
            if (name.isNotBlank()) {
                val heard = store.pref("heard").split('\n').filter { it.isNotBlank() }
                val key = (if (Sources.isBrowser(n)) "b:" else "p:") + name
                if (key !in heard) store.setPref("heard", (heard + key).takeLast(40).joinToString("\n"))
            }
            return
        }
        if (src.pkg in off) return
        // mail is taken only while "Show mail here by itself" is on (Settings › Mail; off unless asked for): not recorded otherwise
        if (DeskEumail.isMailSource(src.pkg) && !store.mailAlone) return
        // MESSAGES SWITCHED OFF (Settings; the phone's switch): nothing of it is recorded, its program's own notification
        // is left alone, and only how it described itself (no message text) is noted, under "Notifications passed over"
        if (!store.records(src.pkg)) { store.noteSkipped(src.pkg, com.eumeter.eumessages.KindSwitch.offReason(com.eumeter.eumessages.KindSwitch.MESSAGES), Parse.describe(n)); return }
        if (mine == null) store.noteExe(src.pkg, n.exe)
        // A CALL (shared Calls): routed, never carried. Its row in the person's conversation, one per call; the
        // program's own notification is never taken down, and eumessages raises none of its own (it rings there).
        // Heard here even while the phone carries this source: the phone does not pass calls over the link.
        if (takeCall(src, n)) return
        if (carried(src.pkg)) {
            // the phone tells this message itself; the program's own notification is still taken down if that is asked
            if (store.takeOver) awaiting[n.sender + "/" + n.cookie] = -1L
            return
        }
        val now = System.currentTimeMillis()
        if (Parse.withheld(src, n)) { store.noteHidden(src.pkg, now); return }
        val p = Parse.parse(src, n, now) { title -> store.conversations(src.pkg, "", false, false).any { it.conv.title == title && it.conv.group } }
        // from a program that carries messages, and not taken as one: how it described itself is kept for the person to see
        if (p == null) { store.noteSkipped(src.pkg, Parse.NOT_A_MESSAGE, Parse.describe(n)); return }
        val landed = store.ingest(src.pkg, p)
        kept?.let { id -> bell?.setRef(id, "conv:${landed.conv}") }
        if (landed.fresh > 0) news[landed.conv] = order.incrementAndGet()
        keepFace(landed.conv, n)
        awaiting[n.sender + "/" + n.cookie] = landed.conv
        if (awaiting.size > 200) awaiting.clear()
        // only in the bell: eumessages' own notification is held too (the program's was kept and taken down)
        if (landed.fresh > 0 && (store.deliver || throughWhileQuiet(landed.conv)) && mayDeliver(landed.conv)) announce(landed.conv)
    }

    /** Messages are being held for a round (DeskLater; null = no rounds here: tests, or before it starts). */
    @Volatile var rounds: DeskLater? = null

    /**
     * A new message's own notification: raised now, or HELD FOR THE NEXT ROUND while the person keeps rounds
     * (Settings › Notifications › Rounds, the phone's rule). A conversation set "always through" is never held.
     * The message is in the inbox all along, unread.
     */
    internal fun announce(conv: Long) {
        val r = rounds
        if (r != null && r.holding() && store.conv(conv)?.through != true) r.hold(conv) else deliver(conv)
    }

    /** A call or voice channel in this notification: landed, and its id followed so its closing ends it. False = not a call. */
    private fun takeCall(src: Src, n: Note): Boolean {
        // the notification it replaces is the same call (same key); a new one is keyed by who sent it, and when
        val key = n.replaces.takeIf { it > 0 }?.let { callShown[it]?.second } ?: (n.sender + "/" + n.cookie)
        val now = System.currentTimeMillis()
        val call = Calls.read(Parse.callSeen(src, n, key, now), src.label) ?: return false
        val title = if (call.isRoom) listOf(call.place, call.room).firstOrNull { it.isNotBlank() } ?: src.label else call.who
        val row = store.ingestCall(src.pkg, title, call.isRoom, call, now)
        if (n.replaces > 0) callShown.remove(n.replaces)
        callAwait[n.sender + "/" + n.cookie] = row to key
        if (callAwait.size > 200) callAwait.clear()
        return true
    }

    /**
     * An always-through conversation while the bell holds the desktop's
     * do-not-disturb: its program's own banner is silenced with everything
     * else, so eumessages raises it itself, critical (which do-not-disturb
     * lets through), even where it doesn't deliver otherwise.
     */
    fun throughWhileQuiet(conv: Long): Boolean = bell?.quietHeld() == true && store.conv(conv)?.through == true

    /**
     * May eumessages raise its own notification for this conversation now?
     * Not while notifications show only in eumeter's bell, unless the person
     * set the conversation "always through" (it overrides the bell, as on the
     * phone: NotifBell.Through).
     */
    fun mayDeliver(conv: Long): Boolean = bell?.onlyInBell() != true || store.conv(conv)?.through == true

    /**
     * EUMETER'S BELL (Bell.kt): kept as eumeter's switches say, and taken down
     * while notifications show only in the bell. Returns the kept item's id.
     */
    private fun toBell(b: DeskBellKeeper, n: Note, src: Src?): Long? {
        val name = Sources.otherName(n)
        val family = com.eumeter.common.EuApps.ALL.any { it.name.equals(n.app, true) || it.name == n.exe.substringAfterLast('/').lowercase() }
        val pkg = src?.pkg ?: ("desktop:" + name.lowercase())
        val email = DeskEumail.isMailSource(pkg)
        val facts = com.eumeter.common.DeskBell.facts(pkg, n.category, n.urgency, n.resident, message = src != null, email = email)
            .copy(through = src != null && through(src, n))
        val text = Parse.plain(if (src?.browser == true) Sources.splitSite(n.body).second else n.body)
        val ref = n.entry.takeIf { it.isNotBlank() }?.let { "entry:$it" }.orEmpty()
        val (id, take) = b.heard(pkg, src?.label ?: name, Parse.plain(n.summary), text, facts, family, ref)
        if (take) bellTake += n.sender + "/" + n.cookie
        return id
    }

    /**
     * Is this notification from a conversation the person set "always
     * through"? Matched as the phone's listener matches (NotifBell.Through):
     * by the conversation's key here ("t:" + its name, after Signal's
     * "<who> in <group>" is read), or by the name the notification gives.
     */
    private fun through(src: Src, n: Note): Boolean {
        val ids = store.throughIds()
        if (ids.isEmpty()) return false
        val parsed = Parse.parse(src, n, 0L) { false }
        return com.eumeter.common.NotifBell.Through.matches(ids, src.pkg, parsed?.key, parsed?.title, Parse.plain(n.summary))
    }

    /** One notification of eumessages' own (the bell's "what came" line). */
    fun tell(title: String, body: String) = runCatching {
        // lent (eumessages only a tab in another family app): that app shows it, or nobody does (docs/SHARED_TABS.md §19)
        if (com.eumeter.desk.FamilyNotify.routed(title, body) != null) return@runCatching ""
        run("gdbus", "call", "--session", "--dest", "org.freedesktop.Notifications", "--object-path", "/org/freedesktop/Notifications",
            "--method", "org.freedesktop.Notifications.Notify", gv("eumessages"), "0", gv(com.eumeter.desk.FamilyNotify.orb),
            gv(title), gv(body.replace("&", "&amp;").replace("<", "&lt;")), "[]", "{'desktop-entry': <'eumessages'>}", "int32 -1")
    }

    private fun keepFace(conv: Long, n: Note) = runCatching {
        val img = n.image ?: n.iconPath.takeIf { it.isNotBlank() && File(it).length() in 1..4_000_000 }?.let { ImageIO.read(File(it)) } ?: return@runCatching
        // a program's own logo is not the person's face
        if (n.image == null && (n.iconPath.contains("/icons/") || n.iconPath.contains("/pixmaps/"))) return@runCatching
        ImageIO.write(img, "png", store.avatarFile(conv))
    }

    // ── eumessages' own notification ────────────────────────────────────────

    private fun gv(s: String) = "'" + s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n") + "'"

    /** Raises (or renews) one notification for the conversation: who, and what is unread. */
    internal fun deliver(conv: Long) = runCatching {
        val c = store.conv(conv) ?: return@runCatching
        val lines = store.unreadMessages(conv).joinToString("\n") { m -> (if (c.group && m.sender.isNotBlank()) m.sender + ": " else "") + m.text }
        // the person's face where one is kept; otherwise the family's glowing orb (eu-desk FamilyNotify)
        val face = store.avatarFile(conv).takeIf { it.exists() }?.absolutePath ?: com.eumeter.desk.FamilyNotify.orb
        val urgent = if (throughWhileQuiet(conv)) ", 'urgency': <byte 2>" else ""
        // lent (eumessages only a tab in another family app): that app shows it, clicked it opens the conversation here;
        // or nobody does (docs/SHARED_TABS.md §19)
        if (com.eumeter.desk.FamilyNotify.routed(c.title + "  ·  " + Sources.label(c.pkg), lines, urgent.isNotEmpty(), "c$conv") { onOpen?.invoke(conv) } != null) return@runCatching
        val out = run("gdbus", "call", "--session", "--dest", "org.freedesktop.Notifications", "--object-path", "/org/freedesktop/Notifications",
            "--method", "org.freedesktop.Notifications.Notify", gv("eumessages"), (ours[conv] ?: 0L).toString(), gv(face),
            gv(c.title + "  ·  " + Sources.label(c.pkg)), gv(lines.replace("&", "&amp;").replace("<", "&lt;")), "['default', 'Open']", "{'desktop-entry': <'eumessages'>$urgent}", "int32 -1")
        Regex("""\d+""").find(out.substringAfter("uint32"))?.value?.toLongOrNull()?.let { ours[conv] = it }
    }

    private fun close(id: Long) {
        closed += id
        runCatching { closer(id) }
    }

    /** Takes one notification off the desktop (a test puts a stand-in here, so it never touches the real session). */
    internal var closer: (Long) -> Unit = { id ->
        run("gdbus", "call", "--session", "--dest", "org.freedesktop.Notifications", "--object-path", "/org/freedesktop/Notifications",
            "--method", "org.freedesktop.Notifications.CloseNotification", id.toString())
    }

    /** Takes down what the desktop still shows for a conversation the person has now read here. */
    fun seen(conv: Long) { ours.remove(conv)?.let(::close); theirs.remove(conv)?.let(::close); com.eumeter.desk.FamilyNotify.withdraw("c$conv") }

    private fun run(vararg cmd: String): String {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor(5, TimeUnit.SECONDS)
        return out
    }
}
