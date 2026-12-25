package com.eumeter.eusync.core

import com.eumeter.common.EuApps

/**
 * EUSAFE'S VAULT GOES WITH EVERY SYNC (Jim, 2026-12-20: "the vault SHOULD be synced with quick sync").
 *
 * Until then the vault travelled only with the family's whole pass ([SuitePass]): a full check, or at most once an
 * hour on a run nobody asked for. A hand-pressed Quick sync left it behind and said nothing, so a vault just kept
 * with eusync never left the computer and the phone found none.
 *
 * This is the family's pass narrowed to eusafe's own folder, `eusuite/eulock/`: the sealed lines (`vault/`), the
 * vault's header, shared collections and kept files. Everything that is the vault, and nothing else: the sealed
 * BACKUPS of other apps beside it (`backups/`) can be large and wait for the whole pass, and what eusafe keeps for
 * single shared rooms (`with/`) goes to those rooms ([PeoplePass]).
 *
 * Both ways, every time, with no hourly rule and nothing to switch on: the folder itself is listed, so a vault
 * another device sent is found by a device that has never heard of one. Quiet, it costs the listings and no
 * transfer: the record's root, `eusuite/`, `eusuite/eulock/` and the folders of the vault (docs/EUSUITE.md §2).
 * It keeps the family pass's own agreements ([SuitePass.stateKey]), so neither does the other's work again.
 *
 * The lines go first and kept files last: cut short by a large attachment, the passwords are across.
 *
 * eusync opens none of it.
 */
object VaultPass {
    private val APP = EuApps.EUSAFE.carryName
    val DIR = "${MirrorSync.SUITE_DIR}/$APP"
    const val BACKUPS = "backups"

    /** What is eusafe's but not the vault. */
    internal fun leftOut(path: String): Boolean = path.removePrefix("$DIR/").substringBefore('/').let { path.startsWith("$DIR/") && (it == BACKUPS || it == PeoplePass.WITH) }

    /**
     * THIS DEVICE DOES NOT CARRY THE VAULT (Jim, 2026-12-21; eusafe's Travel, docs/EUSAFE.md §14.19). A mark in
     * eusync's own folder for what waits ([SuiteTree]'s `elsewhere`), set and taken away only when eusafe asks
     * (eu-common VaultCarry LEAVE / TAKE). While it is there no pass, this one or the family's, lists, fetches or
     * sends anything of the vault on this device, and nothing of it is kept here: [leave] removes what waited.
     * The sealed backups and what is shared with people are not the vault and go on as before. The record's
     * storage and the other devices are not touched: for them this device has simply stopped syncing the vault.
     */
    const val LEFT = "eulock.left"

    /** A path of the vault itself, from the record's root. */
    fun isVault(path: String): Boolean = path.startsWith("$DIR/") && !leftOut(path)

    fun left(elsewhere: LocalTree): Boolean = elsewhere.read(LEFT) != null

    /** Set the mark, then remove every file of the vault from eusync's own keeping. True when none is left there. */
    fun leave(elsewhere: LocalTree): Boolean {
        elsewhere.write(LEFT, "left\n".toByteArray())
        for (f in elsewhere.files()) if (isVault("${MirrorSync.SUITE_DIR}/$f") || f.startsWith("$APP/eulock.json.kept-")) elsewhere.delete(f)
        return left(elsewhere) && !keeps(elsewhere)
    }

    /** eusync's own keeping still holds something of the vault. */
    fun keeps(elsewhere: LocalTree): Boolean = elsewhere.files().any { isVault("${MirrorSync.SUITE_DIR}/$it") || it.startsWith("$APP/eulock.json.kept-") }

    /** The vault is carried on this device again. */
    fun take(elsewhere: LocalTree) { elsewhere.delete(LEFT) }

