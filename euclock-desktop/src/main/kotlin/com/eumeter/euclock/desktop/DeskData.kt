package com.eumeter.euclock.desktop

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.eumeter.euclock.ClockDataPage

/**
 * EUCLOCK'S OWN DATA PAGE on the desktop: the phone's page (shared/DataPage.kt)
 * over this computer's stopwatch book, eumeter desktop's alarm answers
 * through its socket, the same "Let eumeter record these" switch (DeskUse
 * answers eumeter's `use` while it is on), and a save dialog for the CSV.
 */
@Composable
fun ColumnScope.DeskDataPage(store: DeskStore, prefs: DeskPrefs, eumeter: Boolean?, clocks: DeskClocks, onBack: () -> Unit, say: (String) -> Unit = {}) {
    val book by store.keeper.history.collectAsState()
    val watches by store.keeper.book.collectAsState()
    ClockDataPage(
        book = book, own = emptyList(), watches = watches, eumeter = eumeter,
        answersFrom = { from, to -> clocks.answers(from, to) },
        shareWithEumeter = prefs.shareWithEumeter, onShareWithEumeter = { prefs.shareWithEumeter = it },
        onExport = { csv -> DeskUse.saveCsv(csv, say) },
        onBack = onBack,
    )
}
