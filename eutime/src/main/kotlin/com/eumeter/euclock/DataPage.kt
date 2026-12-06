package com.eumeter.euclock

import android.content.Intent
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext

/**
 * EUTIME'S OWN DATA PAGE on the phone: the shared page (shared/DataPage.kt,
 * the desktop draws the same) fed with the phone's book, its own engine's
 * rows (rings answered, missed, snoozed where eutime rang alone), eumeter's
 * answers through its door, and Android's share sheet for the CSV.
 */
@Composable
fun ColumnScope.DataPage(store: ClockStore, prefs: Prefs, eumeter: Boolean?, onBack: () -> Unit, say: (String) -> Unit = {}, openRun: ((String) -> Unit)? = null) {
    val ctx = LocalContext.current
    val book by store.keeper.history.collectAsState()
    val watches by store.keeper.book.collectAsState()
    val own by OwnEngine.get(ctx).events.collectAsState()
    ClockDataPage(
        book = book, own = own, watches = watches, eumeter = eumeter,
        answersFrom = { from, to -> Eumeter.answers(ctx, from, to) },
        shareWithEumeter = prefs.shareWithEumeter, onShareWithEumeter = { prefs.shareWithEumeter = it },
        onExport = { csv ->
            val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_TEXT, csv)
                .putExtra(Intent.EXTRA_SUBJECT, "eutime clock-use rows")
            runCatching { ctx.startActivity(Intent.createChooser(send, "Export the rows")) }
                .onFailure { say("The rows couldn't be handed on: ${it.message ?: "nothing on this phone takes them"}.") }
        },
        onBack = onBack,
        openRun = openRun,
        backWhile = { on, back -> androidx.activity.compose.BackHandler(enabled = on, onBack = back) },
    )
}
