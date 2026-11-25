package com.eumeter.ui.note

import com.eumeter.app.domain.sync.TextPieces
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * THE TWO VERSIONS OF A NOTE, NAMED SO THEY CAN BE TOLD APART (Jim,
 * 2026-11-22: "two versions from same device identically, like 'keep
 * model1' or 'keep model1' … useless buttons? especially when im on a
 * different device, see two edit rounds from same other device").
 *
 * A device's name alone names nothing when both versions were written on
 * it. What a person can use is WHEN each was written, WHICH IS NEWER, and
 * WHAT EACH CHANGED; the device is one part, said once.
 *
 *  - Both from one device: the device is said once ([Labels.sameDevice]),
 *    and each side leads with newer/older and its time:
 *    "Keep the newer (today 14:05)" / "Keep the older (today 13:20)".
 *  - Different devices: the device, then the time, then newer/older:
 *    "Keep model1's (today 14:05, newer)".
 *  - Times that read alike are told apart by their seconds; versions with
 *    no order to speak of (the same instant, or no time known) are "the one
 *    shown" and "the other one".
 *
 * [of] never returns two sides whose words are the same. Pure, shared by the
 * phone and the desktop; every "Keep …" / "Only …" button and every hunk's
 * "added in …" is built from here.
 */
object VersionSides {
    /**
     * One version: the device it was written on, as shown ("this device",
     * "model1"), when (null = not known), and the writer's id when there is
     * one — two unnamed writers both read "another device" without being
     * the same device, and are then told apart by time without the claim.
     */
    data class Side(val device: String, val at: Long?, val writerId: String? = null)

    /** One side's words. */
    data class Words(
        /** The whole button: "Keep the newer (today 14:05)". */
        val keep: String,
        /** The whole button: "Only the newer (today 14:05)". */
        val only: String,
        /** After "added" / "removed" / "rewritten": "in the newer version (today 14:05)", "on model1 (today 14:05, newer)". */
        val by: String,
        /** A noun phrase for a sentence: "the newer version (today 14:05)", "model1's version (today 14:05, newer)". */
        val noun: String,
        /** What it changed since the two last agreed: "+3 lines, −1"; "" when not known or nothing. */
        val delta: String = "",
    )

    data class Labels(
        val mine: Words,
        val theirs: Words,
        /** "Both were written on model1." — said once, when the device tells nothing apart; null otherwise. */
        val sameDevice: String? = null,
    ) {
        /** "Since they last agreed: the newer version (today 14:05) +3 lines, −1; the older version (today 13:20) +1 line." — "" when nothing is known. */
        val deltaLine: String get() {
            val parts = listOf(mine, theirs).filter { it.delta.isNotEmpty() }.map { it.noun + " " + it.delta }
            return if (parts.isEmpty()) "" else "Since they last agreed: " + parts.joinToString("; ") + "."
        }
    }

    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /**
     * When, for a reader now: "today 14:05", "yesterday 14:05", "Tue 14:05"
     * within a week, "3 Nov, 14:05", with the year when it is another one.
     * [seconds] adds them ("today 14:05:07"), for two times a minute cannot tell apart.
     */
    fun whenWords(at: Long, now: Long, zone: ZoneId, seconds: Boolean = false): String {
        val z = Instant.ofEpochMilli(at).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val hm = if (seconds) "%02d:%02d:%02d".format(z.hour, z.minute, z.second) else "%02d:%02d".format(z.hour, z.minute)
        val days = ChronoUnit.DAYS.between(z.toLocalDate(), today)
        // the clock hidden (EuClock): the day alone
        return when {
            days == 0L -> com.eumeter.look.EuClock.dateTime("today", hm, " ")
            days == 1L -> com.eumeter.look.EuClock.dateTime("yesterday", hm, " ")
            days in 2L..6L -> com.eumeter.look.EuClock.dateTime(z.dayOfWeek.name.take(1) + z.dayOfWeek.name.substring(1, 3).lowercase(), hm, " ")
            z.year != today.year -> com.eumeter.look.EuClock.dateTime(com.eumeter.common.EuDate.date(z.toLocalDate()), hm, " ")
            else -> com.eumeter.look.EuClock.dateTime("${z.dayOfMonth} ${MONTHS[z.monthValue - 1]}", hm)
        }
    }

    /** "+3 lines, −1" / "+1 line" / "−2 lines" / "" for nothing; a rewrite counts in [rewritten]: "+3 lines, 1 rewritten". */
    fun delta(added: Int, removed: Int, rewritten: Int = 0): String {
        val parts = ArrayList<String>()
        if (added > 0) parts += "+$added " + if (added == 1) "line" else "lines"
        if (removed > 0) parts += if (parts.isEmpty()) "−$removed " + (if (removed == 1) "line" else "lines") else "−$removed"
        if (rewritten > 0) parts += "$rewritten rewritten"
        return parts.joinToString(", ")
    }

    /**
     * The two sides' words. [mine] is the version on screen (or the first
     * parent), [theirs] the other. [summary] (the pieces' own count, when the
     * two share a base) gives each side's delta.
     */
    fun of(mine: Side, theirs: Side, now: Long, zone: ZoneId, summary: TextPieces.Summary? = null): Labels {
        val same = mine.device.trim().equals(theirs.device.trim(), ignoreCase = true)
        val ma = mine.at; val ta = theirs.at
        // the times, told apart by seconds when the minute reads alike
        var mt = ma?.let { whenWords(it, now, zone) }
        var tt = ta?.let { whenWords(it, now, zone) }
        if (ma != null && ta != null && ma != ta && mt == tt) {
            mt = whenWords(ma, now, zone, seconds = true); tt = whenWords(ta, now, zone, seconds = true)
        }
        // which is newer: only when both times are known and differ
        val ordered = ma != null && ta != null && ma != ta && mt != tt
        val mineNewer = ordered && ma!! > ta!!
        fun order(isMine: Boolean): String? = if (!ordered) null else if (isMine == mineNewer) "newer" else "older"
        val md = summary?.let { delta(it.mineAdded, it.mineRemoved, it.conflicts) }.orEmpty()
        val td = summary?.let { delta(it.theirsAdded, it.theirsRemoved, it.conflicts) }.orEmpty()

        fun words(side: Side, time: String?, isMine: Boolean, d: String): Words {
            val ord = order(isMine)
            if (same) {
                // the device tells nothing apart: lead with newer/older and the time
                val lead = ord ?: if (isMine) "one shown" else "other one"
                val tail = when {
                    ord != null -> " ($time)"
                    time != null && mt != tt -> " ($time)"
                    else -> ""
                }
                val version = if (ord != null) "the $lead version$tail" else "the $lead$tail"
                return Words(
                    keep = "Keep the $lead$tail",
                    only = "Only the $lead$tail",
                    by = "in $version",
                    noun = version,
                    delta = d,
                )
            }
            val detail = listOfNotNull(time, ord).joinToString(", ")
            val tail = if (detail.isEmpty()) "" else " ($detail)"
            val whose = possessive(side.device)
            return Words(
                keep = "Keep $whose$tail",
                only = "Only $whose$tail",
                by = "on ${side.device}$tail",
                noun = "$whose version$tail",
                delta = d,
            )
        }
        return Labels(
            mine = words(mine, mt, true, md),
            theirs = words(theirs, tt, false, td),
            sameDevice = if (same && (mine.writerId == null || theirs.writerId == null || mine.writerId == theirs.writerId))
                "Both were written on ${mine.device.trim()}." else null,
        )
    }

    private fun possessive(device: String): String = device.trim().let { if (it.endsWith("s")) "$it'" else "$it's" }
}
