package com.eumeter.euhome

import com.eumeter.common.AppBlocks
import com.eumeter.common.UseRows

/**
 * THE TEST OF BLOCKING (docs/USABILITY_2026-11-21.md, "test blocking"): a
 * real block, kept in the real book and met by the real service and the real
 * block screen, on ONE app for [SECONDS] seconds, gentle, ending by itself.
 * euhome opens the app itself, so the answer is on screen at once: the block
 * screen instead of the app means blocking works.
 *
 * It is told apart by its routine ([ROUTINE]) and never reaches eumeter:
 * not as a running block, not as a row in the record ([isTrialRow]).
 * Plain Kotlin: no Android, tested (CareTest).
 */
object BlockTrial {
    const val ROUTINE = "euhome-test"
    const val NAME = "Test of blocking"
    const val SECONDS = 20

    fun isTrial(b: AppBlocks.Block): Boolean = b.routineUid == ROUTINE
    fun isTrialRow(r: UseRows.Row): Boolean = AppBlocks.subjectFields(r.subject)["routine"] == ROUTINE

    fun block(pkg: String, now: Long): AppBlocks.Block = AppBlocks.Block(
        id = "$ROUTINE-$now", routineUid = ROUTINE, routineName = NAME,
        what = AppBlocks.What.BLOCK, packages = setOf(pkg), firm = false,
        startAt = now, endAt = now + SECONDS * 1000L,
    )

    /**
     * The app a test runs on when the person has chosen none: the first of
     * [preferred] (a calculator, a calendar… as this phone names them) that
     * can be blocked, else the first of [launchable]. Never an app that
     * always opens ([essentials]), never one of the family's.
     */
    fun sample(launchable: List<String>, preferred: List<String>, essentials: Set<String>): String? {
        fun fits(p: String) = p in launchable && !p.startsWith("com.eumeter.") && !AppBlocks.isEssential(p, essentials)
        return preferred.firstOrNull(::fits) ?: launchable.firstOrNull(::fits)
    }

    enum class Outcome { WORKED, WAITING, FAILED }

    /** [attempts]: the opens the test block stopped; it either stopped one, still runs, or ended having stopped none. */
    fun outcome(attempts: Int, endAt: Long, now: Long): Outcome = when {
        attempts > 0 -> Outcome.WORKED
        now < endAt -> Outcome.WAITING
        else -> Outcome.FAILED
    }

    private fun secondsLeft(endAt: Long, now: Long): Int = ((endAt - now + 999) / 1000).toInt().coerceIn(0, SECONDS)

    /** The result, in one plain line. [service]: where App blocking stands now. */
    fun line(app: String, attempts: Int, endAt: Long, now: Long, service: BlockWords.Service): String = when (outcome(attempts, endAt, now)) {
        Outcome.WORKED -> "Blocking works: euhome kept $app closed." +
            if (now < endAt) " The test ends by itself in ${secondsLeft(endAt, now)} s." else " The test has ended; $app opens as usual."
        Outcome.WAITING -> "Testing: $app is blocked for ${secondsLeft(endAt, now)} s more. Open it now: euhome's block screen should come up instead."
        Outcome.FAILED -> "Blocking didn't work: $app wasn't kept closed in the test. " + when (service) {
            BlockWords.Service.OFF -> "App blocking is off."
            BlockWords.Service.STALLED -> "App blocking is on in Android's settings, but its service isn't running. Switch “euhome · App blocking” off and on again under Accessibility."
            BlockWords.Service.RUNNING, BlockWords.Service.STARTING ->
                "The service is on, but Android didn't tell it that $app came to the front. Test once more; if it fails again, switch “euhome · App blocking” off and on under Accessibility."
        }
    }
}

/** Battery optimisation, as Android applies it to euhome: the row's words. Plain Kotlin, tested. */
object BatteryWords {
    /** [unrestricted]: PowerManager.isIgnoringBatteryOptimizations — Android leaves euhome alone in the background. */
    fun line(unrestricted: Boolean): String =
        if (unrestricted) "Android isn't restricting euhome in the background."
        else "Android's battery optimisation applies to euhome. On some phones that stops its services after a while in the background: a block then stops being kept, with no word."

    const val HINT = "Android opens its battery optimisation list: show “All apps”, pick “euhome”, choose “Don't optimise”. " +
        "euhome asks for no permission for this; the choice is made in Android's list and can be undone there."
}

