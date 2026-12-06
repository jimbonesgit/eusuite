package com.eumeter.eutube.phone.core

/** A part of a video SponsorBlock's contributors marked: a sponsor's message, an intro, a recap. */
data class Segment(val startMs: Long, val endMs: Long, val category: String)

/** SmartTube's four actions for a category (SponsorBlockData.ACTION_*), in their order. */
enum class SegmentAct { SKIP, SKIP_AND_SAY, ASK, NOTHING }

sealed class SegmentMove {
    object None : SegmentMove()
    /** Playback goes to [toMs] now; [say] = their "skip with a message". */
    data class Skip(val toMs: Long, val category: String, val say: Boolean) : SegmentMove()
    /** Their "show a dialog": on a phone, a button on the picture for as long as the segment lasts. */
    data class Offer(val toMs: Long, val category: String) : SegmentMove()
}

/** A coloured stretch of the seek bar, 0–1 of its length. */
data class SegmentMark(val start: Float, val end: Float, val category: String)

/**
 * Watching a playing video for its segments. The segments and every setting are SmartTube's
 * (fetched by its MediaServiceCore, chosen in its SponsorBlock settings: data/Watched); the
 * deciding below follows its SponsorBlockController (findMatchedSegments, applyActions), which
 * cannot be run as it is because it is welded to the TV player's presenter.
 *
 * A segment is caught in its first two seconds (scaled by speed), so a place sought by hand
 * deeper inside one plays. Skipped segments that follow within three seconds go in one jump.
 */
class SegmentWatch(
    segments: List<Segment>,
    private val act: (category: String) -> SegmentAct,
    /** Their "ignore segments shorter than". */
    private val ignoredMs: Long = 0,
    /** Their "don't skip a segment again". */
    private val skipOnce: Boolean = false,
) {
    private val all: List<Segment> = segments.filter { it.endMs > it.startMs }.sortedBy { it.startMs }
    private val active = ArrayList(all)
    private var lastSkipTo = 0L

    val isEmpty: Boolean get() = all.isEmpty()

    /** Called a few times a second with where playback is. */
    fun at(positionMs: Long, durationMs: Long, speed: Float, playing: Boolean): SegmentMove {
        val offer = offerAt(positionMs, durationMs)
        if (!playing) return offer
        val found = caught(positionMs, speed)
        if (found.isEmpty()) { lastSkipTo = 0; return offer }
        val last = found.last()
        val to = if (durationMs > 0) last.endMs.coerceAtMost(durationMs) else last.endMs
        val again = lastSkipTo == to
        lastSkipTo = to
        if (skipOnce) active.removeAll(found)
        if (again || to - positionMs < ignoredMs) return offer
        return when (act(last.category)) {
            SegmentAct.SKIP -> SegmentMove.Skip(to, last.category, say = false)
            SegmentAct.SKIP_AND_SAY -> SegmentMove.Skip(to, last.category, say = true)
            SegmentAct.ASK, SegmentAct.NOTHING -> offer
        }
    }

    /** An asked-about segment the place is inside (anywhere in it): the button to skip it. */
    private fun offerAt(positionMs: Long, durationMs: Long): SegmentMove {
        val inside = all.firstOrNull { act(it.category) == SegmentAct.ASK && positionMs >= it.startMs && positionMs < it.endMs } ?: return SegmentMove.None
        val to = if (durationMs > 0) inside.endMs.coerceAtMost(durationMs) else inside.endMs
        if (to - positionMs < ignoredMs.coerceAtLeast(1_000)) return SegmentMove.None
        return SegmentMove.Offer(to, inside.category)
    }

    private fun skips(segment: Segment): Boolean = act(segment.category).let { it == SegmentAct.SKIP || it == SegmentAct.SKIP_AND_SAY }

    private fun inWindow(positionMs: Long, segment: Segment, speed: Float): Boolean {
        val window = (2_000 * (if (speed > 0f) speed else 1f)).toLong()
        return positionMs >= segment.startMs && positionMs <= minOf(segment.startMs + window, segment.endMs)
    }

    private fun caught(positionMs: Long, speed: Float): List<Segment> {
        val found = ArrayList<Segment>()
        for (segment in active) {
            if (found.isEmpty()) {
                if (inWindow(positionMs, segment, speed) && skips(segment)) found += segment
            } else if (skips(segment) && inWindow(found.last().endMs + 3_000, segment, speed)) found += segment
        }
        return found
    }

    /** The bar's coloured stretches, for the categories their settings mark. */
    fun marks(durationMs: Long, marked: (category: String) -> Boolean): List<SegmentMark> {
        if (durationMs <= 0) return emptyList()
        return all.filter { marked(it.category) && it.startMs < durationMs }.map {
            SegmentMark((it.startMs.toFloat() / durationMs).coerceIn(0f, 1f), (it.endMs.toFloat() / durationMs).coerceIn(0f, 1f), it.category)
        }
    }
}
