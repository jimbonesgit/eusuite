package com.eumeter.desk

import com.eumeter.common.EuApps
import com.eumeter.common.SafeFile
import com.eumeter.common.TonesFamily
import org.json.JSONObject
import java.io.File

/**
 * EACH DESKTOP APP'S "TONES FOLLOW THE DAY AND SEASONS": one small file per
 * app, `~/.config/eu/tones/<app>` holding "on" or "off" (no file: on). The
 * look is eu-look's EuTide/EuTones; TonesFamily has the family rule.
 *
 * eumeter's "Apply to all family apps" ([setAll]) writes each app's file —
 * so an app that isn't running finds it when it starts — and sends the
 * running ones the socket op [TonesFamily.OP] (`{"op":"tones","on":true}`),
 * which [FamilySocket] answers itself for every app, so they change at once.
 * The apps' own switches stay the truth afterwards.
 */
object TonesPref {
    /** Where the files live (tests point it elsewhere). */
    @Volatile var dir: File? = null
    private fun folder(): File = dir ?: File(XdgPaths.config, "eu/tones")

    fun file(app: String): File = File(folder(), app)

    @Volatile private var bound: String? = null
    @Volatile private var listener: ((Boolean) -> Unit)? = null

    /** The app's choice; one kept under its former name (eulock, euclock) is read until a new one is written. */
    fun enabled(app: String): Boolean =
        runCatching { TonesFamily.decode(EuApps.everNamed(app).map(::file).firstOrNull { it.isFile }?.readText()) }.getOrNull() ?: true

    /** Keeps [on] for [app]; when [app] is this program (bound), shows it at once. */
    fun set(app: String, on: Boolean) {
        runCatching { SafeFile.writeText(file(app), TonesFamily.encode(on) + "\n") }
        if (app == bound) listener?.invoke(on)
    }

    /**
     * At start-up: [show] gets [app]'s stored choice now and every later
     * change, including one from eumeter. Returns the saver for eu-look's
     * `EuTones.save`.
     */
    fun bind(app: String, show: (Boolean) -> Unit): (Boolean) -> Unit {
        bound = app
        listener = show
        show(enabled(app))
        return { on -> set(app, on) }
    }

    /** [FamilySocket]'s answer to the op, for the app [app]. */
    internal fun answer(app: String, req: JSONObject): JSONObject {
        val on = TonesFamily.decode(req.opt("on")?.toString()) ?: return FamilySocket.err("bad value")
        set(app, on)
        return FamilySocket.ok(app).put("on", on)
    }

    /**
     * eumeter's master key: every family desktop app's switch to [on] at
     * once. Blocking (asks running apps; call off the UI thread). Returns
     * the apps that were running and took it at once.
     */
    fun setAll(on: Boolean, targets: List<EuApps.App> = TonesFamily.desktopTargets()): List<EuApps.App> =
        targets.filter { app ->
            set(app.name, on)
            FamilySocket.ask(app, JSONObject().put("op", TonesFamily.OP).put("on", on))?.optBoolean("ok") == true
        }
}
