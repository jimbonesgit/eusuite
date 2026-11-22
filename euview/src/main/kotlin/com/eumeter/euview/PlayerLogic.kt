package com.eumeter.euview

import com.eumeter.ui.files.ZoomMath
import java.util.Locale

/**
 * THE PLAYER'S PURE PARTS — no Android, no Compose, so the JVM tests hold
 * them (PlayerLogicTest): the speeds, the seek arithmetic, the picture's fit,
 * the clock's words, and what a remembered place is worth keeping.
 */
object PlayerLogic {

    /** The speeds offered, slowest first; 1× is the default. */
    val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

    /** The step of ±10 s buttons and of each double tap on a side. */
    const val SKIP_MS = 10_000L

    /** "1×", "1.5×", "0.75×" — the speed as the chip shows it. */
    fun speedLabel(speed: Float): String {
        val s = String.format(Locale.ROOT, "%.2f", speed).trimEnd('0').trimEnd('.')
        return "$s×"
    }

    /** The speed in [SPEEDS] nearest to [speed] (a stored value from an older list still lands on one offered). */
    fun nearestSpeed(speed: Float): Float = SPEEDS.minBy { kotlin.math.abs(it - speed) }

    /** Where a skip of [deltaMs] from [positionMs] lands: never before the start, never past the end (when known). */
    fun seekTarget(positionMs: Long, deltaMs: Long, durationMs: Long): Long {
        val t = (positionMs + deltaMs).coerceAtLeast(0L)
        return if (durationMs > 0) t.coerceAtMost(durationMs) else t
    }

    /**
     * The largest box of aspect [aspect] (width ÷ height) that fits inside
     * [boxW] × [boxH] — the picture is never stretched, only letterboxed.
     * An unknown aspect (≤ 0) is taken as 16:9.
     */
    fun fit(aspect: Float, boxW: Float, boxH: Float): Pair<Float, Float> {
        if (boxW <= 0f || boxH <= 0f) return 0f to 0f
        val a = if (aspect > 0f && aspect.isFinite()) aspect else 16f / 9f
        return if (boxW / boxH > a) (boxH * a) to boxH else boxW to (boxW / a)
    }

