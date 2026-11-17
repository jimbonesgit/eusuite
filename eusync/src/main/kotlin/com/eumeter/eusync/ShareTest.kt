package com.eumeter.eusync

import androidx.compose.foundation.layout.Column
import com.eumeter.ui.files.EuLabel
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import com.eumeter.eusync.core.DriveRest
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * THE DRIVE SHARING EXPERIMENT — four facts the fixed-file room design
 * rests on, tested with two phones before any of it is built.
 *
 * eusync holds `drive.file`: it can read files it created or the user
 * picked, and picking a FOLDER does not cover the files another person's
 * device put inside it (2026-09-13: "opened, but can't see anything inside
 * it"). The proposed way round is that the host's app creates every file
 * a room will ever have, up front, and a joiner picks those files once.
 * That only works if:
 *
 *  1. a file the joiner picked stays readable after the host rewrites it
 *     in place (journals and data.json are rewritten constantly);
 *  2. the joiner can upload INTO a host-owned picked file (the joiner's
 *     journal lives in a slot the host created);
 *  3. the chooser lets several files be picked at once (a room is a
 *     handful of files; one screen, not one per file);
 *  4. the same account's other device inherits the pick (the desktop is a
 *     different OAuth client in the same project) — tested from the
 *     desktop's own Drive sharing test with an id copied from here.
 *
 * Plus two things worth knowing: does a listing of the folder now show the
 * picked files (the sync engine lists), and is an UNPICKED file in the
 * same folder still invisible (the model says it must be).
 *
 * The host side makes a small folder under the record with three files;
 * the joiner picks two of them. Every step reports in words that can be
 * copied. Nothing here touches a real room.
 */
class ShareTest(private val store: EusyncStore) {
    private val stamp = SimpleDateFormat("HH:mm:ss", Locale.US)
    private fun now() = stamp.format(Date())

    private fun state(): JSONObject =
        runCatching { JSONObject(store.shareTest ?: "{}") }.getOrDefault(JSONObject())
    private fun save(o: JSONObject) { store.shareTest = o.toString() }

    /** How long either side waits for the other phone, at most. Under the
     *  job watchdog's ten minutes. */
    private val waitMs = 8 * 60_000L
    private val pollMs = 3_000L

