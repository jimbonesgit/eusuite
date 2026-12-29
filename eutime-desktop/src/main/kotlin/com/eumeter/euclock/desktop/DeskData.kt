package com.eumeter.euclock.desktop

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.eumeter.euclock.ClockDataPage

/**
 * EUTIME'S OWN DATA PAGE on the desktop: the phone's page (shared/DataPage.kt)
 * over this computer's stopwatch book and timer runs, eumeter desktop's alarm answers
 * through its socket, the same "Let eumeter record these" switch (DeskUse
 * answers eumeter's `use` while it is on), and a save dialog for the CSV.
 */
@Composable
fun ColumnScope.DeskDataPage(store: DeskStore, prefs: DeskPrefs, eumeter: Boolean?, clocks: DeskClocks, onBack: () -> Unit, say: (String) -> Unit = {}) {
    val book by store.keeper.history.collectAsState()
    val watches by store.keeper.book.collectAsState()
    val own by clocks.events.collectAsState()
    ClockDataPage(
        book = book, own = own, watches = watches, eumeter = eumeter,
        answersFrom = { from, to -> clocks.answers(from, to) },
        shareWithEumeter = prefs.shareWithEumeter, onShareWithEumeter = { prefs.shareWithEumeter = it },
        onExport = { csv -> DeskUse.saveCsv(csv, say) },
        onBack = onBack,
    )
}
