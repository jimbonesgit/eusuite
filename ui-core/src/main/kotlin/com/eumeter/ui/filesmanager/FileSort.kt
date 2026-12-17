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
    /** Where a thing is and when it was used or deleted: in lists gathered from many folders only (Gathered, a search's finds). */
    WHERE("Where"), USED("Used"),
    /** Where home shows it (page → row → column): offered only in eumeter's places, where it is the default. */
    HOME("Home"),
    /**
     * THE PERSON'S OWN ARRANGEMENT of this folder (Jim, 2026-11-23: "grid is sortable but also custom — which is
     * it? maybe the sort drop-down should have 'custom' as option which preserves the users grid customisations").
     * Choosing Name, Modified… shows that order and leaves the arrangement stored; choosing Custom brings it back
     * exactly ([UiPrefs.customShown]). Offered per folder, never as the order of every folder.
     */
    CUSTOM("Custom"),
}

internal object FileSort {
    /** Names and kinds start A→Z; dates and sizes start newest / biggest first ([com.eumeter.look.EuSorts.pick]). */
    val KEYS: List<EuSortKey<SortBy>> = listOf(SortBy.NAME, SortBy.DATE, SortBy.SIZE, SortBy.KIND)
        .map { EuSortKey(it, it.label, startsAscending = it == SortBy.NAME || it == SortBy.KIND) }

    fun current(prefs: UiPrefs): EuSort<SortBy> =
        EuSort(runCatching { SortBy.valueOf(prefs.sort) }.getOrDefault(SortBy.NAME).takeIf { k -> KEYS.any { it.key == k } } ?: SortBy.NAME,
            ascending = !prefs.descending)

    fun choose(prefs: UiPrefs, s: EuSort<SortBy>) = prefs.sortBy(s.key.name, !s.ascending)

    // ── EUMETER'S PLACES (the readable copies, Virtual "eumeter:"): HOME'S ORDER first and by default
    // (feedback_no_alphabetical_navigation), the usual keys still a tap away; remembered apart from
    // eufiles' own folders, so choosing Name for files never re-sorts eumeter's home, nor the reverse.
    val RECORD_KEYS: List<EuSortKey<SortBy>> = listOf(EuSortKey(SortBy.HOME, SortBy.HOME.label)) + KEYS
    private val RECORD_DEFAULT = EuSort(SortBy.HOME, ascending = true)

    fun isRecordPlace(loc: Loc) = loc.root.startsWith("eumeter:")

    /** The order [loc]'s things flow in: what shows when its arrangement doesn't, and where the unarranged go when it does. */
    fun flowFor(prefs: UiPrefs, loc: Loc): EuSort<SortBy> =
        if (isRecordPlace(loc)) com.eumeter.look.EuSorts.decode(prefs.recordSort, RECORD_KEYS, RECORD_DEFAULT) { it.name }
        // Recent, Starred and the trash each keep their own, so sorting one never sorts every folder
        else if (Gathered.isOne(loc)) com.eumeter.look.EuSorts.decode(prefs.placeSort(loc), Gathered.keys(loc), Gathered.start(loc)) { it.name }
        else current(prefs)

    /** Custom has no direction: no arrow, and picking it again changes nothing (eu-look EuSortKey.directed). */
    private val CUSTOM_KEY = EuSortKey(SortBy.CUSTOM, SortBy.CUSTOM.label, directed = false)
    private val CUSTOM_SORT = EuSort(SortBy.CUSTOM, ascending = true)

    /** What the sort control reads in [loc]: Custom while the person's arrangement is the one shown, else the flow. */
    fun currentFor(prefs: UiPrefs, loc: Loc): EuSort<SortBy> = if (prefs.customShown(loc)) CUSTOM_SORT else flowFor(prefs, loc)

    /** [custom]: this folder can be arranged (or already is), so Custom is one of its orders — last, after the sorts. */
    fun keysFor(loc: Loc, custom: Boolean = false): List<EuSortKey<SortBy>> =
        (if (isRecordPlace(loc)) RECORD_KEYS else if (Gathered.isOne(loc)) Gathered.keys(loc) else KEYS) + (if (custom) listOf(CUSTOM_KEY) else emptyList())

    /**
     * A sort leaves the arrangement stored and stops showing it; Custom shows it again, exactly as it was left.
     * (A folder nobody arranged yet has nothing to show: the screen pins it as it stands first, BrowseScreen.)
     */
    fun chooseFor(prefs: UiPrefs, loc: Loc, s: EuSort<SortBy>) {
        if (s.key == SortBy.CUSTOM) { prefs.showCustom(loc, true); return }
        prefs.showCustom(loc, false)
        if (Gathered.isOne(loc)) prefs.sortPlace(loc, com.eumeter.look.EuSorts.encode(s) { it.name })
        else if (isRecordPlace(loc)) prefs.sortRecord(com.eumeter.look.EuSorts.encode(s) { it.name }) else choose(prefs, s)
    }
}
