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
 * Carried by [SuitePass], at `<record>/eusuite/` on the remote side only
 * (docs/EUSUITE.md).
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
        // a name from outside (CarryNames): an app's name is a plain word, and the rest is a carried file's name
        if (com.eumeter.common.CarryNames.word(app) == null || !com.eumeter.common.CarryNames.carried(rest)) return null
        return app to rest
    }

    /**
     * Moves files kept for an app now present into its own folder. Returns how many moved. Where the app has a copy
     * of its own, the two are combined when the file's rules allow it ([MirrorSync.mergeCarried]): what waited here
     * may be the newer one (the app did not answer for one run, and that run's news landed here). Dropping it, the
     * next pass read the app's older copy as a change made here and sent it over the newer one in the folder.
     */
    fun adopt(): Int {
        var moved = 0
        for (path in elsewhere.files()) {
            // what waits here came from outside: a name no app may be given (an older eusync kept it) is let go
            val (app, rest) = split(path) ?: run { if ('/' in path) elsewhere.delete(path); null } ?: continue
            if (keptAside(path)) continue   // a header kept aside stays here, never handed on
            if (vaultLeft && VaultPass.isVault("${MirrorSync.SUITE_DIR}/$path")) continue   // (none should be here: not handed to eusafe either)
            val part = parts[app] ?: continue
            val bytes = elsewhere.read(path) ?: continue
            if (rest in part.files()) {
                val own = part.read(rest) ?: continue   // unreadable now: the next run looks again
                // TWO VAULT HEADERS (2026-12-21, rechecked the same day): the record's is put in place, so every device
                // converges on one header and eusafe here says plainly that the record holds a different vault (the
                // app's own copy winning pushed it over the person's real vault, and devices fought over it). Nothing
                // is lost: the one replaced is kept in eusync's private folder as `eulock.json.kept-<keyId>` (never
                // carried: files of an app present here are not listed from there), and the vault's lines are
                // untouched. The guard that matters is eusafe's: it writes a header into its carry folder only on
                // eusync's fresh "the record holds none" (eusafe-ui Model.freshEusync).
                if (path == VAULT_HEADER && !own.contentEquals(bytes) && vaultKey(own) != vaultKey(bytes) && vaultKey(bytes) != null) {
                    elsewhere.write("$path.kept-${vaultKey(own) ?: "unknown"}", own)
                    part.write(rest, bytes); elsewhere.delete(path); moved++; continue
                }
                val both = if (own.contentEquals(bytes)) null else MirrorSync.mergeCarried(path, own, bytes)
                if (both != null && !both.contentEquals(own)) { part.write(rest, both); moved++ }
                elsewhere.delete(path)                   // no rule to combine them by: the app's own copy wins
                continue
            }
            part.write(rest, bytes)
            elsewhere.delete(path)
            moved++
        }
        return moved
    }

    private val VAULT_HEADER = "eulock/eulock.json"
    /** A vault header kept aside here ([adopt]): eusync's own, never listed for carrying, whatever is present. */
    private fun keptAside(f: String) = f.startsWith("$VAULT_HEADER.kept-") || f == VaultPass.LEFT

    /** This device does not carry eusafe's vault ([VaultPass.LEFT]): the passes then leave every path of it alone. */
    val vaultLeft: Boolean get() = VaultPass.left(elsewhere)
    /** (it becomes part of a file's name here, and the header may be the storage's: a plain word or nothing) */
    private fun vaultKey(b: ByteArray): String? = com.eumeter.common.CarryNames.word(runCatching { org.json.JSONObject(String(b, Charsets.UTF_8)).optString("keyId") }.getOrNull())

    override fun files(): Set<String> {
        val out = HashSet<String>()
        for ((app, t) in parts) for (f in t.files()) out += "$app/$f"
        for (f in elsewhere.files()) if (waits(f)) out += f
        return out
    }

    /** A file of [elsewhere] that is carried: an app's that is not here, by a name that is a carried file's. */
    private fun waits(f: String): Boolean = split(f)?.first.let { it != null && it !in parts } && !keptAside(f)

    /** Null when any part could not be listed (see [LocalTree.listedFiles]). */
    override fun listedFiles(): Set<String>? {
        val out = HashSet<String>()
        for ((app, t) in parts) for (f in t.listedFiles() ?: return null) out += "$app/$f"
        for (f in elsewhere.listedFiles() ?: return null) if (waits(f)) out += f
        return out
    }

    private fun route(relpath: String): Pair<LocalTree, String>? {
        val (app, rest) = split(relpath) ?: return null
        return parts[app]?.let { it to rest } ?: (elsewhere to relpath)
    }

    override fun read(relpath: String): ByteArray? = route(relpath)?.let { (t, p) -> t.read(p) }
    override fun md5(relpath: String): String? = route(relpath)?.let { (t, p) -> t.md5(p) }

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
        for ((f, s) in elsewhere.statAll() ?: return null) if (waits(f)) out[f] = s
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
        require(com.eumeter.common.CarryNames.carried(relpath)) { "not a carried file's name" }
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

