package com.eumeter.euview

import com.eumeter.ui.files.FolderRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderRulesTest {

    @Test fun namesSortAsPeopleNumberThem() {
        val names = listOf("Episode 10.mkv", "episode 2.mkv", "Episode 1.mkv", "Intro.mp4", "Episode 02 extra.mkv")
        assertEquals(
            listOf("Episode 1.mkv", "Episode 02 extra.mkv", "episode 2.mkv", "Episode 10.mkv", "Intro.mp4"),
            names.sortedWith(FolderRules.natural),
        )
        // an album's tracks: 1, 2, … 10, 11 — not 1, 10, 11, 2
        assertEquals(listOf("1.mp3", "2.mp3", "10.mp3", "11.mp3"), listOf("10.mp3", "2.mp3", "11.mp3", "1.mp3").sortedWith(FolderRules.natural))
        // numbers longer than any Long still compare
        assertTrue(FolderRules.compareNatural("a99999999999999999999999", "a100000000000000000000000") < 0)
        // the same name is the same; names differing only in capitals still have one fixed order
        assertEquals(0, FolderRules.compareNatural("a.mp3", "a.mp3"))
        assertTrue(FolderRules.compareNatural("A.mp3", "a.mp3") != 0)
        assertTrue(FolderRules.compareNatural("a", "ab") < 0)
    }

    @Test fun aFolderDoesNotGoRound() {
        assertEquals(1, FolderRules.step(3, 0, forward = true))
        assertEquals(1, FolderRules.step(3, 2, forward = false))
        assertNull(FolderRules.step(3, 2, forward = true))
        assertNull(FolderRules.step(3, 0, forward = false))
        // the open file isn't in the list (it was deleted, the list is stale): nowhere to go
        assertNull(FolderRules.step(3, -1, forward = true))
        assertNull(FolderRules.step(0, 0, forward = true))
        assertNull(FolderRules.step(1, 0, forward = true))
    }

    @Test fun subtitlesBesideAVideo() {
        val names = listOf("Film.mkv", "film.srt", "Film.en.srt", "Film.pt-BR.vtt", "Film.forced.ass", "Film 2.srt", "Filmography.srt", "Film.txt", "Other.srt")
        val found = FolderRules.subtitlesFor("Film.mkv", names)
        assertEquals(listOf("film.srt", "Film.forced.ass", "Film.en.srt", "Film.pt-BR.vtt"), found.map { it.name })
        assertEquals(listOf(null, null, "en", "pt-BR"), found.map { it.language })
        assertEquals(listOf("application/x-subrip", "text/x-ssa", "application/x-subrip", "text/vtt"), found.map { it.mime })
        // nothing beside it; a name with no ending
        assertTrue(FolderRules.subtitlesFor("Clip.mp4", names).isEmpty())
        assertEquals(listOf("Clip.srt"), FolderRules.subtitlesFor("Clip", listOf("Clip.srt")).map { it.name })
        assertTrue(FolderRules.subtitlesFor(".mkv", listOf(".srt")).isEmpty())
    }
}
