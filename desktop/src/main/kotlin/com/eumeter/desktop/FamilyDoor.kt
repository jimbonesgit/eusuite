package com.eumeter.desktop

import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.SelfWindow
import org.json.JSONObject

/**
 * EUMETER'S DOOR TO THE FAMILY on this computer: its family socket
 * (eu-desk), `$XDG_RUNTIME_DIR/eu/eumeter.sock`.
 *
 *  - `hello`, `status` — reveal nothing but that eumeter runs;
 *  - `show` — the window comes forward;
 *  - `open {link}` — an `eu://eumeter/…` link (a note, a metric) opens here;
 *  - `pin {link, label}` — another family app asks to put one of its things
 *    on the home; eumeter asks the person first (the app never places it).
 *
 * It is also the single-instance lock (2026-11-18). Before it, a second
 * launch started a second eumeter on the same folder under the same writer
 * id; now the second launch brings the first forward and leaves.
 * `-Deu.secondCopy=true` lets a development run sit beside the installed one.
 */
object FamilyDoor {
    /** Set by the UI once it is up: opens an eumeter link; false when it can't. */
    @Volatile var onOpen: ((EuLink) -> Boolean)? = null
    /** Set by the UI once it is up: asks the person, then places the link. */
    @Volatile var onPin: ((EuLink) -> Boolean)? = null

    /** Where the person is (stage 6): set by the UI; told on `context` and in context.json. */
    @Volatile var context: com.eumeter.common.FamilyContext = com.eumeter.common.FamilyContext.NONE
        private set

    /** The room changed (or its session, or its rules): keep it, and write $XDG_RUNTIME_DIR/eu/context.json for followers that read files. */
    fun setContext(now: com.eumeter.common.FamilyContext) {
        if (now == context) return
        context = now
        runCatching {
            com.eumeter.common.SafeFile.writeText(
                java.io.File(com.eumeter.desk.XdgPaths.familyRuntime(), "context.json"), now.toJson().toString() + "\n", ownerOnly = true)
        }
    }

    private val socket = FamilySocket(EuApps.EUMETER.name, offers = listOf("open", "pin", "context")) { op, req ->
        when (op) {
            "show" -> { SelfWindow.raise(); FamilySocket.ok() }
            "status" -> FamilySocket.ok()
            // where the person is: room uid and name, session, house rules — nothing else of the record
            "context" -> FamilySocket.ok().put("context", context.toJson())
            "open" -> {
                val link = EuLink.parse(req.optString("link"))?.takeIf { it.app == EuApps.EUMETER.name }
                    ?: return@FamilySocket FamilySocket.err("not-a-link")
                SelfWindow.raise()
                if (onOpen?.invoke(link) == true) FamilySocket.ok() else FamilySocket.err("not-found")
            }
            "pin" -> {
                val link = EuLink.parse(req.optString("link")) ?: return@FamilySocket FamilySocket.err("not-a-link")
                val labelled = req.optString("label").takeIf { it.isNotBlank() }?.let { link.copy(label = it) } ?: link
                SelfWindow.raise()
                if (onPin?.invoke(labelled) == true) FamilySocket.ok() else FamilySocket.err("not-ready")
            }
            else -> null
        }
    }

    /**
     * Opens the door. False when another eumeter already runs here — it has
     * been asked to come forward, and this copy should leave.
     */
    fun start(): Boolean {
        if (socket.start()) return true
        if (SelfWindow.secondCopyAllowed) return true
        FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", "show"))
        return false
    }

    fun stop() = socket.stop()
}
