package com.eumeter.seam

import android.content.Context
import android.os.Bundle

/**
 * WHAT ONE APP OFFERS THE FAMILY on the phone. An app names its class in the
 * manifest (meta-data `com.eumeter.seam.offers`); [EuFamilyProvider] makes
 * one with its no-argument constructor the first time it is asked.
 *
 * Rules (docs/INTEGRATION_BUILD.md §4):
 *  - [answer] returns null for a method it does not know. Null is "absent",
 *    never an error, so a newer caller works with an older answerer.
 *  - Anything that reveals what the person keeps (`use`, `search`, `face`)
 *    is behind a switch in this app, off until the person turns it on, and
 *    answers null while off. `hello` / `open` reveal nothing.
 *  - Never content the person didn't choose to share: counts and times, not
 *    message text. The one exception is a WINDOW the person asked for —
 *    eumessages' `tray` shows held notifications under eumeter's bell — and
 *    a window is shown, never kept, by the app that shows it.
 */
interface EuOffers {
    /** Method names this app answers, beyond `hello` (listed in hello's reply). */
    fun offers(ctx: Context): List<String>

    /** The answer to [method], or null when this app doesn't answer it (or it is switched off). */
    fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle?

    /**
     * The same, knowing WHICH family app asks ([caller] = its package, as
     * Android names it — never what the caller claims). For methods that
     * only one app may use (the carry folder: eusync). Defaults to [answer].
     */
    fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? =
        answer(ctx, method, arg, extras)

    /**
     * This app's backup for eulock, streamed ([EuBackup]); null = it doesn't
     * offer one ("can't be protected yet" in eulock). Only eulock is let in.
     */
    fun backup(ctx: Context): EuBackup.Source? = null

    /** Taking a backup back from eulock ([EuBackup]); null = it doesn't. */
    fun restore(ctx: Context): EuBackup.Sink? = null

    /**
     * Any OTHER file this app's door streams ([EuFamilyProvider.openFile]:
     * every path but `backup` / `restore`), for [caller] (its package, as
     * Android names it). Null = absent. The app checks who asks itself, as
     * for any op; [EuPipe] makes the pipe. Used for custom ring sounds
     * (eu-common FamilyClock.OP_SOUND: eumeter takes and lends audio to euclock).
     */
    fun openFile(ctx: Context, uri: android.net.Uri, mode: String, caller: String?): android.os.ParcelFileDescriptor? = null
}