/**
 * [inner] seen from one folder up: every path gains `<prefix>/`. The suite
 * tree knows only `<app>/<path>`; the scoped mirror that carries it speaks
 * in paths from the record's root (`eusuite/<app>/<path>`), the same way a
 * room's scoped run does. Paths outside the prefix don't exist here.
 */
class UnderTree(prefix: String, private val inner: LocalTree) : LocalTree {
    private val dir = prefix.trim('/')

    private fun strip(relpath: String): String? =
        relpath.takeIf { it.startsWith("$dir/") }?.substring(dir.length + 1)?.takeIf { it.isNotEmpty() }

    override fun files(): Set<String> = inner.files().mapTo(HashSet()) { "$dir/$it" }
    override fun listedFiles(): Set<String>? = inner.listedFiles()?.mapTo(HashSet()) { "$dir/$it" }
    override fun read(relpath: String): ByteArray? = strip(relpath)?.let { inner.read(it) }
    override fun md5(relpath: String): String? = strip(relpath)?.let { inner.md5(it) }
    override fun write(relpath: String, bytes: ByteArray) { strip(relpath)?.let { inner.write(it, bytes) } }
    override fun delete(relpath: String) { strip(relpath)?.let { inner.delete(it) } }
    override fun siblingNames(relpath: String): Set<String> = strip(relpath)?.let { inner.siblingNames(it) } ?: emptySet()
    override fun stat(relpath: String): String? = strip(relpath)?.let { inner.stat(it) }
    override fun statAll(): Map<String, String>? = inner.statAll()?.mapKeys { "$dir/${it.key}" }
}

/**
 * THE SUITE'S OWN PASS (docs/EUSUITE.md §2): after the record's pass, in the
 * same run, on the same connection — the family's carry folders mirrored to
 * `<record>/eusuite/` and back.
 *
 *  - [SuiteTree.adopt] first, so files kept for an app that has since
 *    arrived are handed to it before anything is compared;
 *  - then [MirrorSync] scoped to `eusuite/` (the scoping rooms use), in its
 *    carry mode: carry files are never deleted by absence and never
 *    conflict;
 *  - the state passed in is the suite's OWN agreements (never the record's),
 *    so a suite change never makes the record walk again;
 *  - it never throws for a failure of its own: an app that stops answering,
 *    a refused write, a dropped connection end the suite's pass with
 *    [Outcome.error], every agreement made until then checkpointed — the
 *    record's pass has already counted. A Stop ([SyncInterruptedException])
 *    is the one thing passed on, since it stops the whole run.
 *
 * The record is never read: the suite tree is the apps' folders only.
 */
class SuitePass(
    private val suite: SuiteTree,
    private val endpoint: Endpoint,
    private val onProgress: (String) -> Unit = {},
    private val onCheckpoint: (Map<String, FileState>) -> Unit = {},
    /** The part of `eusuite/` this pass looks at: all of it, or [VaultPass]'s. */
    private val scope: String = MirrorSync.SUITE_DIR,
    private val leaveOut: (String) -> Boolean = { false },
    private val turn: (String) -> Int = { 0 },
    /** This device's clock ([MirrorSync]'s, [StatTrust]). */
    private val now: () -> Long = System::currentTimeMillis,
) {
    data class Outcome(
        /** Null when the pass failed before or during the mirror. */
        val result: MirrorSync.Result?,
        /** Files handed from eusync's keeping to their app before the mirror. */
        val adopted: Int,
        val error: Throwable? = null,
        /** This device did not carry eusafe's vault when the pass began ([VaultPass.LEFT]): nothing of it was looked at. */
        val vaultLeft: Boolean = false,
    ) {
        val failed: Boolean get() = error != null
        val moved: Boolean get() = adopted > 0 || (result != null && !SyncNote.isQuiet(result.pulled, result.pushed, result.conflicts, result.deleted))

        /**
         * What moved, per app, in a line: "euweather: 2 down, 1 up". Null
         * when nothing moved. Paths are `eusuite/<app>/…`.
         */
        fun digest(): String? {
            val r = result ?: return null
            val apps = LinkedHashMap<String, IntArray>()
            fun app(path: String) = path.removePrefix("${MirrorSync.SUITE_DIR}/").substringBefore('/')
            for (p in r.pulledPaths) apps.getOrPut(app(p)) { IntArray(2) }[0]++
            for (p in r.pushedPaths) apps.getOrPut(app(p)) { IntArray(2) }[1]++
            if (apps.isEmpty()) return null
            return apps.entries.sortedBy { it.key }.joinToString("; ") { (name, n) ->
                name + ": " + SyncNote.summarise(pulled = n[0], pushed = n[1], conflicts = 0, deleted = 0)
            }
        }

        /** One line for the sync history. */
        fun note(): String = when {
            error != null -> "family apps: stopped, ${error.message ?: error.javaClass.simpleName}; the next run carries on"
            else -> "family apps: " + (digest() ?: result?.note() ?: "nothing to carry")
        }
    }

    fun run(state: MutableMap<String, FileState>): Outcome {
        var adopted = 0
        var mirror: MirrorSync? = null
        var left = false
        // What a pass recorded with a size and time that cannot be believed yet is looked at once more, its tick
        // waited out (StatTrust), so the questions "does something wait here?" need not read it: also for a pass
        // that ended early (its time was up, a file did not come). Its own trouble is nobody's: the pass has counted.
        fun settle() { try { mirror?.settle(state) } catch (e: SyncInterruptedException) { throw e } catch (_: Exception) {} }
        return try {
            adopted = suite.adopt()
            // (read once, as the pass starts: eusafe asks twice, around a pass that was already under way)
            left = suite.vaultLeft
            // what an earlier pass, or one under way as eusafe asked, still says of the vault goes too
            if (left) VaultPass.forget(state)
            val leaveOut: (String) -> Boolean = if (left) { p -> this.leaveOut(p) || VaultPass.isVault(p) } else this.leaveOut
            mirror = MirrorSync(
                UnderTree(MirrorSync.SUITE_DIR, suite), endpoint,
                onProgress = onProgress,
                onCheckpoint = onCheckpoint,
                scope = scope,
                carry = true,
                leaveOut = leaveOut,
                turn = turn,
                now = now,
            )
            val result = mirror.sync(state)
            settle()
            Outcome(result, adopted, vaultLeft = left)
        } catch (e: SyncInterruptedException) {
            onCheckpoint(state)
            throw e
        } catch (e: Exception) {
            settle()
            onCheckpoint(state)
            Outcome(null, adopted, e, left)
        }
    }

    companion object {
        /** The suite's agreements key beside a record's: its own state, never the record's. */
        fun stateKey(recordKey: String): String = "$recordKey#${MirrorSync.SUITE_DIR}"

        /**
         * How often an UNATTENDED quick pass also carries the whole suite. Most carry
         * files are a device's places and settings, not something a person
         * waits on by the second; a full check always carries it,
         * hand-pressed quick syncs never do (they stay seconds). eusafe's vault
         * is the exception: it goes with EVERY run ([VaultPass]).
         */
        const val QUICK_EVERY_MS = 60 * 60_000L
    }
}

