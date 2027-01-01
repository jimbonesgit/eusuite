package com.eumeter.desktop.store

import java.io.File

/**
 * ASKING EUSYNC TO CARRY, NOW.
 *
 * The whole of eumeter's side of sync: eusync owns the carrying, the
 * schedule, the carriers and the rooms; eumeter writes its record to the
 * folder and — when the user presses the button — says "take it".
 *
 * The seam is eusync's own single-instance socket, the one a second launch
 * knocks on to raise the window. It now reads a command line, so this can
 * ask for a sync WITHOUT stealing focus: the press happened in eumeter, and
 * throwing eusync's window over the top to prove it would be the opposite of
 * a convenience.
 *
 * Everything here is best-effort and silent on failure. eusync not running
 * is an ordinary state, not an error — the record is already safely written
 * to the folder, which is the part that matters; carrying it is what waits.
 */
object EusyncCall {

    private fun portFile(): File = File(
        (System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + "/.config")),
        "eusync/instance.port",
    )

    /**
     * True when eusync is running here and listening for commands.
     *
     * THE SOCKET IS THE TRUTH, not the port file alone and never a process
     * listing. A stale port file (eusync died without clearing it) said
     * "running" to anyone who only stat()ed it, and `pgrep -f` said
     * "running" for ANY process whose command line merely contained the
     * path — which is how "start eusync alongside eumeter" could silently
     * decide there was nothing to start. A ping either reaches a live
     * listener or it does not; there is no third state.
     */
    fun available(): Boolean = portFile().isFile && ping()

    /** Is a carry in flight over there right now? False when idle, not
     *  running, or too old to know the question. The sync arrow spins on
     *  this — people read that arrow as SYNC status, so it must cover the
     *  carry, not just eumeter's own write. */
    fun carrying(): Boolean = runCatching {
        connect().use { sock ->
            sock.getOutputStream().apply { write("status\n".toByteArray()); flush() }
            sock.getInputStream().bufferedReader().readLine()?.trim() == "running"
        }
    }.getOrDefault(false)

    /**
     * A socket to eusync that can NEVER hang the caller. The Socket(host,
     * port) constructor connects with NO timeout — and connecting to a
     * WEDGED listener (accept backlog never drained) blocks indefinitely.
     * eumeter's UI thread froze for good inside exactly that connect when
     * eusync deadlocked (thread dump: AWT-EventQueue in Net.connect0 via
     * ping ← available ← the home-nudge poll). soTimeout guards the reads;
     * this guards the connect itself.
     */
    private fun connect(): java.net.Socket {
        val port = portFile().readText().trim().toInt()
        return java.net.Socket().apply {
            soTimeout = 1_000
            connect(
                java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), port),
                400,
            )
        }
    }

    /** One quiet knock: "are you alive?". Never shows the window — the
     *  running instance answers a ping by doing nothing at all. */
    fun ping(): Boolean = runCatching {
        connect().use { sock ->
            sock.getOutputStream().apply { write("ping\n".toByteArray()); flush() }
        }
        true
    }.getOrDefault(false)

    /**
     * Make sure the carrier is up, WITHOUT showing its window — the
     * companion launch ("start eusync alongside eumeter"). Alive already =
     * done; otherwise start it into the tray. Returns false only when it
     * is not installed or would not start.
     */
    fun ensureRunningHidden(): Boolean {
        if (ping()) return true
        if (!installed()) return false
        recoverWedged()
        return launch(hidden = true)
    }

    /** Where the packaged eusync lives, when it is installed. */
    private val binary = File("/opt/eusync/bin/eusync")

    fun installed(): Boolean = binary.exists()

    private fun lockFile(): File = File(portFile().parentFile, "app.lock")

    /**
     * Start the process — with its stdio DISCARDED. A child launched with
     * pipes to a parent that never reads them blocks the moment it has
     * written 64 KB: eusync logs every carry, so a day of syncing under a
     * long-running eumeter that never drained the pipe would freeze every
     * eusync thread that printed. The tray must never depend on us reading.
     */
    private fun launch(hidden: Boolean): Boolean = runCatching {
        val cmd = if (hidden) listOf(binary.absolutePath, "--hidden") else listOf(binary.absolutePath)
        ProcessBuilder(cmd)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
            .start()
        true
    }.getOrDefault(false)

    /**
     * A WEDGED instance: something holds eusync's single-instance lock but
     * nothing answers its socket. Launching again is pointless — the copy
     * taps the dead socket and exits on the lock, which is what "Open
     * eusync does nothing" was. The only way through is to stop the
     * holder. The holder is found by the lock it holds (its open fds under
     * /proc), never by grepping command lines; a live one that simply is
     * not listening yet (still starting) is left alone.
     *
     * Returns true when a wedged instance was stopped.
     */
    fun recoverWedged(): Boolean {
        if (ping()) return false
        val pids = lockHolderPids()
        if (pids.isEmpty()) return false
        // Give a starting instance a moment to bring its socket up before
        // deciding it is dead: a launch takes a second or two.
        repeat(10) {
            Thread.sleep(300)
            if (ping()) return false
        }
        pids.forEach { pid ->
            runCatching { ProcessBuilder("kill", "-TERM", pid.toString()).start().waitFor() }
        }
        repeat(10) {
            Thread.sleep(300)
            if (lockHolderPids().isEmpty()) return true
        }
        lockHolderPids().forEach { pid ->
            runCatching { ProcessBuilder("kill", "-KILL", pid.toString()).start().waitFor() }
        }
        Thread.sleep(500)
        return true
    }

    /** Processes with eusync's app.lock open — the instance (or a zombie of it). */
    private fun lockHolderPids(): List<Int> {
        val lock = lockFile().absolutePath
        val proc = File("/proc").listFiles() ?: return emptyList()
        return proc.mapNotNull { dir ->
            val pid = dir.name.toIntOrNull() ?: return@mapNotNull null
            if (pid == ProcessHandle.current().pid().toInt()) return@mapNotNull null
            val fds = File(dir, "fd").listFiles() ?: return@mapNotNull null
            val holds = fds.any { fd ->
                runCatching { java.nio.file.Files.readSymbolicLink(fd.toPath()).toString() }
                    .getOrNull() == lock
            }
            if (holds) pid else null
        }
    }

    /**
     * OPEN EUSYNC — bring its window up, wherever it currently is.
     *
     * Two cases, and the difference matters. If eusync is already running it
     * is a TRAY app, usually with no window on screen: launching the binary
     * again would hit its single-instance lock and exit, appearing to do
     * nothing. Knocking on its socket is what actually raises the window —
     * which is exactly what that socket was built for.
     *
     * Only when nothing is listening do we start the process.
     *
     * Returns false when eusync is neither running nor installed, so the
     * caller can say so instead of leaving a dead button.
     */
    fun open(): Boolean {
        // A bare connect means "show me the window" — the legacy meaning the
        // command protocol deliberately kept.
        if (available()) {
            val knocked = runCatching {
                val port = portFile().readText().trim().toInt()
                java.net.Socket(java.net.InetAddress.getLoopbackAddress(), port).close()
                true
            }.getOrDefault(false)
            if (knocked) return true
            // A stale port file (eusync died without clearing it) falls
            // through to launching, rather than reporting a success nobody
            // would see.
        }
        if (!installed()) return false
        // Lock held but nobody home: stop the wedged instance first, or
        // this launch taps the dead socket and exits (the "does nothing"
        // button). Then start a fresh one, window up.
        recoverWedged()
        return launch(hidden = false)
    }

    /**
     * Ask for a sync. [thorough] is the FULL CHECK — every file on both
     * sides compared — against the default quick exchange of what changed.
     *
     * Returns false when there was nobody to ask, so the caller can say so
     * rather than pretending something happened.
     */
    /** One launch attempt at a time — see [requestSync]. */
    private val launching = java.util.concurrent.atomic.AtomicBoolean(false)

    /** The capture seam (the desktop half of mobile's push-on-capture —
     *  gap 3's twin): every store save calls this, and eight quiet seconds
     *  later ONE quick sync is asked for. Without it a tap on the desktop
     *  grid wrote the journal and then waited on eusync's own detection —
     *  a 20s poll debounced a further minute — or its 10-minute heartbeat,
     *  which is exactly the "minutes later" Jim kept seeing. Bursts
     *  coalesce: each save pushes the deadline out, one waiter thread
     *  fires once. */
    @Volatile private var pokeAt = 0L
    @Volatile private var pokeFirst = 0L
    private var pokeThread: Thread? = null

    /** When the sync a save asks for goes: eight quiet seconds after the last save, and never more than twenty after the
     *  first (the phone's own ceiling). Without one, writing on and on in a session held everything back (T87). */
    internal fun pokeTime(now: Long, first: Long, delayMs: Long): Long = minOf(now + delayMs, first + maxOf(POKE_CEILING_MS, delayMs))
    private const val POKE_CEILING_MS = 20_000L

    @Synchronized
    fun pokeSoon(delayMs: Long = 8_000L) {
        val now = System.currentTimeMillis()
        val waiting = pokeFirst != 0L && pokeThread?.isAlive == true
        if (!waiting) pokeFirst = now
        pokeAt = pokeTime(now, pokeFirst, delayMs)
        if (waiting) return
        pokeThread = Thread({
            while (true) {
                val wait = pokeAt - System.currentTimeMillis()
                if (wait <= 0L) break
                runCatching { Thread.sleep(wait.coerceAtMost(1_000L)) }
            }
            // what is saved from here on starts a wait of its own
            pokeFirst = 0L
            // requestSync starts eusync hidden when it is not running —
            // the desktop twin of FLAG_INCLUDE_STOPPED_PACKAGES — but ONLY
            // when the companion launch is on: local-only use is
            // first-class, and someone who keeps eusync closed must not
            // find it spawned by every capture. A press still launches.
            // An EDIT is news: never coalesced (force).
            runCatching { requestSync(thorough = false, launch = Prefs.launchEusync(), force = true) }
        }, "eusync-poke").apply { isDaemon = true; start() }
    }

    /**
     * ONE ROOM, NOW — the sync button in a room's banner. eusync carries
     * that room alone, ahead of anything else it has queued, and leaves
     * the personal record alone. Launches the carrier if it is closed,
     * exactly as [requestSync] does.
     */
    fun requestRoomSync(roomName: String, launch: Boolean = true): Boolean {
        val line = "sync-room " + roomName.replace('\n', ' ') + "\n"
        fun sendRoom(): Boolean = runCatching {
            connect().use { sock ->
                sock.getOutputStream().apply { write(line.toByteArray()); flush() }
            }
            true
        }.getOrDefault(false)
        if (sendRoom()) return true
        if (!launch || !installed()) return false
        if (!launching.compareAndSet(false, true)) return false
        try {
            recoverWedged()
            if (!launch(hidden = true)) return false
            repeat(20) {
                Thread.sleep(250)
                if (sendRoom()) return true
            }
            return false
        } finally {
            launching.set(false)
        }
    }

    /** The room's surface, whichever carries it: a shared room's own, else the record a room of the person's own travels in
     *  (asked for by its name, eusync found no such room and nothing ran). */
    fun requestRoomSurface(roomName: String): Boolean =
        if (carryOf(roomName) != null) requestRoomSync(roomName) else requestRecordSync(thorough = false)

    /** Has another device written? eusync asks once and carries only if so (T87). Nobody there: nothing. Never starts eusync. */
    fun requestLook(): Boolean = requestLine("look-record\n", launch = false)

    /** THE RECORD ALONE — the home header's arrow. Rooms have their own
     *  arrow in their banner (requestRoomSync). */
    fun requestRecordSync(thorough: Boolean, launch: Boolean = true): Boolean =
        requestLine((if (thorough) "sync-record-full" else "sync-record") + "\n", launch)

    private fun requestLine(line: String, launch: Boolean): Boolean {
        fun sendIt(): Boolean = runCatching {
            connect().use { sock -> sock.getOutputStream().apply { write(line.toByteArray()); flush() } }
            true
        }.getOrDefault(false)
        if (sendIt()) return true
        if (!launch || !installed()) return false
        if (!launching.compareAndSet(false, true)) return false
        try {
            recoverWedged()
            if (!launch(hidden = true)) return false
            repeat(20) {
                Thread.sleep(250)
                if (sendIt()) return true
            }
            return false
        } finally {
            launching.set(false)
        }
    }

    /** Automatic, VIEW-driven asks (a note opened or closed, a tab
     *  revisited, the app opened) this close together are one ask. */
    private const val QUICK_COALESCE_MS = 30_000L
    @Volatile private var lastQuickAskAt = 0L

    /**
     * Ask eusync for a pass.
     *
     * LOOKING IS FREE (Jim, 2026-09-22: "perfectly fine to have various
     * things open in various tabs and look at them"). Opening a note asks
     * for a freshness pull and closing one asks for a push — right for a
     * real open, but every switch back to a note tab composes its editor
     * again, so cycling tabs fired a request per switch. Quick asks that
     * are not [force]d now coalesce: within [QUICK_COALESCE_MS] of one
     * that got through, the answer is "already asked" — eusync's own
     * follow-up pulls cover the window. An edit's push (pokeSoon) and a
     * hand press are forced and always go.
     */
    fun requestSync(thorough: Boolean, launch: Boolean = true, force: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        if (!thorough && !force && now - lastQuickAskAt < QUICK_COALESCE_MS) return true
        val ok = requestSyncNow(thorough, launch)
        if (ok && !thorough) lastQuickAskAt = now
        return ok
    }

    private fun requestSyncNow(thorough: Boolean, launch: Boolean): Boolean {
        if (send(thorough)) return true
        if (!launch) return false
        // NOBODY LISTENING — so start the carrier and ask again.
        //
        // The desktop's version of the phone's stopped-package problem: with
        // eusync closed the request simply went nowhere, and the sync button
        // spun and did nothing. --hidden brings it up in the tray with no
        // window, which is what a background carry should look like; the
        // socket appears once it is listening.
        if (!installed()) return false
        // Guarded so two impatient clicks cannot each spawn a process. Its
        // own single-instance lock would make the extra ones exit anyway,
        // but starting them at all is waste we can simply not do.
        if (!launching.compareAndSet(false, true)) return false
        try {
            recoverWedged()
            if (!launch(hidden = true)) return false
            // Give it a moment to claim its port, then ask. Polled rather
            // than slept flat out, so a fast start is not punished with a
            // fixed wait.
            repeat(20) {
                Thread.sleep(250)
                if (send(thorough)) return true
            }
            return false
        } finally {
            launching.set(false)
        }
    }

    /** One attempt at the socket. False when nothing is listening. */
    /**
     * "Share this room" — eusync opens on the room's share step. Launches
     * eusync if it is not running, then waits (briefly) for the listener.
     * False when there is nobody to ask, so the caller can say so.
     */
    fun share(roomName: String): Boolean {
        if (!available()) {
            if (!open()) return false
            val deadline = System.currentTimeMillis() + 10_000L
            while (!available() && System.currentTimeMillis() < deadline) {
                runCatching { Thread.sleep(300) }
            }
            if (!available()) return false
        }
        return runCatching {
            connect().use { sock ->
                sock.getOutputStream().apply {
                    write(("share " + roomName.replace('\n', ' ') + "\n").toByteArray())
                    flush()
                }
            }
            true
        }.getOrDefault(false)
    }

    /** What eusync carries for a room, from its rooms.json — null when the
     *  room is not carried (not shared) or eusync is not set up. eusync
     *  names nested rooms by path ("A/B"); a bare name matches its last
     *  segment. */
    data class Carry(val name: String, val recipe: String, val hosting: Boolean, val lastSyncAt: Long, val lastSyncNote: String)

    fun carryOf(roomName: String): Carry? = runCatching {
        val f = File(portFile().parentFile, "rooms.json")
        if (!f.isFile) return null
        val arr = org.json.JSONArray(f.readText())
        val rows = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { it.optString("kind", "room") != "main" }
        val hit = rows.firstOrNull { it.optString("name").equals(roomName, true) }
            ?: rows.firstOrNull {
                it.optString("name").substringAfterLast('/')
                    .equals(roomName.substringAfterLast('/'), true)
            } ?: return null
        Carry(
            name = hit.optString("name"), recipe = hit.optString("recipe"),
            hosting = hit.optBoolean("hosting"), lastSyncAt = hit.optLong("lastSyncAt"),
            lastSyncNote = hit.optString("lastSyncNote"),
        )
    }.getOrNull()

    /** When eusync last carried the personal record (its "main" row); 0 = never / not set up. */
    fun mainLastSyncAt(): Long = runCatching {
        val f = File(portFile().parentFile, "rooms.json")
        if (!f.isFile) return 0L
        val arr = org.json.JSONArray(f.readText())
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .firstOrNull { it.optString("kind", "room") == "main" }?.optLong("lastSyncAt") ?: 0L
    }.getOrDefault(0L)

    fun describe(c: Carry): String {
        val where = if (c.recipe == "webdav") "your own server" else "Google Drive"
        val role = if (c.hosting) "you host it" else "you joined it"
        val ago = if (c.lastSyncAt > 0L) {
            val mins = (System.currentTimeMillis() - c.lastSyncAt) / 60_000L
            when {
                mins < 1 -> "synced just now"
                mins < 60 -> "synced $mins min ago"
                mins < 48 * 60 -> "synced ${mins / 60} h ago"
                else -> "synced ${mins / (60 * 24)} days ago"
            }
        } else "not synced yet"
        // the clock hidden (EuClock): under two days, how long ago is the hour
        val coarse = c.lastSyncAt <= 0L || System.currentTimeMillis() - c.lastSyncAt >= 48 * 3_600_000L
        return "Shared through eusync on $where: $role" + com.eumeter.look.EuClock.ago(" \u00B7 $ago", coarse = coarse)
    }

    private fun send(thorough: Boolean): Boolean = runCatching {
        connect().use { sock ->
            sock.getOutputStream().apply {
                write(((if (thorough) "sync-full" else "sync-quick") + "\n").toByteArray())
                flush()
            }
        }
        true
    }.getOrDefault(false)
}
