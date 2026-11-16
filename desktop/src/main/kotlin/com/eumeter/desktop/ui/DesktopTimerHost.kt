package com.eumeter.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.renderId
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.DesktopTimers
import com.eumeter.ui.time.LocalTimerHost
import com.eumeter.ui.time.TimerHost
import com.eumeter.ui.time.TimerLinkTarget

/**
 * Gives every timer panel under [content] its runs and controls
 * (LocalTimerHost) — the phone's ProvideTimerHost, fed from the desktop's
 * store. [contentStore] is the record on screen (a room's, inside one).
 */
@Composable
fun ProvideDesktopTimers(
    timers: DesktopTimers,
    contentStore: DesktopStore,
    revision: Long,
    content: @Composable () -> Unit,
) {
    val runs by timers.runs.collectAsState()
    val targets = remember(contentStore, revision) {
        contentStore.rows(T.METRICS)
            .filter { it.isLive && !it.optBoolean("isArchived") && it.optString("inputType") == "DURATION" }
            .map { TimerLinkTarget(it.optString("uid"), it.optString("name")) }
    }
    val host = remember(runs, targets, contentStore) {
        TimerHost(
            runs = runs,
            linkTargets = targets,
            start = { id, targetMs, link -> timers.start(id, targetMs, link) },
            pause = { id -> timers.pause(id) },
            resume = { id -> timers.resume(id) },
            stop = { id -> timers.stop(id) },
            discard = { id -> timers.discard(id) },
            extend = { id, by -> timers.extend(id, by) },
            setRunLink = { id, link -> timers.setRunLink(id, link) },
            saveConfig = { id, config ->
                contentStore.rows(T.METRICS).firstOrNull { it.isLive && it.renderId == id }?.let { m ->
                    contentStore.editRow(T.METRICS, m.optString("uid")) { put("config", config) }
                }
            },
        )
    }
    CompositionLocalProvider(LocalTimerHost provides host, content = content)
}
