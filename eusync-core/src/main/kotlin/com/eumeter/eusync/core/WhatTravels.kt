package com.eumeter.eusync.core

import com.eumeter.common.EuApps

/**
 * WHAT GETS SYNCED — the one list eusync shows when someone asks "can it sync
 * more than my eumeter record?" (Jim, 2026-11-26).
 *
 * Two ways for a family app's data to travel, as the family is designed
 * (docs/INTEGRATION.md §3.2 and §4, docs/EUSUITE.md, docs/TRACKED.md):
 *
 *  - [Way.RECORD] — INTO THE RECORD. Things about your day (when messages
 *    arrive, the weather you lived through, stopwatch runs…) are offered to
 *    eumeter as rows; eumeter keeps them in your record, so they travel with
 *    it. The switch is the app's own; eumeter's "What is recorded" page turns
 *    every one of them.
 *  - [Way.CARRIED] — CARRIED FOR THE APP. An app's own things (euweather's
 *    places, eusafe's sealed backups, eumessages' sealed chats) go to `eusuite/` inside your record's
 *    folder, never into a shared room. Turned on in the app.
 *  - [Way.NOT_YET] — planned in those documents and not built. Said plainly.
 *
 * Every row here names a switch that exists today, or says "not yet". Nothing
 * is invented: a new row comes with the feature it describes. Pure data, so
 * the phone and the computer say the same thing.
 */
object WhatTravels {

    enum class Way { RECORD, CARRIED, NOT_YET }

    /** Where a row applies. */
    enum class On { BOTH, PHONE, COMPUTER }

    data class Item(
        val id: String,
        val app: EuApps.App,
        /** What travels, in a person's words. */
        val what: String,
        val way: Way,
        /** Where its switch is, as the app labels it; null for NOT_YET. */
        val switchAt: String?,
        val on: On = On.BOTH,
    )

    val ITEMS: List<Item> = listOf(
        // ── Into your record (it travels because the record does) ──────
        Item("eumeter.record", EuApps.EUMETER, "Everything you record in eumeter, with your rooms", Way.RECORD,
            "nothing to turn on: this is your record"),
        Item("phone-use", EuApps.EUMETER, "Phone use: screen time, unlocks, time per app", Way.RECORD,
            "eumeter › Settings › Record phone use", On.PHONE),
        Item("messages-use", EuApps.EUMESSAGES, "When messages arrive and when you reply (never who or what)", Way.RECORD,
            "eumessages › Settings › Mirror › Let eumeter record these (on the computer: Settings › What is kept)"),
        Item("weather-use", EuApps.EUWEATHER, "The weather you lived through, hour by hour", Way.RECORD,
            "euweather › Settings › Weather history"),
        Item("clock-use", EuApps.EUTIME, "Stopwatch runs, laps and timers", Way.RECORD,
            "eutime › Data › Let eumeter record these"),
        Item("browser-use", EuApps.EUBROWSER, "Pages visited, downloads, bookmarks, time open", Way.RECORD,
            "eumeter › Settings › eubrowser", On.COMPUTER),
        Item("eufiles.inventory", EuApps.EUFILES, "Lists of your linked folders (names, sizes, dates)", Way.RECORD,
            "eufiles: connect eumeter's folder"),
        Item("eufiles.backup", EuApps.EUFILES, "Copies of a folder you choose", Way.RECORD,
            "eufiles › a linked folder › Back up with eusync"),

        // ── Carried for the app itself (eusuite/) ──────────────────────
        Item("euweather.places", EuApps.EUWEATHER, "Your saved weather places", Way.CARRIED,
            "euweather › Settings › Your other devices › Carry places with eusync"),
        Item("eusafe.backups", EuApps.EUSAFE, "Sealed backups of the apps you choose (eusync can't open them)", Way.CARRIED,
            "eusafe › Settings › Protect › Carry with eusync"),
        Item("eusafe.vault", EuApps.EUSAFE, "Your vault, locked, and what you share from it (eusync can't open it)", Way.CARRIED,
            "eusafe › Settings › Recovery › Keep it with eusync"),
        Item("eumessages.threads", EuApps.EUMESSAGES, "Your phone's chats and answer-later list, sealed with a key from eusafe (eusync can't open them), shown and searched on your computer", Way.CARRIED,
            "eumessages › Settings › Computer › Carry with eusync (phone), and Settings › Phone › Through eusync (computer)"),

        // ── Not yet ────────────────────────────────────────────────────
        Item("eufiles.marks", EuApps.EUFILES, "Bookmarks, starred files and the list of linked folders", Way.NOT_YET, null),
        Item("eumaps.places", EuApps.EUMAPS, "Saved places", Way.NOT_YET, null),
        Item("family.common", EuApps.EUSYNC, "One device name and one look for every app", Way.NOT_YET, null),
    )

    /** The rows for a phone ([phone] true) or a computer. */
    fun forDevice(phone: Boolean): List<Item> =
        ITEMS.filter { it.on == On.BOTH || it.on == (if (phone) On.PHONE else On.COMPUTER) }

    /** What stays where it is, in one line: so nobody looks for a switch that isn't there. */
    const val STAYS =
        "Mail (eumail), browsing (eubrowser), euview's recent files and eumaps' line of where " +
            "you've been stay on the device: eusync doesn't carry them."

    /** The two ways, in a sentence each — the page's "How it works". */
    const val HOW_RECORD =
        "Into your record: an app hands eumeter rows about your day, eumeter keeps them in your " +
            "record, and they travel wherever the record does. Each app's switch is its own; " +
            "eumeter's “What is recorded” has every one of them in one place."
    const val HOW_CARRIED =
        "Carried for the app: an app's own things go to an “eusuite” folder inside your record's " +
            "folder, one file per device so they never conflict. Only between your own devices: " +
            "never into a shared room."
}
