package com.eumeter.desktop.ui

import androidx.compose.runtime.mutableStateOf

/**
 * A METRIC EDITOR'S DRAFT, kept for the session.
 *
 * The tab host disposes a tab's composition on every switch and restores
 * only SAVEABLE state on the way back. The metric editor's form is a data
 * class with no saver, so it lived in plain `remember` — and "press new
 * metric, type it in, switch tabs to check something, come back: everything
 * gone" (Jim). The drafts now live here, outside the composition, keyed
 * by a saveable id the screen keeps; a tab switch, a workspace switch and
 * a return all find the same draft. Save and Cancel clear it.
 */
internal class MetricEditorDraft {
    val form = mutableStateOf<com.eumeter.ui.model.MetricForm?>(null)
    val uid = mutableStateOf<String?>(null)
    val locked = mutableStateOf<com.eumeter.ui.model.PanelInputType?>(null)
    val targetPanel = mutableStateOf<Long?>(null)
}

internal object EditorDrafts {
    private val drafts = HashMap<String, MetricEditorDraft>()

    @Synchronized
    fun of(key: String): MetricEditorDraft = drafts.getOrPut(key) { MetricEditorDraft() }
}
