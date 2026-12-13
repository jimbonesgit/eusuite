package com.eumeter.euhome

import com.eumeter.look.EuSetting

/**
 * EUHOME'S PAGE, ORGANISED (F4, 2026-12-07; eu-look EuSettings, as euview's
 * settings): the first page keeps what answers "what is on, what needs me"
 * (what runs now, where each thing stands) and under it a few groups, each
 * its own page, with one search over all of them. Every section is one that
 * stood in the single column before, with its words; none removed.
 *
 * This is the pure half: which group each section sits in (in the order the
 * groups stand, never A to Z), the words search reads, and where a link to a
 * section ([MainActivity.EXTRA_ASK], a status row) lands. The page itself is
 * MainActivity's.
 */
object HomePages {
    const val HOME = "home"
    const val NOTIFS = "notifs"
    const val BLOCKING = "blocking"
    const val CLOCK = "clock"
    const val OFF = "off"
    const val LOOK = "look"

    /** One section of the page: its key (links and status rows name it), the words on it, what else search finds it by. */
    class Section(val key: String, val label: String, val words: String)

    class Group(val id: String, val title: String, val about: String, val sections: List<Section>) {
        val items: List<EuSetting> get() = sections.map { EuSetting(it.label, it.words) }
    }

    val groups: List<Group> = listOf(
        Group(
            HOME, "eumeter's home screen", "Locking the screen, the power menu and shade, quick-settings switches, other apps' widgets.",
            listOf(
                Section("lock", "Screen lock, power menu, notification shade", "accessibility lock now power menu pull down notifications"),
                Section("quick", "Quick-settings switches", "brightness slider do not disturb bluetooth modify system settings nearby devices"),
                Section("widgets", "Other apps' widgets", "widget held release music calendar"),
            ),
        ),
        Group(
            NOTIFS, "Notifications and phone use", "Notification dots, eumeter's bell, screen time and app use.",
            listOf(
                Section("notifs", "Notification dots and eumeter's bell", "notification access listener dot bell held"),
                Section("usage", "Phone use", "usage access screen time unlocks app use"),
            ),
        ),
        Group(
            BLOCKING, "Blocking apps", "Keeping apps closed for a routine, and who gets through.",
            listOf(
                Section("block", "App blocking", "accessibility block apps routine test blocking battery optimisation firm gentle"),
                Section("through", "Let people through a block", "contacts groups calls messages call screening caller id spam do not disturb"),
            ),
        ),
        Group(
            CLOCK, "Hiding the clock", "The cover over the clock in other apps.",
            listOf(Section("clock", "Hide the clock in other apps", "accessibility status bar lock screen cover show the clock always-on display time narrower wider icons")),
        ),
        Group(
            OFF, "Turn everything off", "One act for everything that watches or blocks.",
            listOf(Section("off", "Turn everything off", "switch off stop disable watching blocking android settings")),
        ),
        Group(
            LOOK, "Appearance", "Dark or light, tones.",
            listOf(Section("look", "Appearance", "theme dark light phone tones follow the day and seasons colour")),
        ),
    )

    /** What stays on the first page, above the groups: found by these words while a search is typed. */
    const val LEAD_WORDS = "running now blocks status what euhome does where each stands if you uninstall euhome"

    /** The sections that stay on the first page. */
    val lead: Map<String, String> = linkedMapOf("blocks" to "Running now", "status" to "Where each stands")

    /** The words on the section [key] (what its place on a page is named by). */
    fun label(key: String): String = lead[key] ?: groups.firstNotNullOfOrNull { g -> g.sections.firstOrNull { it.key == key }?.label } ?: key

    /** Where a link to the section [key] lands: its group's page at that section; a null group = the first page. */
    fun place(key: String): Pair<String?, String> =
        groups.firstOrNull { g -> g.sections.any { it.key == key } }?.let { it.id to label(key) } ?: (null to label(key))
}
