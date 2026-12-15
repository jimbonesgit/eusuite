package com.eumeter.keys.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.keys.core.Breach
import com.eumeter.keys.core.EntryHistory
import java.security.SecureRandom
import java.text.DateFormat
import java.util.Date

/**
 * WHO CARRIES THE KNOWN-BREACH QUESTION for eusafe on this device
 * (docs/EUSAFE.md §14.9). eusafe has no internet, so the one request the
 * check needs is made by a family app that has it. The desktop's is
 * eubrowser, through the bridge it already fills logins by; a device with no
 * such app has no carrier, and the check is then not offered there.
 *
 * A carrier here is only its name and whether it can be reached: the work
 * itself is handed out by [BreachCheck.work] to whoever the platform lets ask.
 */
interface BreachCarrier {
    /** The app, as the person knows it: "eubrowser". */
    val name: String
    /** Null when the carrier is set up to ask; otherwise, in words, what is missing and where to change it. */
    fun missing(): String?
    /** One sentence: when the carrier asks for work ("while it is open, with … on"). */
    val asksWhen: String
    /** The end of "nothing that names you or eusafe: …": what the request looks like from outside. */
    val looks: String
}

/**
 * The known-breach check as the model runs it: the switch, one run at a
 * time, and the write of what came back. The arithmetic and the reading of
 * answers are eusafe-core's [Breach]; nothing here reaches a network either.
 *
 * A run exists only in memory and only while the vault is open: it is
 * dropped at lock, and what it had not yet written is asked again later.
 */
class BreachCheck(private val model: LockModel) {
    /** The date and time, for "asked on" and the gaps between runs. (Another clock only in tests.) */
    @Volatile var wall: () -> Long = System::currentTimeMillis
    /** How long a carrier has to bring back what it was handed before it is handed out again (ms), and how often. */
    @Volatile var answerMs: Long = 90_000
    @Volatile var tries: Int = 3

    sealed interface State {
        data object Idle : State
        /** [handed]: a carrier has taken work (false: still waiting for one to ask). */
        class Running(val total: Int, val answered: Int, val failed: Int, val handed: Boolean, val asked: Boolean) : State
        class Done(val at: Long, val total: Int, val answered: Int, val failed: Int, val errors: List<String>, val asked: Boolean, val kept: String?) : State
    }

    var state by mutableStateOf<State>(State.Idle); private set

    @Volatile private var run: Breach.Run? = null
    @Volatile private var lastRunAt = 0L
    private val random = SecureRandom()

    val on: Boolean get() = model.record?.breachOn == true