/**
 * "TURN EVERYTHING OFF" (docs/USABILITY_2026-11-21.md): one act for every
 * euhome function that watches or blocks. What euhome can switch off itself
 * it does (an accessibility service that is connected may switch itself
 * off); what only Android's settings can withdraw is NAMED as such and its
 * page opened, never pretended. Each part is switched on again one by one,
 * in its own section of the page. Plain Kotlin: no Android, tested (CareTest).
 */
object OffPlan {
    /** [section]: the part's section on euhome's page. [where]: its switch in Android's settings. */
    enum class Part(val label: String, val section: String, val where: String) {
        BLOCK("App blocking", "block", "Accessibility › euhome · App blocking"),
        CLOCK("Hiding the clock in other apps", "clock", "Accessibility › euhome · Hide the clock"),
        LOCK("Lock, power menu and shade from eumeter's home", "lock", "Accessibility › euhome"),
        NOTIFS("Notification dots and eumeter's bell", "notifs", "Notification access › euhome"),
        USAGE("Phone use", "usage", "Usage access › euhome"),
        SCREENING("Silencing calls during a block", "through", "Default apps › Caller ID & spam app"),
        CONTACTS("Knowing who calls or writes", "through", "Apps › euhome › Permissions › Contacts"),
        DND("Keeping the phone quiet during a block, and the Do not disturb switch", "quick", "Do not disturb access › euhome"),
    }

    /** [own]: euhome switches these off itself. [android]: on, and only Android's settings can switch them off. */
    data class Plan(val own: List<Part>, val android: List<Part>) {
        val nothingOn: Boolean get() = own.isEmpty() && android.isEmpty()
    }

    /**
     * An accessibility service that is RUNNING is connected, and can switch
     * itself off; one that is on in Android's settings but not connected
     * (stalled, or a moment after a start) can only be switched off there.
     */
    fun of(
        block: BlockWords.Service, clock: BlockWords.Service, lock: BlockWords.Service,
        notifs: Boolean, usage: Boolean, screening: Boolean, contacts: Boolean, dnd: Boolean,
    ): Plan {
        val own = ArrayList<Part>(); val android = ArrayList<Part>()
        for ((part, s) in listOf(Part.BLOCK to block, Part.CLOCK to clock, Part.LOCK to lock)) when (s) {
            BlockWords.Service.RUNNING -> own += part
            BlockWords.Service.STARTING, BlockWords.Service.STALLED -> android += part
            BlockWords.Service.OFF -> Unit
        }
        if (notifs) android += Part.NOTIFS
        if (usage) android += Part.USAGE
        if (screening) android += Part.SCREENING
        if (contacts) android += Part.CONTACTS
        if (dnd) android += Part.DND
        return Plan(own, android)
    }

    private fun bullets(parts: List<Part>) = parts.joinToString("\n") { "• " + it.label }

    /** The ask: names everything it will switch off, and everything it can't. */
    fun ask(plan: Plan): String = buildString {
        if (plan.own.isNotEmpty()) append("euhome switches off now:\n").append(bullets(plan.own)).append("\n\n")
        if (plan.android.isNotEmpty()) {
            append(if (plan.own.isEmpty()) "Only Android's settings can switch these off. " else "Only Android's settings can switch these off: ")
            append("euhome opens the first page, and lists every one that is still on here, each with its own button:\n")
            append(bullets(plan.android)).append("\n\n")
        }
        append("Each can be switched on again, one by one, in its own section of this page. ")
        append("The brightness and Bluetooth switches and other apps' widgets stay as they are: they watch nothing and block nothing. Nothing in eumeter's record changes.")
    }

    /** After the act: what went, what didn't, what is left for Android's settings. */
    fun said(off: List<Part>, failed: List<Part>, android: List<Part>): String = listOfNotNull(
        off.takeIf { it.isNotEmpty() }?.let { "Switched off: " + it.joinToString(", ") { p -> p.label } + "." },
        failed.takeIf { it.isNotEmpty() }?.let { "Not switched off (Android refused): " + it.joinToString(", ") { p -> p.label } + ". Switch them off in Android's settings." },
        android.takeIf { it.isNotEmpty() }?.let { (if (it.size == 1) "1 more is" else "${it.size} more are") + " still on until switched off in Android's settings: listed under “Turn everything off”." },
    ).joinToString(" ").ifEmpty { "Nothing was on." }

    /** Why the act isn't offered while a block runs: it would be one tap round the block's own End (U48). */
    const val BLOCK_RUNNING = "A block is running. End it first (at the top of this page), or let it end; then everything can be switched off here. " +
        "Android's own settings always work."
}
