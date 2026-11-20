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
internal enum class SortBy(val label: String) {
    NAME("Name"), DATE("Modified"), SIZE("Size"), KIND("Type"),
    /** Where home shows it (page → row → column): offered only in eumeter's places, where it is the default. */
    HOME("Home"),
}

internal object FileSort {
    /** Names and kinds start A→Z; dates and sizes start newest / biggest first ([com.eumeter.look.EuSorts.pick]). */
    val KEYS: List<EuSortKey<SortBy>> = SortBy.entries.filter { it != SortBy.HOME }
        .map { EuSortKey(it, it.label, startsAscending = it == SortBy.NAME || it == SortBy.KIND) }

    fun current(prefs: UiPrefs): EuSort<SortBy> =
        EuSort(runCatching { SortBy.valueOf(prefs.sort) }.getOrDefault(SortBy.NAME).takeIf { it != SortBy.HOME } ?: SortBy.NAME,
            ascending = !prefs.descending)

    fun choose(prefs: UiPrefs, s: EuSort<SortBy>) = prefs.sortBy(s.key.name, !s.ascending)

    // ── EUMETER'S PLACES (the readable copies, Virtual "eumeter:"): HOME'S ORDER first and by default
    // (feedback_no_alphabetical_navigation), the usual keys still a tap away; remembered apart from
    // eufiles' own folders, so choosing Name for files never re-sorts eumeter's home, nor the reverse.
    val RECORD_KEYS: List<EuSortKey<SortBy>> = listOf(EuSortKey(SortBy.HOME, SortBy.HOME.label)) + KEYS
    private val RECORD_DEFAULT = EuSort(SortBy.HOME, ascending = true)

    fun isRecordPlace(loc: Loc) = loc.root.startsWith("eumeter:")

    fun currentFor(prefs: UiPrefs, loc: Loc): EuSort<SortBy> =
        if (isRecordPlace(loc)) com.eumeter.look.EuSorts.decode(prefs.recordSort, RECORD_KEYS, RECORD_DEFAULT) { it.name } else current(prefs)

    fun keysFor(loc: Loc): List<EuSortKey<SortBy>> = if (isRecordPlace(loc)) RECORD_KEYS else KEYS

    fun chooseFor(prefs: UiPrefs, loc: Loc, s: EuSort<SortBy>) =
        if (isRecordPlace(loc)) prefs.sortRecord(com.eumeter.look.EuSorts.encode(s) { it.name }) else choose(prefs, s)
}
