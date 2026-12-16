package com.eumeter.eumusic.core

import com.eumeter.eumusic.core.Player.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayersTest {
    private val spotify = Player("spotify", "Spotify", "Blue", "Joni Mitchell", state = State.PLAYING, position = 10_000, at = 1_000, duration = 60_000)
    private val youtube = Player("youtube", "YouTube", "A talk", state = State.PAUSED, position = 90_000, duration = 600_000)

    @Test fun `starting one pauses the others, and only those that sound`() {
        assertEquals(listOf("spotify"), Gate.toPause(listOf(spotify, youtube), "youtube", true))
        assertEquals(emptyList<String>(), Gate.toPause(listOf(spotify, youtube), "spotify", true))
        assertEquals(listOf("spotify"), Gate.toPause(listOf(spotify.copy(state = State.WAITING), youtube), "youtube", true))
    }

    @Test fun `the gate off pauses nothing`() = assertTrue(Gate.toPause(listOf(spotify, youtube), "youtube", false).isEmpty())

    @Test fun `the place moves while it plays, stands while paused, and stays inside the track`() {
        assertEquals(15_000, spotify.positionAt(6_000))
        assertEquals(60_000, spotify.positionAt(999_000))
        assertEquals(20_000, spotify.copy(speed = 2f).positionAt(6_000))
        assertEquals(90_000, youtube.positionAt(6_000))
    }

    @Test fun `an app that goes away keeps its tile, and one taken off comes back when it plays`() {
        val kept = listOf("spotify" to "Spotify", "pod" to "Podcasts")
        val shown = Shelf.show(kept, listOf(spotify, youtube), emptySet())
        assertEquals(listOf("spotify", "pod", "youtube"), shown.map { it.id })
        assertEquals(State.AWAY, shown[1].state)
        assertEquals(listOf("spotify", "pod"), Shelf.show(kept, listOf(spotify, youtube), setOf("youtube")).map { it.id })
        assertEquals(3, Shelf.show(kept, listOf(spotify, youtube.copy(state = State.PLAYING)), setOf("youtube")).size)
    }

    @Test fun `the shelf is read back as written`() {
        val l = listOf("a.b" to "Spotify", "c" to "Pocket\tCasts")
        assertEquals(listOf("a.b" to "Spotify", "c" to "Pocket Casts"), Shelf.decode(Shelf.encode(l)))
        assertTrue(Shelf.decode(null).isEmpty())
    }

    @Test fun `lengths read as a player shows them`() {
        assertEquals("3:05", clockOf(185_000)); assertEquals("1:02:09", clockOf(3_729_000)); assertEquals("0:00", clockOf(-5))
    }

    @Test fun `one line of what is on`() {
        assertEquals("Blue · Joni Mitchell", spotify.line); assertEquals("A talk", youtube.line)
    }
}
