package com.eumeter.desk

import org.json.JSONObject
import java.io.File

/**
 * ASKED TO QUIT, AND SAYING WHAT CAN BE SEEN OF IT (docs/FAMILY_UI.md §22).
 *
 * Jim, 2026-12-23: eumessages had gone on for three days with no window and
 * no icon, and euinstaller could only say "waiting for the app to be
 * closed", with nothing on screen to close. So every family program on the
 * computer answers two more things on its socket ([FamilySocket]):
 *
 *  - `hello` also says `window` (it has a window on screen now) and `tray`
 *    (its icon is in the tray now), where the program told us ([seen]);
 *  - `quit`: the program ends ITSELF, by its own Quit (what it holds is
 *    saved, a vault is locked, its tabs go home). Never a kill. Offered only
 *    once the program has said how it quits ([way]); an older one does not
 *    know the word, which a caller reads as [Asked.CANNOT].
 *
 * The socket is the person's own (folder 0700, socket 0600): whoever can ask
 * could already end the program.
 */
object FamilyQuit {
    const val OP = "quit"

    /** The program's own Quit, set once it can (inside its window code). Null: it cannot be asked yet. */
    @Volatile var way: (() -> Unit)? = null

    /** Has it a window on screen, and is its tray icon showing, now? Null: it does not say. */
    @Volatile var seen: (() -> Seen)? = null

    class Seen(val window: Boolean, val tray: Boolean)

    /** What `hello` adds. */
    internal fun hello(o: JSONObject): JSONObject {
        // (one that does not say more has no tray icon: its windows are all there is. Only once it is up: the window kit
        // must not be woken from here before the program has set its scale)
        runCatching { seen?.invoke() ?: if (way != null) Seen(window = SelfWindow.showing(), tray = false) else null }.getOrNull()?.let { o.put("window", it.window).put("tray", it.tray) }
        return o
    }

    internal val offers: List<String> get() = if (way != null) listOf(OP) else emptyList()

    /** The answer to `quit`: yes, and the program's own Quit runs once the answer has left. Null: not known here. */
    internal fun answer(): JSONObject? {
        val w = way ?: return null
        Thread({ Thread.sleep(150); runCatching(w) }, "eu-quit-asked").apply { isDaemon = true }.start()
        return FamilySocket.ok()
    }

    /** A running program as its `hello` tells it. [window]/[tray] null: it does not say (an older one). */
    class Running(val window: Boolean?, val tray: Boolean?, val canQuit: Boolean) {
        /** Running where nobody can see it. */
        val unseen: Boolean get() = window == false && tray != true
    }

    /** Is [app] running for this person, and what shows of it? Null: it does not answer. */
    fun running(app: String, file: File = XdgPaths.socket(app), timeoutMs: Long = 800): Running? {
        val h = FamilySocket.ask(file, JSONObject().put("op", "hello"), timeoutMs) ?: return null
        val offers = h.optJSONArray("offers")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        return Running(if (h.has("window")) h.optBoolean("window") else null, if (h.has("tray")) h.optBoolean("tray") else null, OP in offers)
    }

    enum class Asked {
        /** Nothing answers on its socket: it is not running for this person. */
        NOT_RUNNING,
        /** It said yes and is gone. */
        ENDED,
        /** It said yes and still answers after the wait (a question of its own may be open). */
        STILL_THERE,
        /** It runs but does not know the word (a version from before 2026-12-23), or refused. */
        CANNOT,
    }

    /**
     * [app], asked for by a second start, said yes: does something of it SHOW? (Jim, 2026-12-25: closed, started again, and
     * nothing on screen.) True: it does, or it does not say (an older one). False: [waitMs] later there is still no window;
     * it was asked to quit and is gone, and the start that asked goes on in its place ([FamilyOpen.handOver]).
     */
    fun showed(app: String, file: File = XdgPaths.socket(app), waitMs: Long = 8_000): Boolean {
        val until = System.currentTimeMillis() + waitMs
        while (true) {
            val r = running(app, file) ?: return true
            if (r.window != false) return true
            if (System.currentTimeMillis() > until) break
            Thread.sleep(250)
        }
        return ask(app, file) != Asked.ENDED
    }

    /** Asks [app] to quit and waits up to [waitMs] for it to be gone. Blocking. */
    fun ask(app: String, file: File = XdgPaths.socket(app), waitMs: Long = 10_000): Asked {
        val r = running(app, file) ?: return Asked.NOT_RUNNING
        if (!r.canQuit) return Asked.CANNOT
        val a = FamilySocket.ask(file, JSONObject().put("op", OP), 3_000)
        if (a?.optBoolean("ok") != true) return if (running(app, file) == null) Asked.ENDED else Asked.CANNOT
        val until = System.currentTimeMillis() + waitMs
        while (System.currentTimeMillis() < until) {
            Thread.sleep(200)
            if (running(app, file, 500) == null) return Asked.ENDED
        }
        return Asked.STILL_THERE
    }
}