    /** "0:07", "1:02:03"; with [remaining], the time left as "−0:53". */
    fun clock(ms: Long, remaining: Boolean = false): String {
        val total = ms.coerceAtLeast(0) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        val t = if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.ROOT, "%d:%02d", m, s)
        return if (remaining) "−$t" else t
    }

    /**
     * How the picture is being looked at: [scale] 1 is the fitted picture,
     * [x] / [y] how far its centre is moved from the screen's centre (px).
     */
    data class Zoom(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
        val zoomed: Boolean get() = scale > 1.01f
    }

    /**
     * [z] after a pinch step: enlarged by [factor] about the point between the
     * fingers ([cx], [cy], measured from the middle of the box) and moved by
     * [panX], [panY] — the family's one zoom arithmetic ([ZoomMath], the same
     * as a picture's or a PDF page's). The fitted picture is [picW] × [picH]
     * in a box of [boxW] × [boxH]: never smaller than fitted, never past
     * [ZoomMath.MAX], and an edge never comes away from its side. A call with
     * factor 1 and no pan only brings a place back inside those bounds (the
     * phone was turned).
     */
    fun zoom(z: Zoom, factor: Float, cx: Float, cy: Float, panX: Float, panY: Float, picW: Float, picH: Float, boxW: Float, boxH: Float): Zoom {
        val f = if (factor.isFinite() && factor > 0f) factor else 1f
        val scale = (z.scale * f).coerceIn(ZoomMath.MIN, ZoomMath.MAX)
        if (scale <= ZoomMath.MIN) return Zoom()
        val k = scale / z.scale
        return Zoom(
            scale,
            ZoomMath.clamp(ZoomMath.zoomAbout(z.x, cx, k) + panX, picW, scale, boxW),
            ZoomMath.clamp(ZoomMath.zoomAbout(z.y, cy, k) + panY, picH, scale, boxH),
        )
    }

    /** "2.4×" — the enlargement as it is shown while pinching. */
    fun zoomLabel(scale: Float): String = String.format(Locale.ROOT, "%.1f×", scale)

    /** Which part of the picture a tap fell in: -1 the left third, 1 the right third, 0 the middle. */
    fun side(x: Float, width: Float): Int = when {
        width <= 0f -> 0
        x < width / 3f -> -1
        x > width * 2f / 3f -> 1
        else -> 0
    }

    // ── a finger drawn across the picture ────────────────────────────────────

    /** What one finger moving over the picture is doing, decided once it has left the slop. */
    enum class Drag { UNDECIDED, SEEK, OTHER }

    /**
     * A finger that moved [dx], [dy] from where it came down: still a tap
     * (inside [slop]), a SEEK when it went clearly sideways, anything else
     * (up, down, a diagonal) is not a seek and never becomes one later in
     * the same touch.
     */
    fun dragKind(dx: Float, dy: Float, slop: Float): Drag {
        if (dx * dx + dy * dy <= slop * slop) return Drag.UNDECIDED
        return if (kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.5f) Drag.SEEK else Drag.OTHER
    }

    /**
     * How much time the whole width of the picture is worth to a drag: 90 s
     * for an ordinary video (fine enough to find a sentence), a tenth of a
     * long one (a two-hour film: 12 minutes a width), never more than the
     * file itself. 0 when the length is unknown: then there is no drag seek.
     */
    fun dragSpan(durationMs: Long): Long =
        if (durationMs <= 0) 0L else minOf(durationMs, maxOf(90_000L, durationMs / 10))

    /** Where a drag of [dxPx] across a picture [widthPx] wide leads from [fromMs]: inside the file, [fromMs] itself when nothing is known. */
    fun dragSeek(fromMs: Long, dxPx: Float, widthPx: Float, durationMs: Long): Long {
        if (widthPx <= 0f || durationMs <= 0 || !dxPx.isFinite()) return fromMs
        return seekTarget(fromMs, (dxPx / widthPx * dragSpan(durationMs)).toLong(), durationMs)
    }

    /** "+0:42", "−1:05": how far a drag has moved the time. */
    fun signedClock(deltaMs: Long): String = (if (deltaMs < 0) "−" else "+") + clock(kotlin.math.abs(deltaMs))

    /**
     * The enlargement at which the fitted picture ([picW] × [picH]) covers
     * the whole box, its overflow cut off ("Fill"): 1 when it already does,
     * never past [ZoomMath.MAX].
     */
    fun fillScale(picW: Float, picH: Float, boxW: Float, boxH: Float): Float {
        if (picW <= 0f || picH <= 0f || boxW <= 0f || boxH <= 0f) return 1f
        return maxOf(boxW / picW, boxH / picH).coerceIn(ZoomMath.MIN, ZoomMath.MAX)
    }

    // ── tracks, and what happens at the end ──────────────────────────────────

    /**
     * A sound or subtitle track in words: its language ("English"), the
     * file's own name for it when it adds anything ("English · Commentary"),
     * else "Track 2". [language] is a tag as files carry it ("en", "eng",
     * "und").
     */
    fun trackLabel(label: String?, language: String?, number: Int, locale: Locale = Locale.getDefault()): String {
        val lang = language?.takeIf { it.isNotBlank() && it != "und" }?.let { tag ->
            val l = Locale.forLanguageTag(tag)
            l.getDisplayLanguage(locale).takeIf { it.isNotBlank() && !it.equals(tag, ignoreCase = true) }
                ?.replaceFirstChar { c -> c.titlecase(locale) }
        }
        val own = label?.trim()?.takeIf { it.isNotEmpty() && !it.equals(lang, ignoreCase = true) }
        return listOfNotNull(lang, own).joinToString(" · ").ifEmpty { "Track $number" }
    }

    /** [labels] told apart where two read the same: "English", "English (2)". */
    fun distinct(labels: List<String>): List<String> {
        val seen = HashMap<String, Int>()
        return labels.map { l -> val n = (seen[l] ?: 0) + 1; seen[l] = n; if (n == 1) l else "$l ($n)" }
    }

    /** What the player does when a file has played out. */
    enum class WhenEnded(val label: String) { STOP("Stop"), REPEAT("Play it again"), NEXT("Play the next") }

    /** The choices offered: "Play the next" only where there is a folder to go on in. */
    fun whenEndedChoices(hasFolder: Boolean): List<WhenEnded> =
        if (hasFolder) listOf(WhenEnded.STOP, WhenEnded.REPEAT, WhenEnded.NEXT) else listOf(WhenEnded.STOP, WhenEnded.REPEAT)

    /** The stored choice as it holds for this file: "Play the next" with no folder (or an unknown word) is Stop. */
    fun whenEnded(stored: String?, hasFolder: Boolean): WhenEnded {
        val w = WhenEnded.entries.firstOrNull { it.name == stored } ?: WhenEnded.STOP
        return if (w == WhenEnded.NEXT && !hasFolder) WhenEnded.STOP else w
    }

    /**
     * Whether a place reached in a file is worth keeping: past the first few
     * seconds, and not at the very end (a file played out opens at its start
     * again). Short clips (under a minute) are never resumed.
     */
    fun worthResuming(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs in 1 until 60_000) return false
        if (positionMs < 5_000) return false
        if (durationMs > 0 && positionMs > durationMs - 10_000) return false
        return true
    }
}

/**
 * REMEMBERED PLACES — "how far into this file did I get", for a video's time
 * or a PDF's page, kept in euview's own app data (no permission: the app's
 * private preferences). Pure over [Kv] so it is testable.
 *
 * A file is known by its name and size where the provider says both: the same
 * video handed over twice — from two apps, under two different content://
 * addresses — is the same file. Without a size, its address is all there is.
 * Only the newest [cap] places are kept.
 */
class ResumeBook(private val kv: Kv, private val cap: Int = 300, private val now: () -> Long = System::currentTimeMillis) {

    /** The storage underneath: strings by key (SharedPreferences on the phone, a map in tests). */
    interface Kv {
        fun all(): Map<String, String>
        fun get(key: String): String?
        fun put(key: String, value: String)
        fun remove(keys: Collection<String>)
    }

    fun load(fileKey: String, what: String): Long? =
        kv.get(entryKey(fileKey, what))?.substringBefore('@')?.toLongOrNull()

    fun save(fileKey: String, what: String, value: Long?) {
        val k = entryKey(fileKey, what)
        if (value == null) { kv.remove(listOf(k)); return }
        kv.put(k, "$value@${now()}")
        prune()
    }

    private fun prune() {
        val all = kv.all()
        if (all.size <= cap) return
        val stamp = { v: String -> v.substringAfter('@', "0").toLongOrNull() ?: 0L }
        val drop = all.entries.sortedBy { stamp(it.value) }.take(all.size - cap).map { it.key }
        kv.remove(drop)
    }

    companion object {
        /** The key a file is known by: its name and size when both are known, else its address. */
        fun fileKey(name: String, size: Long?, address: String?): String =
            if (size != null && size > 0) "n:$name|$size" else "u:${address ?: name}"

        private fun entryKey(fileKey: String, what: String) = "$what\u0000$fileKey"
    }
}
