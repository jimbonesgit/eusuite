package com.eumeter.eusync.core

/**
 * THE FAMILY'S CARRY FOLDERS AS ONE TREE (docs/INTEGRATION.md §4): what
 * eusync would mirror to `eusuite/` beside the record — `<app>/<path>`, each
 * app's part its own carry folder. Written against [LocalTree] so the one
 * mirror algorithm carries it, as it carries rooms.
 *
 * An app that isn't on this device still has its files kept: they land in
 * [elsewhere] (eusync's own private folder) and are handed to the app the
 * first time it is here ([adopt]). So a phone without euweather neither
 * drops euweather's places nor pulls them again on every run.
 *
 * Not yet wired into eusync's runs: where `eusuite/` lives on the person's
 * Drive or server is Jim's call (docs/INTEGRATION_BUILD.md §5.8).
 */
class SuiteTree(
    /** app name → its carry folder on this device. */
    private val parts: Map<String, LocalTree>,
    /** Files of apps not on this device, as `<app>/<path>`. */
    private val elsewhere: LocalTree,
) : LocalTree {

    private fun split(relpath: String): Pair<String, String>? {
        val app = relpath.substringBefore('/', "")
        val rest = relpath.substringAfter('/', "")
        if (app.isEmpty() || rest.isEmpty()) return null
        return app to rest
    }

    /** Moves files kept for an app now present into its own folder. Returns how many moved. */
    fun adopt(): Int {
        var moved = 0
        for (path in elsewhere.files()) {
            val (app, rest) = split(path) ?: continue
            val part = parts[app] ?: continue
            if (rest in part.files()) { elsewhere.delete(path); continue }   // the app has its own copy: it wins
            val bytes = elsewhere.read(path) ?: continue
            part.write(rest, bytes)
            elsewhere.delete(path)
            moved++
        }
        return moved
    }

    override fun files(): Set<String> {
        val out = HashSet<String>()
        for ((app, t) in parts) for (f in t.files()) out += "$app/$f"
        for (f in elsewhere.files()) if (split(f)?.first !in parts) out += f
        return out
    }

    private fun route(relpath: String): Pair<LocalTree, String>? {
        val (app, rest) = split(relpath) ?: return null
        return parts[app]?.let { it to rest } ?: (elsewhere to relpath)
    }

    override fun read(relpath: String): ByteArray? = route(relpath)?.let { (t, p) -> t.read(p) }

    override fun write(relpath: String, bytes: ByteArray) {
        val (t, p) = route(relpath) ?: return
        t.write(p, bytes)
    }

    override fun delete(relpath: String) {
        val (t, p) = route(relpath) ?: return
        t.delete(p)
    }

    override fun siblingNames(relpath: String): Set<String> = route(relpath)?.let { (t, p) -> t.siblingNames(p) } ?: emptySet()

    override fun stat(relpath: String): String? = route(relpath)?.let { (t, p) -> t.stat(p) }

    override fun statAll(): Map<String, String>? {
        val out = HashMap<String, String>()
        for ((app, t) in parts) for ((f, s) in t.statAll() ?: return null) out["$app/$f"] = s
        for ((f, s) in elsewhere.statAll() ?: return null) if (split(f)?.first !in parts) out[f] = s
        return out
    }
}

/**
 * One app's carry folder as plain calls (eu-seam's EuCarry on the phone,
 * a folder on a computer). Null/false = the app didn't answer.
 */
interface CarryPort {
    /** relpath → "size:mtime"; null when the app doesn't answer. */
    fun list(): Map<String, String>?
    fun read(relpath: String): ByteArray?
    fun write(relpath: String, bytes: ByteArray): Boolean
    fun delete(relpath: String)
}

/**
 * A [CarryPort] as a [LocalTree]. A port that stops answering mid-run makes
 * its writes throw, so the mirror stops instead of believing a write that
 * never happened (it saves agreements only for transfers that completed).
 */
class PortTree(private val port: CarryPort) : LocalTree {
    @Volatile private var last: Map<String, String> = emptyMap()

    private fun listing(): Map<String, String> = (port.list() ?: throw IllegalStateException("the app didn't answer")).also { last = it }

    override fun files(): Set<String> = listing().keys
    override fun read(relpath: String): ByteArray? = port.read(relpath)
    override fun write(relpath: String, bytes: ByteArray) {
        check(port.write(relpath, bytes)) { "the app didn't take $relpath" }
    }
    override fun delete(relpath: String) = port.delete(relpath)
    override fun siblingNames(relpath: String): Set<String> {
        val dir = relpath.substringBeforeLast('/', "")
        return last.keys.filter { it.substringBeforeLast('/', "") == dir }.map { it.substringAfterLast('/') }.toSet()
    }
    override fun stat(relpath: String): String? = last[relpath] ?: listing()[relpath]
    override fun statAll(): Map<String, String>? = runCatching { listing() }.getOrNull()
}