    // ── Host: ONE tap ─────────────────────────────────────────────────
    /**
     * Create the files, share the folder, then WAIT for the joiner and
     * drive the rest by writing into the files both sides can see.
     *
     * Protocol, all through Drive:
     *  - a.txt v1 carries b.txt's id (the joiner never gets to pick b).
     *  - the joiner writes its first findings into slot.txt → the host sees
     *    them (fact 2 both ways) and rewrites a.txt to v2.
     *  - the joiner sees v2 (fact 1) and writes its verdicts into slot.txt.
     *  - the host reads slot.txt and prints everything.
     */
    fun runHost(rest: DriveRest, recordFolderId: String, joinerEmail: String, progress: (String) -> Unit): String {
        val email = joinerEmail.trim()
        progress("Creating the test files\u2026")
        val folder = rest.listChildren(recordFolderId).firstOrNull { it.isFolder && it.name == "share-test" }?.id
            ?: rest.createFolder(recordFolderId, "share-test")
        // A fresh run: previous files go, so stale content cannot pass as news.
        rest.listChildren(folder).forEach { runCatching { rest.delete(it.id) } }
        val b = rest.uploadNew(folder, "b.txt", "host b v1 @ ${now()}".toByteArray()).first
        val a = rest.uploadNew(folder, "a.txt", "host v1 @ ${now()}\nb=$b".toByteArray()).first
        val slot = rest.uploadNew(folder, "slot.txt", ByteArray(0)).first
        if (email.isNotBlank()) rest.grantWriter(folder, email)
        save(JSONObject().put("folderId", folder).put("aId", a).put("slotId", slot).put("bId", b).put("role", "host"))
        val out = StringBuilder()
        out.appendLine("Test folder ready" + (if (email.isNotBlank()) ", shared with $email" else "") + ".")
        out.appendLine("On the other phone: Drive sharing test \u2192 Run as joiner, and pick a.txt + slot.txt in share-test under Shared with me.")

        // Wait for the joiner's first write.
        val t0 = System.currentTimeMillis()
        var first: String? = null
        while (System.currentTimeMillis() - t0 < waitMs) {
            progress("Waiting for the joiner to pick and write (${(System.currentTimeMillis() - t0) / 1000}s)\u2026")
            val text = runCatching { String(rest.download(slot), Charsets.UTF_8) }.getOrDefault("")
            if (text.isNotBlank()) { first = text; break }
            Thread.sleep(pollMs)
        }
        if (first == null) {
            out.appendLine("\nNo write from the joiner within ${waitMs / 60_000} minutes. Run again once they are ready.")
            return out.toString()
        }
        out.appendLine("\nJoiner's first findings (read from slot.txt, a file this phone created):")
        out.appendLine(first.trim().prependIndent("  "))
        out.appendLine("\u2192 FACT 2 (joiner writes into a host-created file; host reads it): YES")

        progress("Rewriting a.txt in place\u2026")
        rest.uploadUpdate(a, "host v2 @ ${now()}\nb=$b".toByteArray())

        // Wait for the joiner's verdict on the rewrite.
        val t1 = System.currentTimeMillis()
        var verdict: String? = null
        while (System.currentTimeMillis() - t1 < waitMs) {
            progress("Waiting for the joiner to re-read a.txt (${(System.currentTimeMillis() - t1) / 1000}s)\u2026")
            val text = runCatching { String(rest.download(slot), Charsets.UTF_8) }.getOrDefault("")
            if ("fact1=" in text) { verdict = text; break }
            Thread.sleep(pollMs)
        }
        if (verdict == null) {
            out.appendLine("\nThe joiner never reported on the rewrite (${waitMs / 60_000} minutes).")
            return out.toString()
        }
        out.appendLine("\nJoiner's final report:")
        out.appendLine(verdict.trim().prependIndent("  "))
        out.appendLine()
        out.appendLine("SUMMARY")
        out.appendLine("  fact 1 (picked file readable after in-place rewrite): " + (if ("fact1=yes" in verdict) "YES" else "NO"))
        out.appendLine("  fact 2 (joiner \u2192 host through a host-created file): YES")
        out.appendLine("  fact 3 (several files in one pick): " + (if ("fact3=yes" in verdict) "YES" else "NO"))
        out.appendLine("  listing shows picked files: " + (if ("list=yes" in verdict) "YES" else "NO"))
        out.appendLine("  unpicked file invisible: " + (if ("unpicked=invisible" in verdict) "YES" else "NO \u2014 it was readable"))
        return out.toString()
    }

