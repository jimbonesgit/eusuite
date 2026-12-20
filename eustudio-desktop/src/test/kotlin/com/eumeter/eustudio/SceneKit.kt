package com.eumeter.eustudio

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import java.io.File

/**
 * A scene walked the way a person walks it: by the words and the icons' names
 * on it, not by where they happen to be drawn. Also says what does not fit.
 */
class Walk(val scene: ImageComposeScene, private val touch: Boolean, private val width: Int, private val height: Int = 900) {
    var t = 0L
    private val shots = System.getenv("EUSTUDIO_SHOTS")?.let { File(it).apply { mkdirs() } }

    fun pump(n: Int = 12) { repeat(n) { scene.render(t * 1_000_000); Thread.sleep(5); t += 16 } }

    /** A page that slid or faded in has arrived. */
    fun settle() { repeat(8) { scene.render(t * 1_000_000); Thread.sleep(5); t += 80 }; pump(3) }

    fun shot(name: String) { settle(); val img = scene.render(t * 1_000_000); shots?.let { File(it, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes) } }

    /** The page and what lies over it (menus, dialogs), the topmost first. Compose 1.7 gives a scene's tree to no one outside its own test kit, so it is looked up by name. */
    private fun owners(): List<SemanticsOwner> {
        fun Any.field(name: String): Any? = javaClass.getDeclaredField(name).apply { isAccessible = true }.get(this)
        val inner = scene.field("scene")!!
        val over = (inner.field("layers") as List<*>).map { it!!.field("owner")!! }
        return (listOf(inner.field("mainOwner")!!) + over).reversed().map { it.field("semanticsOwner") as SemanticsOwner }
    }
    private fun nodes(): List<SemanticsNode> = owners().flatMap { it.getAllSemanticsNodes(mergingEnabled = true) }
    private fun words(n: SemanticsNode): List<String> =
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            listOfNotNull(n.config.getOrNull(SemanticsProperties.EditableText)?.text)

    /** Everything that can be read on the screen now. */
    fun said(): List<String> = nodes().flatMap(::words)
    fun sees(text: String) = said().any { it.contains(text) }

    private fun find(text: String, nth: Int): SemanticsNode? {
        val all = nodes().filter { it.size.width > 0 && it.boundsInWindow.width > 0 && it.boundsInWindow.height > 0 }
        val exact = all.filter { text in words(it) }
        // what can be pressed before a word that is only said (the page "Record" before a button of that name is the caller's nth)
        val hits = exact.ifEmpty { all.filter { n -> words(n).any { it.startsWith(text) } } }.sortedBy { if (it.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick) != null) 0 else 1 }
        return hits.getOrNull(nth)
    }
    fun where(text: String, nth: Int = 0): Rect = find(text, nth)?.boundsInWindow ?: error("\"$text\" is not on the screen. There is: ${said()}")

    /** Pressed where it is; below the fold it is scrolled to first, as a person would. */
    fun press(text: String, nth: Int = 0) {
        var tries = 0
        while (find(text, nth) == null && tries++ < 10) if (!touch) { scene.sendPointerEvent(PointerEventType.Scroll, Offset(width / 2f, height * 0.8f), scrollDelta = Offset(0f, 2f), type = PointerType.Mouse); settle() } else {
            // down the page first, then back up it
            val h = height * 0.3f; val by = if (tries <= 5) -height / 5f else height / 5f
            drag(Offset(width / 2f, h), Offset(width / 2f, h + by)); settle()
        }
        at(where(text, nth).center)
    }
    fun at(o: Offset) {
        val type = if (touch) PointerType.Touch else PointerType.Mouse
        if (!touch) scene.sendPointerEvent(PointerEventType.Move, o, type = type)
        scene.sendPointerEvent(PointerEventType.Press, o, type = type)
        scene.sendPointerEvent(PointerEventType.Release, o, type = type)
        pump(); settle()
    }
    fun drag(from: Offset, to: Offset, steps: Int = 12) {
        val type = if (touch) PointerType.Touch else PointerType.Mouse
        scene.sendPointerEvent(PointerEventType.Press, from, type = type)
        for (k in 1..steps) scene.sendPointerEvent(PointerEventType.Move, from + (to - from) * (k.toFloat() / steps), type = type)
        scene.sendPointerEvent(PointerEventType.Release, to, type = type)
        pump()
    }

    /** NOTHING TO SCROLL SIDEWAYS FOR: no pressable thing lies outside the screen's width, whatever is above or below. */
    fun assertNothingBeyondTheSides(page: String) {
        val out = nodes()
            .filter { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick) != null && it.size.width > 0 }
            .filter { it.positionInWindow.x < -1f || it.positionInWindow.x + it.size.width > width + 1f }
        assertTrue("$page: beyond the sides: ${out.map(::words)}", out.isEmpty())
    }
}

/** "Harbour light", made up: a band from a feel, a tune over it, balanced a little. */
fun madeUpSong(s: com.eumeter.eustudio.studio.Studio, home: File) {
    s.createFrom(File(home, "harbour-light"), "Harbour light", Grooves.feel("laid") ?: Grooves.FEELS[2])
    val tune = listOf(69 to 1.5, 72 to 0.5, 74 to 1.0, 76 to 1.0, 74 to 1.5, 72 to 0.5, 69 to 2.0, 67 to 1.5, 69 to 0.5, 72 to 1.0, 74 to 1.0, 72 to 3.0)
    var at = 0.0
    val notes = tune.map { (pitch, length) -> Note(at, length * 0.9, pitch, 0.8).also { at += length } }
    s.setPattern(s.project!!.patterns.getValue("tune").copy(name = "Evening tune", notes = notes))
    s.repeatPlacement(s.project!!.arrangement.first { it.track == "tune" })
    s.setTrack(s.project!!.track("chords")!!.copy(gain = 0.7, pan = -0.2))
    s.selectTrack("tune"); s.placed = s.project!!.arrangement.first { it.track == "tune" }; s.patternId = "tune"
}
