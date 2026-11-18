package com.eumeter.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import com.eumeter.app.domain.usecase.NewLooseNoteUseCase
import com.eumeter.app.domain.usecase.ResolvedSession
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * SHARE INTO EUMETER (docs/INTEGRATION.md §3.3, stage 7): text shared from
 * any app — a family app's "note this", a page's address from a browser, a
 * line from a chat — becomes a new note, opened in its editor at once, so
 * the person sees what arrived and can keep, change or drop it (an emptied
 * note leaves no trace; a kept one takes its name from its first line, as
 * every new note does).
 *
 * The person starts every share themselves, so nothing is asked twice and
 * no permission is added. Shares land in the general record — "new notes go
 * to" decides the drawer — never in a room (rooms stay separate).
 */
@AndroidEntryPoint
class ShareInActivity : ComponentActivity() {
    @Inject lateinit var looseNotes: NewLooseNoteUseCase
    @Inject lateinit var logEntry: LogMetricEntryUseCase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) { finish(); return }
        val text = sharedText(intent)
        if (text.isNullOrBlank()) { finish(); return }
        lifecycleScope.launch {
            val id = withContext(Dispatchers.IO) {
                runCatching {
                    val metricId = looseNotes.create(roomId = null, activeDrawerUid = null, currentPage = 0)
                    logEntry(metricId = metricId, valueText = text, resolvedSession = ResolvedSession(null))
                    metricId
                }.getOrNull()
            }
            if (id != null) runCatching {
                startActivity(
                    Intent(this@ShareInActivity, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_OPEN_NOTE_METRIC_ID, id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
            finish()
        }
    }

    companion object {
        /** The words of a share: its subject as a first line when it adds something, then its text. */
        fun sharedText(i: Intent?): String? {
            if (i?.action != Intent.ACTION_SEND) return null
            val body = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
            val subject = i.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
            return when {
                subject.isNotEmpty() && !body.contains(subject) -> if (body.isEmpty()) subject else "$subject\n\n$body"
                else -> body
            }.takeIf { it.isNotBlank() }
        }
    }
}
