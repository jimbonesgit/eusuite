package com.eumeter.ui.filesmanager

import com.eumeter.look.EuSort
import com.eumeter.look.EuSortKey

/**
 * EUFILES' ORDER AND VIEW, IN ONE PLACE — the family's shared controls
 * (eu-look EuListControls: EuSortButton, EuViewToggle, the gear's Sort and
 * View; docs/FAMILY_UI.md §12) fed from eufiles' remembered choices
 * ([UiPrefs.sort], [UiPrefs.descending], [UiPrefs.grid]). Every sort or view
 * control in eufiles goes through here, so the look is the family's and
 * swapping the control touches one file.
 */
internal enum class SortBy(val label: String) { NAME("Name"), DATE("Modified"), SIZE("Size"), KIND("Type") }

internal object FileSort {
    /** Names and kinds start A→Z; dates and sizes start newest / biggest first ([com.eumeter.look.EuSorts.pick]). */
    val KEYS: List<EuSortKey<SortBy>> = SortBy.entries.map { EuSortKey(it, it.label, startsAscending = it == SortBy.NAME || it == SortBy.KIND) }

    fun current(prefs: UiPrefs): EuSort<SortBy> =
        EuSort(runCatching { SortBy.valueOf(prefs.sort) }.getOrDefault(SortBy.NAME), ascending = !prefs.descending)

    fun choose(prefs: UiPrefs, s: EuSort<SortBy>) = prefs.sortBy(s.key.name, !s.ascending)
}