    private fun newId() = ByteArray(12).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }

    private fun show(r: Breach.Run, handed: Boolean) { state = State.Running(r.total, r.answered, r.failed, handed, r.asked) }

    /** The person's press on "Check now": every password is asked about. False when it cannot start (off, locked, nothing to ask). */
    @Synchronized fun checkNow(): Boolean {
        if (!on) return false
        val vault = model.openState() ?: return false
        val passwords = Breach.judged(vault).map { it.current.password }
        if (passwords.isEmpty()) return false
        val r = Breach.Run(newId(), passwords, Breach.Stored.read(vault)?.salt ?: ByteArray(16).also { random.nextBytes(it) }, asked = true, random = random, clock = { wall() }, answerMs = answerMs, tries = tries)
        run = r
        stamp()
        show(r, false)
        return true
    }

    /** The run in hand is let go; what it has brought back so far is kept. */
    @Synchronized fun cancel() {
        val r = run ?: return
        run = null
        finish(r, cancelled = true)
    }

    private fun stamp() { lastRunAt = wall(); model.breachRan(lastRunAt) }

    /** The passwords a quiet run would ask about now: never asked, or last asked [Breach.RECHECK_DAYS] days ago or more. */
    private fun due(vault: com.eumeter.keys.core.VaultState, now: Long): List<String> {
        val stored = Breach.Stored.read(vault)
        return Breach.judged(vault).map { it.current.password }.distinct().filter { p ->
            val r = stored?.of(p)
            r == null || now - r.at >= Breach.RECHECK_DAYS * Breach.DAY_MS || r.at > now
        }
    }

    class Work(val job: String, val prefixes: List<String>)

    /**
     * A CARRIER ASKS FOR WORK: up to [max] five-character prefixes to fetch,
     * or null when there is nothing to do (off, locked, no run and no quiet
     * run due). This is where a quiet run begins: only when the check is on,
     * the vault is open, the last run on this device began a day ago or more,
     * and some password is due.
     */
    @Synchronized fun work(max: Int): Work? {
        if (!on) return null
        val vault = model.openState() ?: return null
        var r = run
        if (r == null) {
            val now = wall()
            val last = maxOf(lastRunAt, model.record?.breachRunAt ?: 0)
            if (last <= now && now - last < Breach.QUIET_GAP_MS) return null
            val passwords = due(vault, now)
            if (passwords.isEmpty()) return null
            r = Breach.Run(newId(), passwords, Breach.Stored.read(vault)?.salt ?: ByteArray(16).also { random.nextBytes(it) }, asked = false, random = random, clock = { wall() }, answerMs = answerMs, tries = tries)
            run = r
            stamp()
        }
        val prefixes = r.take(max)
        if (r.finished) { run = null; finish(r) } else show(r, true)
        return if (prefixes.isEmpty()) null else Work(r.id, prefixes)
    }

    /** What the carrier brought back for [prefix] of run [job]. Null: taken. Otherwise why not ("no-such-job", "not-asked", or what was wrong with the answer). */
    @Synchronized fun answer(job: String, prefix: String, body: String): String? {
        val r = run?.takeIf { it.id == job } ?: return NO_JOB
        val refused = r.answer(prefix, body)
        after(r)
        return refused
    }

    /** The carrier could not fetch [prefix] ([why], in words). False: nothing of that name is waiting. */
    @Synchronized fun failed(job: String, prefix: String, why: String): Boolean {
        val r = run?.takeIf { it.id == job } ?: return false
        val known = r.fail(prefix, why)
        after(r)
        return known
    }

    private fun after(r: Breach.Run) {
        // (handing out again what failed, and giving up what has used its tries, happens at the next take)
        if (r.finished) { run = null; finish(r) } else show(r, true)
    }

    private fun finish(r: Breach.Run, cancelled: Boolean = false) {
        val results = r.results()
        val at = wall()
        state = State.Done(at, r.total, r.answered, r.failed, r.errors + listOfNotNull("stopped before the end".takeIf { cancelled }), r.asked, null)
        if (results.isEmpty()) return
        model.launch {
            val kept = try {
                if (model.changeNow { s -> Breach.keep(s, r.salt, results); true } == null) "The vault locked before the answers were kept: they will be asked again." else null
            } catch (e: Exception) { "The answers could not be kept: ${e.message ?: e.javaClass.simpleName}." }
            (state as? State.Done)?.takeIf { it.at == at }?.let { state = State.Done(it.at, it.total, it.answered, it.failed, it.errors, it.asked, kept) }
        }
    }

    /** The vault locked: a run holds hashes of its passwords, so it goes with the keys. */
    @Synchronized fun locked() { run = null; if (state is State.Running) state = State.Idle }

    /** Switched off: nothing more is handed out. */
    @Synchronized fun off() { run = null; if (state is State.Running) state = State.Idle }

    /** Every kept answer forgotten (the person asked). */
    fun forget() = model.change { s -> Breach.forget(s) }

    companion object { const val NO_JOB = "no-such-job" }
}

// ---- the pages -------------------------------------------------------------------------

private fun day(): DateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM)

/** "Seen 3 861 493 times in known breaches. Asked 14 Dec 2026 of Pwned Passwords (api.pwnedpasswords.com)." */
internal fun breachFigures(r: Breach.Result, source: String): String =
    (if (r.found) "Seen ${Breach.times(r.count)} in known breaches." else "Not in known breaches.") + " Asked ${day().format(Date(r.at))} of $source."

/**
 * On an entry's own page: what was found for the password it has now, with
 * the figure, the date and the source. Amber when found (news the person
 * could not have known); a quiet line when it was asked and not found;
 * nothing when it was never asked or the password changed since.
 */