    // ── Joiner: ONE tap + the pick ────────────────────────────────────
    /**
     * Everything after the chooser closes, automatically: name the picks,
     * read a.txt, learn b's id from it, try b (must fail), list the folder,
     * write the findings into slot.txt, then wait for the host's rewrite
     * and write the verdict.
     */
    fun runJoinerAfterPick(rest: DriveRest, ids: List<String>, progress: (String) -> Unit): String {
        val out = StringBuilder()
        progress("Naming the picked files\u2026")
        val named = ids.map { id -> id to runCatching { rest.getMeta(id).name }.getOrDefault("?") }
        out.appendLine("Chooser returned ${ids.size} id(s): " + named.joinToString { "${it.second}=${it.first}" })
        val fact3 = ids.size >= 2
        val a = named.firstOrNull { it.second == "a.txt" }?.first
        val slot = named.firstOrNull { it.second == "slot.txt" }?.first
        if (a == null || slot == null) {
            out.appendLine("a.txt and slot.txt were not both picked \u2014 run again and select both.")
            return out.toString()
        }
        save(JSONObject().put("role", "joiner").put("aId", a).put("slotId", slot))

        progress("Reading a.txt\u2026")
        val a1 = runCatching { String(rest.download(a), Charsets.UTF_8) }
            .getOrElse { return out.appendLine("Reading a.txt FAILED: ${it.message} \u2014 a picked file is not readable at all.").toString() }
        out.appendLine("a.txt reads: \u201C${a1.lines().first()}\u201D (baseline: a picked file is readable)")
        val bId = a1.lines().firstOrNull { it.startsWith("b=") }?.removePrefix("b=")?.trim()

        progress("Trying b.txt, which was never picked\u2026")
        val unpicked = if (bId.isNullOrBlank()) "unknown (no b id in a.txt)" else {
            runCatching { String(rest.download(bId), Charsets.UTF_8) }
                .fold({ "READABLE \u2014 unexpected" }, { "invisible (${it.message?.take(60)})" })
        }
        out.appendLine("b.txt (never picked): $unpicked")

        progress("Listing the folder\u2026")
        val folder = runCatching { rest.parentsOf(a).firstOrNull() }.getOrNull()
        val listed = folder?.let { f -> runCatching { rest.listChildren(f).map { it.name } }.getOrNull() }
        out.appendLine("Listing the folder shows: " + (listed?.joinToString()?.ifBlank { "nothing" } ?: "failed"))

        progress("Writing findings into slot.txt\u2026")
        val findings = "joiner @ ${now()}\npicked=${ids.size}\nfact3=${if (fact3) "yes" else "no"}\n" +
            "aread=ok\nlist=${if (!listed.isNullOrEmpty()) "yes" else "no"}\n" +
            "unpicked=${if (unpicked.startsWith("invisible")) "invisible" else "readable"}\n"
        runCatching { rest.uploadUpdate(slot, findings.toByteArray()) }
            .getOrElse { return out.appendLine("Writing slot.txt FAILED: ${it.message} \u2192 upload into a host-owned picked file: NO.").toString() }
        out.appendLine("Wrote findings into slot.txt (upload into a host-owned picked file accepted).")

        // Wait for the host to rewrite a.txt.
        val t0 = System.currentTimeMillis()
        var v2: String? = null
        while (System.currentTimeMillis() - t0 < waitMs) {
            progress("Waiting for the host's rewrite of a.txt (${(System.currentTimeMillis() - t0) / 1000}s)\u2026")
            val text = runCatching { String(rest.download(a), Charsets.UTF_8) }.getOrNull()
            if (text != null && text.startsWith("host v2")) { v2 = text; break }
            if (text == null) { v2 = ""; break }
            Thread.sleep(pollMs)
        }
        val fact1 = when {
            v2 == null -> "unknown (the host never rewrote within ${waitMs / 60_000} minutes)"
            v2.isEmpty() -> "NO \u2014 a.txt became unreadable after the host's rewrite"
            else -> "YES \u2014 now reads \u201C${v2.lines().first()}\u201D"
        }
        out.appendLine("\nFACT 1 (picked file readable after in-place rewrite): $fact1")
        val verdict = findings + "fact1=${if (fact1.startsWith("YES")) "yes" else "no"}\n"
        runCatching { rest.uploadUpdate(slot, verdict.toByteArray()) }
        out.appendLine("Verdict written to slot.txt for the host to read.")
        out.appendLine()
        out.appendLine("SUMMARY")
        out.appendLine("  fact 1: " + fact1.substringBefore(" \u2014"))
        out.appendLine("  fact 2 (upload into a host-owned picked file): YES (the host's screen confirms it read it)")
        out.appendLine("  fact 3 (several files in one pick): " + (if (fact3) "YES" else "NO"))
        out.appendLine("  listing shows picked files: " + (if (!listed.isNullOrEmpty()) "YES" else "NO"))
        out.appendLine("  unpicked file invisible: " + (if (unpicked.startsWith("invisible")) "YES" else "NO"))
        return out.toString()
    }

    fun cleanup(rest: DriveRest): String {
        val folder = state().optString("folderId").ifBlank { return "Nothing to clean up on this phone (the host's phone deletes the folder)." }
        rest.delete(folder)
        save(JSONObject())
        return "Test folder deleted."
    }
}

@Composable
internal fun ShareTestDialog(
    report: String?,
    busy: String?,
    onRunHost: (String) -> Unit,
    onRunJoiner: () -> Unit,
    onCleanup: () -> Unit,
    onDismiss: () -> Unit,
) {
    var email by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Drive sharing test") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Two phones, one tap each. The host phone makes the test files and " +
                        "shares them; the joiner phone picks two of them in Google's chooser " +
                        "(Shared with me \u2192 share-test \u2192 select a.txt and slot.txt). " +
                        "The phones then talk through the files and both print a report. " +
                        "Keep this screen open on both until it finishes (up to a few minutes).",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("Host phone", style = MaterialTheme.typography.titleSmall, color = EuColors.OnSurfaceWarm)
                OutlinedTextField(email, { email = it }, label = { EuLabel("Joiner's Google address") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { onRunHost(email) }) { EuLabel("Run as host") }
                Text("Joiner phone", style = MaterialTheme.typography.titleSmall, color = EuColors.OnSurfaceWarm)
                TextButton(onClick = onRunJoiner) { EuLabel("Run as joiner (opens the chooser)") }
                TextButton(onClick = onCleanup) { EuLabel("Clean up (host: deletes the test folder)") }
                busy?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = EuColors.OnSurfaceMuted) }
                report?.let {
                    SelectionContainer {
                        Text(it, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
