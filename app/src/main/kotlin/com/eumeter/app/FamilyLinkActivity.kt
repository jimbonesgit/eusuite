package com.eumeter.app

import android.content.Intent
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * THE LINK WINDOW (docs/EUFILES_RECORD_OPS.md §7.5; Jim, 2026-11-21: "the
 * back button on that closes everything and drops me at home").
 *
 * A family app opening one of eumeter's things (eufiles: a note, its
 * versions, a metric) used to land in [MainActivity] — the launcher's own
 * task while eumeter is the home screen — so Back from the note popped to
 * eumeter's home and the app that asked was left behind. This window is
 * started INTO THE ASKING APP'S TASK (no NEW_TASK): it shows the one thing,
 * by the work task's rules ([WorkTask]: the home destination is never shown,
 * backing out to it ends the window), and ending it is a plain [finish], so
 * Back returns to the app that asked. eumeter's home, its task and its role
 * as the launcher are untouched.
 *
 * Only OPEN links are taken here (eu://eumeter/note/<uid>, …/metric/<uid>,
 * with do=versions, do=edit or do=reminders, …/metric/new, …/page/tracked); asks (delete, the record navigator's ops)
 * keep going to MainActivity, where their confirmation lives. Extras are
 * dropped: this window is exported, and none of MainActivity's own extras
 * (routes, responses) may arrive through it.
 */
class FamilyLinkActivity : MainActivity() {
    override val isWorkTask: Boolean get() = true

    override fun onCreate(savedInstanceState: Bundle?) {
        val link = com.eumeter.common.EuLink.parse(intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString)
        intent?.replaceExtras(null as Bundle?)
        val opens = link != null && link.app == com.eumeter.common.EuApps.EUMETER.name && link.id.isNotBlank() &&
            com.eumeter.ui.files.core.RecordAsk.request(link) == null &&
            com.eumeter.ui.files.core.FamilyDeleteAsk.request(link) == null
        if (!opens) intent?.data = null
        super.onCreate(savedInstanceState)
        if (!opens) { finish(); return }
        // a thing this phone doesn't hold opens nothing: say so and return, never an empty window
        // (a new metric's form and "What is recorded" are pages, with nothing to look for)
        val page = link!!.kind == com.eumeter.ui.tracked.Tracked.LINK_KIND || (link.kind == "metric" && link.params["do"] == "new")
        if (savedInstanceState == null && !page) lifecycleScope.launch {
            val here = withContext(Dispatchers.IO) {
                runCatching { metricDaoForLinks.getAllLiveSuspend().any { it.uid == link.id } }.getOrDefault(false)
            }
            if (!here) {
                android.widget.Toast.makeText(this@FamilyLinkActivity, "That isn't on this phone's eumeter.", android.widget.Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    /** The work task's way out ends a task; this window lives in the caller's, so it only finishes itself. */
    override fun finishAndRemoveTask() { finish() }
}