    /**
     * What this device agreed about the vault: its files' names, sizes, times and hashes. Gone with the vault when it
     * leaves ([LEFT]; 2026-12-25: a device looked through on a trip still said which files the vault had and how
     * large). Nothing is lost by it: carried again, the pass compares everything anew. True when there was any.
     */
    fun forget(state: MutableMap<String, FileState>): Boolean = state.keys.removeAll { isVault(it) }

    private fun turn(path: String): Int = when (path.removePrefix("$DIR/").substringBefore('/')) { "vault" -> 0; "files" -> 2; else -> 1 }

    /**
     * One pass. [eusafe]: its carry folder on this device, or null where eusafe is not here or not letting eusync
     * carry: what arrives then waits in [elsewhere] (the family pass's own folder for that) until it is.
     * [state]: the family pass's agreements.
     */
    fun run(
        eusafe: LocalTree?, elsewhere: LocalTree, endpoint: Endpoint, state: MutableMap<String, FileState>,
        onProgress: (String) -> Unit = {}, onCheckpoint: (Map<String, FileState>) -> Unit = {},
    ): SuitePass.Outcome {
        val parts = if (eusafe == null) emptyMap() else mapOf(APP to PeoplePass.own(eusafe))
        return SuitePass(SuiteTree(parts, elsewhere), endpoint, onProgress, onCheckpoint, scope = DIR, leaveOut = ::leftOut, turn = ::turn).run(state)
    }

    /**
     * Is something of the vault here that eusync has not sent yet? From this device alone, no network: a file with no
     * agreement, or whose size or time is not the agreed one. Null: eusafe did not answer, or has no vault in its
     * carry folder. What eusync just brought is agreed as it is written, so it does not count.
     * A size and time that are the agreed ones but cannot be believed yet ([StatTrust]: the file was written within
     * the same tick as eusync's look at it) are settled by reading the file: eusafe's "everything is sent", and its
     * Remove this device, rest on this answer.
     */
    fun waiting(eusafe: LocalTree, state: Map<String, FileState>, now: Long = System.currentTimeMillis()): Boolean? {
        val own = PeoplePass.own(eusafe)
        val mine = own.statAll()?.filterKeys { !leftOut("$DIR/$it") } ?: return null
        if (mine.isEmpty()) return null
        return mine.any { (p, stat) -> !StatTrust.unchanged(state["$DIR/$p"], stat, now, p) { own.md5(p) } }
    }

    /**
     * The record's storage holds an eusafe vault, as far as this device's agreements say (no network). Null: no
     * vault pass has finished here yet ([vaultAt] 0), so it cannot say: the family pass shares these agreements and,
     * cut short, holds no eulock key without that meaning "none" (2026-12-21 recheck). eusafe then keeps asking, and
     * never takes "not yet looked" for "no vault". A "yes" needs no finished pass: any agreed vault file is one.
     */
    fun stored(state: Map<String, FileState>, vaultAt: Long): Boolean? {
        val any = state.keys.any { it.startsWith("$DIR/vault/") || it == "$DIR/eulock.json" }
        return if (any) true else if (vaultAt <= 0L) null else false
    }

    /** What a run's own line adds when the vault could not go: the run is then not a plain success. */
    fun problem(outcome: SuitePass.Outcome): String? =
        outcome.error?.let { "eusafe\u2019s vault was NOT carried: ${it.message?.take(200) ?: it.javaClass.simpleName}" }

    /** One line for the history; null when there is nothing to say (nothing moved, nothing failed). */
    fun note(outcome: SuitePass.Outcome): String? = problem(outcome) ?: outcome.takeIf { it.moved }?.let { o ->
        val up = o.result?.pushed ?: 0; val down = (o.result?.pulled ?: 0) + o.adopted
        "eusafe\u2019s vault: " + listOfNotNull("sent".takeIf { up > 0 }, "brought here".takeIf { down > 0 }).joinToString(", ").ifEmpty { "settled" }
    }

    /** How a run that has the record's note says the vault's part ([VaultPass.note]). */
    fun withRecord(record: String, vault: String?): String = if (vault == null) record else "$record \u00b7 $vault"
}
