package com.eumeter.eusync

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.eusync.core.WhatTravels
import com.eumeter.look.EuLabel
import com.eumeter.look.EuTopBar
import com.eumeter.seam.EuSeam
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * WHAT GETS SYNCED (Jim, 2026-11-26): "users will come to eusync wondering
 * how to sync more than their eumeter record". One page that says, in the
 * family's own design (core/WhatTravels): the record; what other apps add
 * INTO it (and so travels with it); what is carried FOR an app in
 * `eusuite/`; and, folded, what is not built yet and what stays put.
 *
 * Owns no switch. Every switch is the app's own ("the switch flipped IS
 * consent"); this page shows where it is and opens the place that turns it:
 * eumeter's "What is recorded" for everything that goes into the record, the
 * app itself for what is carried for it.
 */
@Composable
internal fun WhatSyncedScreen(
    /** True while eusync carries a record on this phone. */
    carryingRecord: Boolean,
    onSetUpRecord: () -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val items = remember { WhatTravels.forDevice(phone = true) }
    /** Which apps are on this phone; read once per visit. */
    var here by remember { mutableStateOf<Set<String>>(emptySet()) }
    /** Apps whose carry is on (they offer it over the seam only while it is). Null until asked. */
    var carrying by remember { mutableStateOf<Set<String>?>(null) }
    var showMore by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            here = items.map { it.app }.distinct().filter { EuSeam.installed(ctx, it) }.map { it.name }.toSet()
            carrying = items.filter { it.way == WhatTravels.Way.CARRIED && it.app.name in here }
                .map { it.app }.distinct()
                .filter { runCatching { EuSeam.offers(ctx, it, "carryList") }.getOrDefault(false) }
                .map { it.name }.toSet()
        }
    }
    val eumeterHere = EuApps.EUMETER.name in here

    Column(Modifier.fillMaxSize().background(EuColors.BackgroundDeep).safeDrawingPadding()) {
        EuTopBar("What gets synced", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ── The record ─────────────────────────────────────────────
            SectionCard {
                Text("Your eumeter record", style = MaterialTheme.typography.titleMedium, color = EuColors.OnSurfaceWarm)
                Hint(
                    if (carryingRecord) "Carried between your devices: everything you record in eumeter, " +
                        "your rooms, and what the apps below add to it."
                    else "Not carried yet: it stays on this phone until you set up where it syncs.",
                )
                if (!carryingRecord) TextButton(onClick = onSetUpRecord) { EuLabel("Set up record sync…") }
            }

            // ── Added to the record ────────────────────────────────────
            SectionCard {
                Text("Added to your record", style = MaterialTheme.typography.titleSmall, color = EuColors.OnSurfaceWarm)
                Hint("Other apps can hand eumeter rows about your day. They go into your record, so they travel with it.")
                items.filter { it.way == WhatTravels.Way.RECORD && it.id != "eumeter.record" }.forEach { item ->
                    ItemRow(item, installed = item.app.name in here, state = null)
                }
                if (eumeterHere) TextButton(onClick = {
                    EuSeam.open(ctx, EuLink(EuApps.EUMETER.name, "page", "tracked"))
                }) { EuLabel("Turn them on in eumeter: What is recorded") }
            }

            // ── Carried for the app ────────────────────────────────────
            SectionCard {
                Text("Carried for the apps themselves", style = MaterialTheme.typography.titleSmall, color = EuColors.OnSurfaceWarm)
                Hint("An app's own things, kept in your record's folder for your other devices. Never in a shared room.")
                items.filter { it.way == WhatTravels.Way.CARRIED }.forEach { item ->
                    val installed = item.app.name in here
                    val on = carrying?.contains(item.app.name)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            ItemRow(item, installed, state = if (!installed) null else when (on) {
                                true -> "Carried"; false -> if (carryingRecord) "Off" else "Off: needs your record carried first"; null -> null
                            })
                        }
                        if (installed && on == false) TextButton(onClick = { openApp(ctx, item.app) }) { EuLabel("Open ${item.app.name}") }
                    }
                }
            }

            // ── Sleek until asked ──────────────────────────────────────
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Not yet, and how it works", style = MaterialTheme.typography.titleSmall, color = EuColors.OnSurfaceWarm)
                        Hint("What is planned but not built, and what stays on the device.")
                    }
                    TextButton(onClick = { showMore = !showMore }) { EuLabel(if (showMore) "Hide" else "Show") }
                }
                if (showMore) {
                    Text("Not yet", style = MaterialTheme.typography.labelLarge, color = EuColors.OnSurfaceWarm,
                        modifier = Modifier.padding(top = 6.dp))
                    items.filter { it.way == WhatTravels.Way.NOT_YET }.forEach { item ->
                        Hint("${item.app.name}: ${item.what}")
                    }
                    Text("Stays where it is", style = MaterialTheme.typography.labelLarge, color = EuColors.OnSurfaceWarm,
                        modifier = Modifier.padding(top = 6.dp))
                    Hint(WhatTravels.STAYS)
                    Text("Two ways to travel", style = MaterialTheme.typography.labelLarge, color = EuColors.OnSurfaceWarm,
                        modifier = Modifier.padding(top = 6.dp))
                    Hint(WhatTravels.HOW_RECORD)
                    Hint(WhatTravels.HOW_CARRIED)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** One thing that travels: what, then the app and where its switch is (or that the app isn't here). */
@Composable
private fun ItemRow(item: WhatTravels.Item, installed: Boolean, state: String?) {
    Column(Modifier.padding(top = 6.dp)) {
        Text(
            item.what + (state?.let { " · $it" } ?: ""),
            style = MaterialTheme.typography.bodyMedium,
            color = if (installed) EuColors.OnSurfaceWarm else EuColors.OnSurfaceMuted,
        )
        Hint(if (installed) item.switchAt.orEmpty() else "${item.app.name} isn't on this phone")
    }
}

/** Opens a family app at its start: its own switch is where the person turns it. */
private fun openApp(ctx: Context, app: EuApps.App) {
    val pkg = app.androidPackage ?: return
    val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return
    runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
