package com.eumeter.keys.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.SettingsBackupRestore
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.eumeter.common.EuApps
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.Kinds

/**
 * KEEPING EUMETER'S RECORD SAFE, at the front of eusafe (Jim, 2026-11-26: "eusafe should
 * probably right at front welcome tell users about how to secure their record … beside the
 * password manager"). Since 2026-12-20 it is one of home's rows ([SafeRows]), beside the passwords, always. Only what is built is offered: sealed, versioned backups of the record
 * that only the 24 words open (Protect, docs/EUSAFE_PROTECT.md), and the words themselves.
 * Sealing the record where it lives is built but not deployed (docs/RECORD_SEAL.md), and
 * Protect's page says so rather than implying it.
 */

/** The welcome's door to Protect: set-up ends on the Protect page instead of an editor. */
const val DOOR_PROTECT = "protect"

/** The welcome's door for someone coming from another password manager: set-up ends on "Bring in passwords". */
const val DOOR_IMPORT = "import"

/** What the record wants next; one thing at a time. */
enum class RecordStep { SwitchOn, Fix, Words, Done }

/** The record's next step, or null when it has no row (no Protect here, eumeter not installed, not yet looked). */
fun recordStep(model: LockModel): RecordStep? {
    val pm = model.protect ?: return null
    if (!pm.lookedInstalled || EuApps.EUMETER !in pm.installed) return null
    val s = pm.state
    val a = s.app(EuApps.EUMETER.name)
    return when {
        !a.on -> RecordStep.SwitchOn
        !s.hasDestination() || (a.lastError.isNotEmpty() && a.lastErrorAt >= a.lastOk) -> RecordStep.Fix
        model.record?.wordsKept == false -> RecordStep.Words
        else -> RecordStep.Done
    }
}

/** The record's backup now, in a line: for its row on home. */
fun recordLine(model: LockModel): String {
    val s = model.protect?.state ?: return ""
    val a = s.app(EuApps.EUMETER.name)
    return when {
        !a.on -> "Not backed up by eusafe yet"
        !s.hasDestination() -> "Backups on, but nowhere chosen to keep them"
        a.lastError.isNotEmpty() && a.lastErrorAt >= a.lastOk -> "Last backup failed ${ProtectModel.whenWords(a.lastErrorAt)}: ${a.lastError}"
        a.lastOk > 0 -> "Backed up ${ProtectModel.whenWords(a.lastOk)}" + (if (a.lastWhere.isNotEmpty()) ", in ${a.lastWhere}" else "")
        else -> "Backups on; the first one runs next"
    }
}

/** What a row of [SafeRows] leads to. */
enum class Spot { Passwords, BringIn, Other, Record, Devices, Words }

/**
 * WHAT EUSAFE KEEPS, IN THE SAME FEW ROWS ALWAYS (2026-12-20, Jim: the welcome page "has several things to do but soon as
 * you do one the other seem lost"; "be similar no matter how far along you are as a user"). The welcome page and home draw
 * these, same order, same icons, same names: before set-up a row says what it is for, afterwards how it stands now.
 * Doing one never makes another go. On the welcome page the last two are its own two doors and the step after the
 * passphrase, so they come once there is a vault.
 */
@Composable
fun SafeRows(model: LockModel, welcome: Boolean = false, go: (Spot) -> Unit) {
    val pm = model.protect
    LaunchedEffect(Unit) { pm?.lookInstalled() }
    val p = model.platform
    val d = p.deviceWord
    val can = welcome || !model.readOnly
    val kept = if (welcome) emptyList() else model.vault.kept
    val byKind = androidx.compose.runtime.remember(kept) { kept.groupBy { Kinds.groupOf(it.current) } }
    val logins = byKind[EntryVersion.KIND_LOGIN].orEmpty()
    val codes = androidx.compose.runtime.remember(logins) { logins.count { it.current.totp.isNotBlank() } }
    val others = Kinds.ALL.filter { it.id != EntryVersion.KIND_LOGIN }.mapNotNull { k -> byKind[k.id]?.let { k to it.size } } 

    Door(Icons.Outlined.Key, "Passwords",
        if (logins.isEmpty()) "Your logins and one-time codes, filled in for you in ${p.fillWhere}." else "${logins.size} ${if (logins.size == 1) "login" else "logins"}" + (if (codes > 0) ", $codes with a one-time code" else "")) { go(Spot.Passwords) }
    if (logins.isEmpty()) Door(Icons.Outlined.FileDownload, "Bring in passwords", "From 1Password, Bitwarden or a browser, all at once. You see what comes in first.", enabled = can) { go(Spot.BringIn) }
    Door(Icons.Outlined.Shield, "Other things to keep",
        if (others.isEmpty()) "A recovery code, a PIN, a payment card, Wi-Fi, a passport." else others.joinToString(", ") { (k, n) -> if (n == 1) "1 ${k.one.replaceFirstChar { c -> if (k.one.startsWith("Wi-Fi")) c else c.lowercaseChar() }}" else "$n ${k.many.replaceFirstChar { c -> if (k.many.startsWith("Wi-Fi")) c else c.lowercaseChar() }}" }) { go(Spot.Other) }
    if (pm != null && pm.lookedInstalled && EuApps.EUMETER in pm.installed) Door(Icons.Outlined.SettingsBackupRestore, "Your eumeter record",
        if (welcome) "A locked copy every day, so a lost $d or a bad sync can be undone." else recordLine(model)) { go(Spot.Record) }
    if (welcome) return
    val r = model.record
    if (model.withEusync) LaunchedEffect(Unit) { model.followEusync() }
    Door(Icons.Outlined.Devices, "Your other devices", when {
        model.withEusync -> eusyncStanding(model).short
        r == null || r.folderRef.isEmpty() -> "Everything is on this $d only"
        model.folderStatus is com.eumeter.keys.core.VaultSession.FolderStatus.Unavailable -> "${r.folderLabel} can't be reached now. Changes wait on this $d."
        model.pending -> "Some changes have not reached ${r.folderLabel} yet. They are safe on this $d."
        else -> "A locked copy is kept in ${r.folderLabel}"
    }) { go(Spot.Devices) }
    Door(Icons.Outlined.Edit, "Recovery words", if (r?.wordsKept == true) "Written down" else "Not written down yet") { go(Spot.Words) }
}
