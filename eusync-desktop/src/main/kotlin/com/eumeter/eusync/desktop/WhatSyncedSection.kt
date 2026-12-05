package com.eumeter.eusync.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.desk.FamilyOpen
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.XdgPaths
import com.eumeter.eusync.core.WhatTravels
import com.eumeter.look.EuLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * WHAT GETS SYNCED — the phone's WhatSyncedScreen (eusync/WhatSyncedScreen.kt)
 * on the computer, from the same list (core/WhatTravels): the record; what
 * other apps add INTO it; what is carried FOR an app (`eusuite/`, picked up
 * from `~/.local/share/<app>/carry`: DeskSuite); folded, what is not built
 * yet and what stays put. Owns no switch: it says where each one is and
 * opens the place that turns it.
 */
@Composable
internal fun WhatSyncedSection(
    /** True while eusync carries a record on this computer. */
    carryingRecord: Boolean,
    onSetUpRecord: () -> Unit,
) {
    val items = remember { WhatTravels.forDevice(phone = false) }
    var here by remember { mutableStateOf<Set<String>>(emptySet()) }
    /** Apps whose carry folder eusync picks up here (it carries every one that exists). */
    var carrying by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showMore by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            here = items.map { it.app }.distinct().filter(::installedHere).map { it.name }.toSet() +
                // eubrowser lives where its own scripts put it; its outbox exporter says it is here
                (if (File(XdgPaths.data, "eubrowser/eumeter_outbox.py").isFile || installedHere(EuApps.EUBROWSER))
                    setOf(EuApps.EUBROWSER.name) else emptySet())
            carrying = items.filter { it.way == WhatTravels.Way.CARRIED }.map { it.app }.distinct()
                .filter { DeskSuite.carryDir(XdgPaths.data, it).listFiles()?.isNotEmpty() == true }
                .map { it.name }.toSet()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp2p())) {
        Card {
            Text("Your eumeter record", style = MaterialTheme.typography.titleSmall, color = Eu.OnSurfaceWarm)
            Hint(
                if (carryingRecord) "Carried between your devices: everything you record in eumeter, " +
                    "your rooms, and what the apps below add to it."
                else "Not carried yet: it stays on this computer until you set up where it syncs.",
            )
            if (!carryingRecord) TextButton(onClick = onSetUpRecord) { EuLabel("Set up record sync…") }
        }

        Card {
            Text("Added to your record", style = MaterialTheme.typography.titleSmall, color = Eu.OnSurfaceWarm)
            Hint("Other apps can hand eumeter rows about your day. They go into your record, so they travel with it.")
            items.filter { it.way == WhatTravels.Way.RECORD && it.id != "eumeter.record" }.forEach { item ->
                ItemRow(item, installed = item.app.name in here, state = null)
            }
            if (EuApps.EUMETER.name in here) TextButton(onClick = {
                FamilyOpen.openAsync(EuLink(EuApps.EUMETER.name, "page", "tracked"))
            }) { EuLabel("Turn them on in eumeter: What is recorded") }
        }

        Card {
            Text("Carried for the apps themselves", style = MaterialTheme.typography.titleSmall, color = Eu.OnSurfaceWarm)
            Hint("An app's own things, kept in your record's folder for your other devices. Never in a shared room.")
            items.filter { it.way == WhatTravels.Way.CARRIED }.forEach { item ->
                val installed = item.app.name in here
                val on = item.app.name in carrying
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        ItemRow(item, installed, state = if (!installed) null else if (on) "Carried"
                            else if (carryingRecord) "Off" else "Off: needs your record carried first")
                    }
                    if (installed && !on) TextButton(onClick = { openApp(item.app) }) { EuLabel("Open ${item.app.name}") }
                }
            }
        }

        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Not yet, and how it works", style = MaterialTheme.typography.titleSmall, color = Eu.OnSurfaceWarm)
                    Hint("What is planned but not built, and what stays on the device.")
                }
                TextButton(onClick = { showMore = !showMore }) { EuLabel(if (showMore) "Hide" else "Show") }
            }
            if (showMore) {
                Text("Not yet", style = MaterialTheme.typography.labelLarge, color = Eu.OnSurfaceWarm,
                    modifier = Modifier.padding(top = 6.dp2p()))
                items.filter { it.way == WhatTravels.Way.NOT_YET }.forEach { Hint("${it.app.name}: ${it.what}") }
                Text("Stays where it is", style = MaterialTheme.typography.labelLarge, color = Eu.OnSurfaceWarm,
                    modifier = Modifier.padding(top = 6.dp2p()))
                Hint(WhatTravels.STAYS)
                Text("Two ways to travel", style = MaterialTheme.typography.labelLarge, color = Eu.OnSurfaceWarm,
                    modifier = Modifier.padding(top = 6.dp2p()))
                Hint(WhatTravels.HOW_RECORD)
                Hint(WhatTravels.HOW_CARRIED)
            }
        }
    }
}

@Composable
private fun ItemRow(item: WhatTravels.Item, installed: Boolean, state: String?) {
    Column(Modifier.padding(top = 6.dp2p())) {
        Text(
            item.what + (state?.let { " · $it" } ?: ""),
            style = MaterialTheme.typography.bodyMedium,
            color = if (installed) Eu.OnSurfaceWarm else Eu.OnSurfaceMuted,
        )
        Hint(if (installed) item.switchAt.orEmpty() else "${item.app.name} isn't on this computer")
    }
}

@Composable
private fun Card(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp2p()), color = Eu.SurfaceDark) {
        Column(Modifier.padding(14.dp2p()), verticalArrangement = Arrangement.spacedBy(4.dp2p()), content = content)
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted)
}

/** A family program on this computer: installed where the family installs, or running now. */
private fun installedHere(app: EuApps.App): Boolean =
    FamilyOpen.program(app.desktopProgram ?: app.name) != null || XdgPaths.socket(app.name).exists()

/** Brings the running program forward, else starts it: its own switch is where the person turns it. */
private fun openApp(app: EuApps.App) {
    Thread {
        if (FamilySocket.ask(app, JSONObject().put("op", "show")) != null) return@Thread
        FamilyOpen.program(app.desktopProgram ?: app.name)?.let { bin ->
            runCatching {
                ProcessBuilder(bin.absolutePath).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start()
            }
        }
    }.apply { isDaemon = true; name = "what-synced-open" }.start()
}
