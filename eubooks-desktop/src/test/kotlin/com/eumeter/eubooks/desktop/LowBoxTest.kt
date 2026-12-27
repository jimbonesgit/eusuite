package com.eumeter.eubooks.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.eubooks.BookPicker
import com.eumeter.eubooks.EditDetails
import com.eumeter.eubooks.NoteBox
import com.eumeter.eubooks.Noting
import com.eumeter.eubooks.core.Anchor
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.Placement
import com.eumeter.look.LocalEuCovered
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The boxes with a field in them, on a phone on its side with its keyboard up: 122 dp are left (measured on the emulator,
 * 2026-12-27, where Keep and Cancel lay under the keyboard). The window here is a whole phone on its side, 914 by 411, and
 * [LocalEuCovered] is what the keyboard and the bars take of it: Android lets a box run on past what is left, and a window
 * as low as what is left would squeeze it and hide the fault, as it did.
 */
class LowBoxTest {
    private val left = 122.dp; private val covered = mutableStateOf<Dp?>(411.dp - left)
    /** The window draws before the test has it in hand: the box waits for that. */
    private val ready = mutableStateOf(false)
    private fun stage(box: @androidx.compose.runtime.Composable () -> Unit) = Stage(w = 914, h = 411, card = { if (ready.value) CompositionLocalProvider(LocalEuCovered provides covered.value) { box() } }) { Made.epub(File(it, "sample.epub")) }
    private val row = Annotation("h", "b", Kind.HIGHLIGHT, Anchor("the river", chapter = 0, start = 40, end = 49), Placement.PLACED, quote = "the river ran on past the stone and the light in the window", colour = "yellow")

    /** All that is shown is no higher than what is [left], and [buttons] and [typed] are whole. */
    private fun Stage.fits(vararg whole: String) {
        val all = words().filter { it.second.height > 0f }; val top = all.minOf { it.second.top }; val bottom = all.maxOf { it.second.bottom }
        assertTrue("${bottom - top} high, over what is left: $all", bottom - top <= left.value)
        for (x in whole) { val r = all.first { it.first == x }.second; assertTrue("“$x” is whole: $r", r.height >= 14 && r.width >= 14) }
    }

    @Test fun theNotesFieldAndItsButtonsFitWhatTheKeyboardLeaves() {
        lateinit var s: Stage; var kept: Annotation? = null; val n = Noting(row, fresh = true)
        s = stage { NoteBox(n, "b", s.store, onLeave = { }) { a, _ -> kept = a } }
        ready.value = true; s.use { until("the box") { has("Keep") }; pump(20); type("typed on its side"); shot("low-note"); fits("typed on its side", "Keep", "Cancel"); assertTrue("room to write in", words().first { it.first == "typed on its side" }.second.width >= 300); press("Keep"); assertEquals("typed on its side", kept!!.note) }
    }

    /** The keyboard comes up when the field has the keys, and the box is then another one round the same field: what is typed goes on in it. */
    @Test fun theFieldIsTheSameWhenTheKeyboardComesUpAndGoes() {
        covered.value = null; lateinit var s: Stage; val n = Noting(row, fresh = true)
        s = stage { NoteBox(n, "b", s.store, onLeave = { }) { _, _ -> } }
        ready.value = true; s.use { until("the box") { has("Note") }; pump(20); type("before"); shot("high-note"); covered.value = 411.dp - left; pump(20); assertFalse(has("Note")); type(" and after"); fits("before and after", "Keep", "Cancel")
            covered.value = null; pump(20); type(", and down again"); assertTrue("${words().map { it.first }}", has("before and after, and down again") && has("Note")) }
    }

    @Test fun aBooksDetailsAndTheListOfBooksFitToo() {
        lateinit var s: Stage; val which = mutableStateOf(0); val open = mutableStateOf(false); var saved: String? = null
        s = stage { if (!open.value) return@stage; val b = androidx.compose.runtime.remember { s.store.shelf().single() }
            if (which.value == 0) EditDetails(b, { }) { t, _ -> saved = t } else BookPicker("Which book?", listOf(b), { }) { saved = "picked " + it.title } }
        ready.value = true; s.use { until("the book is read") { store.shelf().singleOrNull()?.title == "A Sample" }; open.value = true; until("the details") { has("Save") }; pump(10); shot("low-details"); fits("A Sample", "Save", "Cancel"); press("Save"); assertEquals("A Sample", saved)
            which.value = 1; until("the list") { has("A Sample") && !has("Save") }; pump(10); shot("low-picker"); fits("Cancel"); press("A Sample"); assertEquals("picked A Sample", saved) }
    }

    /** A box with a field in it that is not eu-look's [com.eumeter.look.EuFieldBox] would be under the keyboard again. */
    @Test fun everyBoxWithAFieldIsTheOneThatFits() {
        val dir = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "eubooks/src/main/kotlin/com/eumeter/eubooks") }.first { it.isDirectory }; var seen = 0; val bad = ArrayList<String>()
        for (f in dir.walkTopDown().filter { it.extension == "kt" }) { val t = f.readText(); var i = t.indexOf("AlertDialog(")
            while (i >= 0) { var d = 0; var j = t.indexOf('(', i); do { if (t[j] == '(') d++ else if (t[j] == ')') d--; j++ } while (d > 0 && j < t.length); seen++
                if ("TextField(" in t.substring(i, j) || "SearchField(" in t.substring(i, j)) bad += f.name + ": " + t.substring(i, minOf(j, i + 120)); i = t.indexOf("AlertDialog(", i + 1) } }
        assertTrue("the boxes were found: $seen", seen >= 5); assertEquals(emptyList<String>(), bad)
    }
}