/**
 * A computer's carry folder (`~/.local/share/<app>/carry`) as a [LocalTree]:
 * a plain [FileTree] that doesn't list a write in flight (`.<name>.part`,
 * SafeFile's temp, or FileTree's own `<name>.part`) or any dot-file — the
 * same files eu-seam's EuCarry leaves out on the phone. Nor is one of them written, read or deleted here: they are
 * the app's own words on this computer (eu-common CarryNames).
 *
 * [lends]: where files the app lends in pieces can be (CarryLent.From). Said by whoever knows the app; nothing by default.
 * A list in the folder that points anywhere else is mended as the folder is opened, and [mended] says how many lines went.
 */
class CarryFolderTree(private val root: java.io.File, private val lends: com.eumeter.common.CarryLent.From = com.eumeter.common.CarryLent.From.Nothing) : LocalTree {
    private val inner = FileTree(root)
    val mended: Int = runCatching { com.eumeter.common.CarryLent.clean(root, lends) }.getOrDefault(0)

    private fun listed(relpath: String): Boolean = com.eumeter.common.CarryNames.carried(relpath)

    /** Pieces of the app's own large files, read out of those files (eu-common CarryLent). A piece really here goes before one lent. */
    private fun lent() = com.eumeter.common.CarryLent.list(root, lends)

    override fun files(): Set<String> = inner.files().filterTo(HashSet(), ::listed).apply { addAll(lent().keys) }
    override fun listedFiles(): Set<String>? = inner.listedFiles()?.filterTo(HashSet(), ::listed)?.apply { addAll(lent().keys) }
    override fun read(relpath: String): ByteArray? = if (!listed(relpath)) null else inner.read(relpath) ?: com.eumeter.common.CarryLent.bytes(root, relpath, lends)
    // (a piece of a lent file is 500 KB at most, and is never asked: it has no time, so its size is believed, StatTrust)
    override fun md5(relpath: String): String? = if (!listed(relpath)) null else inner.md5(relpath) ?: com.eumeter.common.CarryLent.bytes(root, relpath, lends)?.let { Digest.md5(it) }
    override fun write(relpath: String, bytes: ByteArray) {
        require(listed(relpath)) { "not a carried file's name" }
        inner.write(relpath, bytes)
    }
    override fun delete(relpath: String) { if (listed(relpath)) inner.delete(relpath) }
    override fun siblingNames(relpath: String): Set<String> = inner.siblingNames(relpath)
    private fun here(relpath: String): String? = inner.stat(relpath)?.let { s -> com.eumeter.common.CarryLent.stat(relpath, s.substringBefore(':').toLongOrNull() ?: return s) ?: s }
    override fun stat(relpath: String): String? = here(relpath) ?: if (com.eumeter.common.CarryLent.piece(relpath) != null) lent()[relpath] else null
    override fun statAll(): Map<String, String>? {
        val out = HashMap<String, String>(lent())
        for (f in inner.files()) if (listed(f)) out[f] = here(f) ?: return null
        return out
    }
}