@Composable
internal fun BreachLine(model: LockModel, h: EntryHistory) {
    val vault = model.vault
    val r = remember(vault, h.uid) { Breach.of(vault, h) } ?: return
    val source = remember(vault) { Breach.Stored.read(vault)?.source ?: Breach.SOURCE }
    SelectionContainer {
        if (r.found) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("This password is in known breaches", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(breachFigures(r, source) + " Whoever tries known passwords tries this one: change it where it is used, then here.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else Text(breachFigures(r, source), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Password health's part: the entries found, each with its figures, and the door to the check's own page. */
@Composable
internal fun BreachSection(model: LockModel, open: (String) -> Unit, settings: () -> Unit) {
    val vault = model.vault
    val r = remember(vault) { Breach.report(vault) }
    Section(if (r.found.isEmpty()) "Found in known breaches" else "Found in known breaches (${r.found.size})")
    when {
        r.answered == 0 -> Hint("Not asked. eusafe has no internet, so by itself it cannot tell whether a password is in the lists of passwords found in breaches. " +
            "The check below can ask, through another app, five characters of a hash at a time.")
        r.found.isEmpty() -> Hint("None of the ${counted(r.answered, "password", "passwords")} asked about.")
        else -> Text(if (r.found.size == 1) "1 entry has a password that is in known breaches." else "${r.found.size} entries have a password that is in known breaches.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
    r.found.forEach { f ->
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            EntryRow(f.entry, copies = false) { open(f.entry.uid) }
            SelectionContainer { Text(breachFigures(f.result, r.source), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 14.dp)) }
        }
    }
    if (r.answered > 0) Hint(asked(r))
    NavRow("Known-breach check", if (model.breach.on) "On, on this ${model.platform.deviceWord}. What is sent, to whom, and Check now" else "Off on this ${model.platform.deviceWord}. What it would send, and to whom", settings)
}

/** "Asked about: 41 of 43 passwords, between 12 Dec 2026 and 14 Dec 2026. Source: …" */
private fun asked(r: Breach.Report): String {
    val d = day()
    val a = d.format(Date(r.oldest)); val b = d.format(Date(r.newest))
    return "Asked about: ${r.answered} of ${counted(r.judged, "password", "passwords")}, " + (if (a == b) "on $a" else "between $a and $b") + ". Source: ${r.source}." +
        (if (r.waiting > 0) " ${counted(r.waiting, "password has", "passwords have")} not been asked about (new or changed since, or not answered)." else "") +
        " An answer is the service's word on that day; a password not found may still be known to someone."
}

/**
 * The check's own page: what it is, exactly what leaves the device and who
 * learns what, the switch (off until the person turns it on), Check now, and
 * what the last run did.
 */
@Composable
fun BreachPage(model: LockModel, back: () -> Unit) {
    val p = model.platform
    val carrier = p.breachCarrier
    val vault = model.vault
    val r = remember(vault) { Breach.report(vault) }
    val distinct = remember(vault) { Breach.judged(vault).map { it.current.password }.distinct().size }
    var askForget by remember { mutableStateOf(false) }
    Page("Known-breach check", onBack = back) {
        Hint("Whether a password of yours is in the published lists of passwords found in breaches. Such a password is among the first tried by anyone who guesses, however long it is.")
        if (carrier == null) {
            Warning("Not offered on this ${p.deviceWord}. eusafe has no internet and gets none for this, and no app on this ${p.deviceWord} carries the question for it. " +
                "What a computer of yours found is kept in the vault and shows here and in Password health all the same.")
        } else {
            Section("What is sent, and who learns what")
            Hint("eusafe has no internet and gets none for this. ${carrier.name} asks in its place.")
            Hint("What leaves this ${p.deviceWord}, for each different password: the first 5 of the 40 characters of its SHA-1 hash, in one request by ${carrier.name} to " +
                "api.pwnedpasswords.com (https). No account, no cookie, nothing that names you or eusafe: ${carrier.looks}.")
            Hint("What comes back: every hash the service knows that begins with those 5 characters, several hundred, each with how often that password was seen. " +
                "eusafe looks for yours among them here, in memory.")
            Hint("What the service learns: those beginnings, when they were asked, and the internet address they came from; so also roughly how many different passwords you keep. " +
                "A beginning is one of about a million, and each fits countless passwords: none can be worked out from it.")
            Hint("What ${carrier.name} learns: the same beginnings and the answers. Never a password, a whole hash, which entry a beginning belongs to, or whether anything was found.")
            Hint("What nobody but eusafe learns: your passwords, the other 35 characters of each hash, and the result.")
            Hint("What it cannot promise: an answer is the service's word, carried by ${carrier.name}. eusafe checks its shape, not its truth.")

            Section("On this ${p.deviceWord}")
            val missing = carrier.missing()
            SwitchRow("Check my passwords against known breaches", model.breach.on,
                detail = "Off until you switch it on, here. Each ${p.deviceWord} of yours has its own switch; what one finds shows on all.") { model.setBreachOn(it) }
            if (model.breach.on) {
                if (missing != null) Warning(missing)
                Hint("Check now asks about every password: $distinct ${if (distinct == 1) "request" else "requests"} for your ${counted(distinct, "different password", "different passwords")}. " +
                    "By itself, quietly: a password is asked about again no sooner than ${Breach.RECHECK_DAYS} days after its last answer, a new or changed one with the next quiet run, " +
                    "and a quiet run begins at most once a day, while eusafe is unlocked. ${carrier.asksWhen}")
                val s = model.breach.state
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { model.breach.checkNow() }, enabled = s !is BreachCheck.State.Running && distinct > 0 && missing == null) { Label("Check now") }
                    if (s is BreachCheck.State.Running) TextButton(onClick = { model.breach.cancel() }) { Label("Stop") }
                }
                when (s) {
                    BreachCheck.State.Idle -> Unit
                    is BreachCheck.State.Running -> Hint(
                        if (!s.handed) "Waiting for ${carrier.name} to ask for the work (${counted(s.total, "request", "requests")}). ${carrier.asksWhen}"
                        else "Asking: ${s.answered} of ${s.total} answered" + (if (s.failed > 0) ", ${s.failed} not answered" else "") + ".")
                    is BreachCheck.State.Done -> {
                        Hint("${if (s.asked) "Checked" else "Checked quietly"} ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.at))}: " +
                            "${counted(s.total, "request", "requests")}, ${s.answered} answered" + (if (s.failed > 0) ", ${s.failed} not answered" else "") + "." +
                            (if (s.errors.isNotEmpty()) " Why not: " + s.errors.joinToString("; ") + "." else ""))
                        s.kept?.let { Warning(it) }
                    }
                }
            } else Hint("Off. Nothing is sent, by eusafe or for it.")
        }
        Section("What was found")
        when {
            r.answered == 0 -> Hint("Nothing has been asked yet.")
            r.found.isEmpty() -> Hint("None of the ${counted(r.answered, "password", "passwords")} asked about is in known breaches.")
            else -> Text(if (r.found.size == 1) "1 entry has a password that is in known breaches. Password health lists it." else "${r.found.size} entries have a password that is in known breaches. Password health lists them.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        if (r.answered > 0) {
            Hint(asked(r))
            Hint("Kept sealed in the vault, per password: how often it was seen and when that was asked. A password that changes loses its answer at once.")
            if (!model.readOnly) TextButton(onClick = { askForget = true }) { Label("Forget the answers") }
        }
        Fold("The method", "How five characters can answer the question.") {
            Hint("A hash is a fixed scramble of a text: SHA-1 turns any password into 40 characters (0 to 9 and A to F), always the same for the same password, " +
                "and there is no way back from the hash to the password but trying passwords. The service keeps the hashes of the passwords found in breaches. " +
                "Asked for the 5 characters a hash begins with, it answers with every hash it has that begins so, less those 5 characters, and a count for each. " +
                "Whoever asks then looks for the remaining 35 characters of their own hash in that list. The service sees a beginning shared by all those hashes " +
                "and by any number of passwords it has never seen, and is not told which of them was meant, or whether any was.")
            Hint("eusafe asks for the answers padded: the service then adds made-up rows with a count of 0, so that every answer is about the same size and its size says nothing. " +
                "Those rows are left out. Beginnings are asked in a mixed order, one after another, with short pauses.")
        }
    }
    if (askForget) AlertDialog(
        onDismissRequest = { askForget = false },
        title = { Text("Forget the answers?") },
        text = { Text("What was found, and when, is no longer shown on any device, and the next check asks again. The vault never rewrites its past: the earlier sealed lines stay in its files, as every entry's earlier versions do.") },
        confirmButton = { TextButton(onClick = { askForget = false; model.breach.forget() }) { Label("Forget") } },
        dismissButton = { TextButton(onClick = { askForget = false }) { Label("Cancel") } },
    )
}
