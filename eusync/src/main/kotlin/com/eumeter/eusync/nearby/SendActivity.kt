package com.eumeter.eusync.nearby

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import com.eumeter.common.LinkFrames
import com.eumeter.eusync.EusyncStore
import com.eumeter.eusync.EusyncTheme
import com.eumeter.look.EuLabel
import java.util.concurrent.Executors

/**
 * "SEND TO COMPUTER" in the share sheet (and eu-seam EuNearby.sendFiles):
 * a page or family link → open it on the computer, or copy it there; other
 * text → onto the computer's clipboard; files and photos → to the computer,
 * one after another, up to 50 MB each (they wait in eusync until the
 * computer is linked). Says what happened in one toast and goes.
 * "To computer" in a text selection menu (PROCESS_TEXT) comes here too and
 * goes onto the computer's clipboard; no result is set, so the selection is
 * never replaced.
 */
class SendActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NearbyLink.init(this)
        val i = intent
        val streams = streams(i)
        if (streams.isNotEmpty()) { sendFiles(streams); finish(); return }
        val kind = NearbyShare.handed(i?.action, i?.getStringExtra(Intent.EXTRA_TEXT), i?.getStringExtra(Intent.EXTRA_SUBJECT), i?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT))
        val home = NearbyLink.home(this)
        if (!home.on) { say("Nearby is off. Switch it on in eusync › Settings › Nearby."); finish(); return }
        val choices = NearbyShare.choices(kind, home.channelOn(LinkFrames.OPEN), home.channelOn(LinkFrames.CLIP))
        when {
            kind is NearbyShare.Kind.Empty -> { say("Nothing to send."); finish() }
            choices.isEmpty() -> { say("Switch on ${if (kind is NearbyShare.Kind.Link) "Open or Clipboard" else "Clipboard"} in eusync › Nearby first."); finish() }
            // text only lands on the computer's clipboard: it goes as it always did
            !NearbyShare.asksFirst(choices) -> { go(kind, choices[0]); finish() }
            else -> {
                // A PAGE THAT WOULD OPEN ON THE COMPUTER IS ALWAYS ASKED ABOUT, by the computer's name and with the
                // address in full: any app in front can start this window, so nothing may open there unseen.
                val peer = NearbyLink.peer(this)
                val url = (kind as NearbyShare.Kind.Link).url
                setContent {
                    EusyncTheme {
                        AlertDialog(
                            onDismissRequest = { finish() },
                            title = { Text("Open this on $peer?") },
                            text = {
                                androidx.compose.foundation.text.selection.SelectionContainer {
                                    Text(url, Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()))
                                }
                            },
                            confirmButton = {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilledTonalButton(onClick = { go(kind, LinkFrames.OPEN); finish() }, modifier = Modifier.fillMaxWidth()) { EuLabel("Open on $peer") }
                                    if (LinkFrames.CLIP in choices) FilledTonalButton(onClick = { go(kind, LinkFrames.CLIP); finish() }, modifier = Modifier.fillMaxWidth()) { EuLabel("Copy on $peer") }
                                    // in the column with the others: as a dismiss button it was laid over the button above it (seen on an emulator, 2026-12-24)
                                    TextButton(onClick = { finish() }, modifier = Modifier.fillMaxWidth()) { EuLabel("Cancel") }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    private fun from() = EusyncStore.get(this).deviceName ?: Build.MODEL ?: ""

    private fun go(kind: NearbyShare.Kind, ch: String) {
        val app = applicationContext
        val frame = when {
            ch == LinkFrames.OPEN && kind is NearbyShare.Kind.Link -> LinkFrames.open(kind.url, intent?.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty())
            kind is NearbyShare.Kind.Link -> LinkFrames.clip(kind.url, from())
            kind is NearbyShare.Kind.Text -> LinkFrames.clip(kind.text, from())
            else -> return
        }
        val why = NearbyLink.send(app, ch, frame)
        say(why ?: if (ch == LinkFrames.OPEN) "Opening on ${NearbyLink.peer(app)}." else "Copied on ${NearbyLink.peer(app)}.")
    }

    @Suppress("DEPRECATION")
    private fun streams(i: Intent?): List<Uri> = when (i?.action) {
        Intent.ACTION_SEND -> listOfNotNull(if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM))
        Intent.ACTION_SEND_MULTIPLE -> (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()
        else -> emptyList()
    }

    private fun sendFiles(uris: List<Uri>) {
        val app = applicationContext
        val home = NearbyLink.home(app)
        if (!home.on) { say("Nearby is off. Switch it on in eusync › Settings › Nearby."); return }
        if (!home.channelOn(LinkFrames.FILE)) { say("Switch on Files in eusync › Nearby first."); return }
        val type = intent?.type ?: "application/octet-stream"
        val resolver = contentResolver
        // read while this activity still holds the grant: the copies are made now, sent when linked
        // only what another app handed over: never a path, never eusync's own files (NearbyShare.readable)
        val opened = uris.filter { NearbyShare.readable(it.scheme, it.authority, packageName) }.mapNotNull { u -> runCatching { Triple(resolver.openInputStream(u)!!, nameOf(u), resolver.getType(u) ?: type) }.getOrNull() }
        if (opened.isEmpty()) { say("Those files could not be read."); return }
        say(if (opened.size == 1) "Sending ${opened[0].second} to ${NearbyLink.peer(app)}…" else "Sending ${opened.size} files to ${NearbyLink.peer(app)}…")
        copier.execute {
            val problems = opened.mapNotNull { (input, name, mime) -> NearbyLink.session(app).sendFile(input, name, mime)?.let { "$name: $it" } }
            NearbyLink.poke(app)
            if (problems.isNotEmpty()) android.os.Handler(mainLooper).post { Toast.makeText(app, problems.joinToString("\n"), Toast.LENGTH_LONG).show() }
        }
    }

    private fun nameOf(u: Uri): String = runCatching {
        contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: u.lastPathSegment?.substringAfterLast('/') ?: "file"

    private fun say(text: String) { Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show() }

    companion object {
        private val copier = Executors.newSingleThreadExecutor { r -> Thread(r, "eusync-nearby-copy").apply { isDaemon = true } }
    }
}
