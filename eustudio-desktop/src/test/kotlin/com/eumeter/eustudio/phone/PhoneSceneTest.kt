package com.eumeter.eustudio.phone

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.eustudio.ProjectFiles
import com.eumeter.eustudio.Walk
import com.eumeter.eustudio.desktop.deskStudio
import com.eumeter.eustudio.studio.Studio
import com.eumeter.look.EuFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * THE PHONE'S SCREENS WALKED AS A NEWCOMER WALKS THEM, at 360 x 780 (Jim,
 * 2026-12-20: "imagine being a naive user and wanting to put a track
 * together"): found by their words, pressed, and what came of it checked in
 * the piece and its files. The same walk with letters twice as large.
 */
class PhoneSceneTest {
    companion object { init { System.setProperty("java.vm.name", "Dalvik") } }

    private fun walk(font: Float, dark: Boolean = true, tall: Int = 780, wide: Int = 360, body: Walk.(Studio, FakeDoor) -> Unit) {
        val home = Files.createTempDirectory("eustudio-phone").toFile()
        val s = deskStudio(CoroutineScope(SupervisorJob() + Dispatchers.Main), quiet = true)
        val door = FakeDoor(home) { s.close() }
        Backs.on.clear()
        val d = 3f
        val scene = ImageComposeScene((wide * d).toInt(), (tall * d).toInt(), Density(d, font)) {
            EuFamily(dark) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { StudioApp(s, door) } }
        }
        try { Walk(scene, true, (wide * d).toInt(), (tall * d).toInt()).apply { pump(); body(s, door) } } finally { s.stop(); scene.close(); home.deleteRecursively() }
    }

    @Test fun aNewcomerMakesAFirstSong() = walk(1f) { s, door -> firstSong(s, door, "") }
    @Test fun theSameWithLettersTwiceAsLarge() = walk(2f) { s, door -> firstSong(s, door, "large-") }

    private fun Walk.firstSong(s: Studio, door: FakeDoor, n: String) {
        shot("${n}1-shelf-empty")
        press("Start your first song"); shot("${n}2-how-should-it-feel")
        press("Start empty"); shot("${n}3-song-empty")
        assertTrue(s.project != null)
        assertNothingBeyondTheSides("Song")
        // nothing to play: said, not silence
        press("Play"); assertTrue(s.line, s.line.startsWith("There is nothing to hear yet")); shot("${n}4-nothing-to-hear")
        // a beat
        press("Add a track"); shot("${n}5-add-a-track")
        press("A beat"); shot("${n}6-which-beat")
        val feels = com.eumeter.eustudio.Grooves.offered(s.project!!, com.eumeter.eustudio.Grooves.Part.BEAT)
        press(feels.first().name); settle()
        assertTrue(s.project!!.patterns.values.any { it.notes.isNotEmpty() })
        press("Add a track"); press("A bass"); shot("${n}7-which-bass"); press(com.eumeter.eustudio.Grooves.offered(s.project!!, com.eumeter.eustudio.Grooves.Part.BASS).first().name)
        shot("${n}8-beat-and-bass")
        press("Add a track"); press("A tune"); shot("${n}9-tune-to-fill")
        // Undo takes the tune away again, Redo brings it back, from the same two places as on every page
        val with = s.project
        press("Undo"); assertEquals(with!!.tracks.size - 1, s.project!!.tracks.size); press("Redo"); assertEquals(with, s.project)
        // every page: nothing beyond the sides, the transport there
        for (page in listOf("Record", "Notes", "Sound", "Mix", "Song")) {
            press(page); assertNothingBeyondTheSides(page)
            for (w in listOf("Undo", "Redo", "Play")) where(w)
            shot("$n$page")
        }
        // "Hear it": pressed on the Sound page it sounds, and the button stops it
        press("Sound"); press("Hear it")
        var waited = 0; while (!s.engine.listening && waited++ < 200) pump(1)
        val buf = FloatArray(8192); s.engine.render(buf, 4096); pump(2)
        assertTrue("heard", buf.any { Math.abs(it) > 0.01f })
        press("Stop"); s.engine.render(buf, 4096); pump(2); assertEquals(null, s.hearing)
        // the tune tapped in, on the pad
        press("Record"); press("Tap"); repeat(4) { press(if (sees("Tap here")) "Tap here, in time" else if (it == 1) "1 tap" else "$it taps") }
        press("Make it a rhythm"); assertTrue(s.patternHere!!.notes.isNotEmpty()); shot("${n}tapped-notes")
        // a block taken off: said with Undo over the page, and pressed it is back
        press("Song"); shot("${n}song-full"); val whole = s.project
        press("Take off"); assertTrue(sees("taken off the song")); shot("${n}taken-off"); press("Undo", 1); assertEquals(whole, s.project)
        // a track removed: asked first, Undo after
        press("Bass"); press("More for Bass"); shot("${n}track-more"); press("Remove track…"); press("Remove"); assertTrue(s.project!!.track("bass") == null); press("Undo"); assertEquals(whole, s.project)
        press("Record"); press("Tap"); shot("${n}record-tap"); press("Microphone"); shot("${n}record-mic")
        press("Share or save"); shot("${n}share"); press("Share the sound"); assertEquals("share", door.asked.last())
        press("Quick settings"); shot("${n}gear"); press("Open settings"); shot("${n}settings"); press("Microphone"); shot("${n}settings-mic")
        Backs.press(); settle(); Backs.press(); settle()
        Backs.press(); settle(); Backs.press(); settle()
        shot("${n}end")
        assertEquals(s.project, ProjectFiles.read(s.folder!!).project)
    }

    /** A made-up song for the pictures, on every page. Drawn only when pictures are asked for (EUSTUDIO_SHOTS). */
    @Test fun picturesOfAMadeUpSong() {
        org.junit.Assume.assumeTrue(System.getenv("EUSTUDIO_SHOTS") != null)
        walk(1f) { s, door ->
            door.micAllowed = true
            com.eumeter.eustudio.madeUpSong(s, door.home)
            settle(); s.line = ""
            shot("phone-1-song")
            press("Add a track"); press("A bass"); shot("phone-2-add-a-bass"); press("Cancel"); assertEquals("Your tune", s.track!!.name)
            press("Notes"); val b = s.patternHere!!; s.choose(setOf(b.notes[2])); shot("phone-4-notes"); s.clearChosen()
            press("Sound"); press("Hear it"); shot("phone-5-hear-it"); s.stopHearing()
            press("Mix"); shot("phone-6-mix")
            s.lastTake = FloatArray(4 * 44100) { (0.2 * Math.sin(it * 0.05)).toFloat() }
            press("Record"); press("Microphone"); shot("phone-3-hummed"); press("Let it go")
            press("Keys"); shot("phone-keys"); s.selectTrack("drums"); shot("phone-pads")
            Backs.press(); Backs.press(); settle()
            s.close(); settle(); shot("phone-shelf")
        }
    }

    /** A phone lying on its side, and the light theme: nothing beyond the sides, the transport still there. */
    @Test fun onItsSideEverythingIsStillThere() {
        for ((wide, tall, n) in listOf(Triple(800, 360, "side"), Triple(360, 330, "low"))) walk(1f, dark = false, tall = tall, wide = wide) { s, door ->
            com.eumeter.eustudio.madeUpSong(s, door.home); settle()
            for (page in listOf("Record", "Notes", "Sound", "Mix", "Song")) { press(page); assertNothingBeyondTheSides(page); for (w in listOf("Undo", "Redo", "Play")) where(w); shot("$n-$page") }
        }
    }
}
