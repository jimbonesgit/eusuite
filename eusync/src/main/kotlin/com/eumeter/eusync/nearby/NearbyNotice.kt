package com.eumeter.eusync.nearby

import android.provider.Settings

/**
 * THE NOTICE THAT STANDS WHILE THE TWO ARE LINKED, switched off by the person in Android's own settings (Jim,
 * 2026-12-26). Android ties holding the link in the background to that notice; it lets the person switch the notice's
 * category off, and then goes on holding the link with nothing shown (seen on an emulator, Android 17). An app may not
 * switch it off itself, so the Nearby page leads there ([NearbyBody]). What is said once, gone and back, has a
 * category of its own and is not touched by it.
 *
 * Plain values, so what the button asks Android for is a unit test (NearbyNoticeTest).
 */
object NearbyNotice {
    /** The notice's category (its channel); [NearbyLink] shows the standing notice in it and nothing else. */
    const val CHANNEL = "nearby"

    /** One of Android's settings pages: what is asked for, and with which words. */
    data class Page(val action: String, val extras: Map<String, String>)

    /** The category's own page first; where a phone has none, eusync's page of all its notices. */
    fun pages(packageName: String): List<Page> = listOf(
        Page(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, mapOf(Settings.EXTRA_APP_PACKAGE to packageName, Settings.EXTRA_CHANNEL_ID to CHANNEL)),
        Page(Settings.ACTION_APP_NOTIFICATION_SETTINGS, mapOf(Settings.EXTRA_APP_PACKAGE to packageName)),
    )

    fun words(off: Boolean): String =
        if (off) "The notice is off. The link works as before, and nothing stands in the pull-down while the two are linked."
        else "While the two are linked, Android keeps a notice standing for it. You can switch that notice off in Android's settings: the link keeps working without it."

    /** Said under either: what stays. */
    const val STAYS = "Your computer gone or back is still told once, and so is what arrives from it."
}
