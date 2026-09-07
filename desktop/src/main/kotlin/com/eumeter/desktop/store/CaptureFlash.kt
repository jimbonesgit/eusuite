package com.eumeter.desktop.store

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * THE LOG FLASH — the phone's recentlyLogged pulse, desktop-shaped.
 *
 * A tap must answer INSTANTLY somewhere the eye already is; the panel's
 * own illuminate-then-fade is that answer, and PanelCard already knows how
 * to draw it — the desktop just never fed it. Every capture reports here
 * by metric uid; surfaces map uid → id and light the panel.
 */
object CaptureFlash {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _flashing = MutableStateFlow<Set<String>>(emptySet())
    val flashing: StateFlow<Set<String>> = _flashing.asStateFlow()

    fun flash(metricUid: String) {
        if (metricUid.isBlank()) return
        _flashing.value = _flashing.value + metricUid
        scope.launch {
            delay(1_100)
            _flashing.value = _flashing.value - metricUid
        }
    }
}
