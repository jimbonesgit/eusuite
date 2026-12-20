package com.eumeter.eumusic.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeptTest {
    @Test fun `a Spotify share is a playlist, without who shared it`() {
        val f = Links.of("Morning https://open.spotify.com/intl-de/playlist/37i9dQZF1DX?si=abc123&pi=x")!!
        assertEquals("https://open.spotify.com/playlist/37i9dQZF1DX", f.link)
        assertEquals("spotify:playlist:37i9dQZF1DX", f.uri)
        assertEquals(Links.Kind.PLAYLIST, f.kind)
        assertEquals(f.link, Links.of("spotify:playlist:37i9dQZF1DX")!!.link)
        assertEquals(Links.Kind.ALBUM, Links.of("https://open.spotify.com/album/1")!!.kind)
    }

    @Test fun `YouTube's lists, albums and videos`() {
        assertEquals(Links.Kind.PLAYLIST, Links.of("https://youtube.com/playlist?list=PLabc&si=x")!!.kind)
        assertEquals(Links.Kind.ALBUM, Links.of("https://music.youtube.com/playlist?list=OLAK5uy_x")!!.kind)
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk", Links.of("https://youtu.be/abcdefghijk?si=1")!!.link)
        assertEquals(Links.Kind.VIDEO, Links.of("https://www.youtube.com/watch?v=abcdefghijk&list=PLx")!!.kind)
    }

    @Test fun `any other link is kept as it is, and words alone are none`() {
        assertEquals("https://example.org/pod/7", Links.of("https://example.org/pod/7.")!!.link)
        assertNull(Links.of("just words"))
        // an address that only looks like one of theirs
        assertEquals(Links.Service.OTHER, Links.of("https://youtube.com.example.org/playlist?list=PLx")!!.service)
    }

    @Test fun `a name from the words around the link`() {
        assertEquals("Morning", Links.nameIn("Morning https://open.spotify.com/playlist/1", null))
        assertEquals("", Links.nameIn("https://open.spotify.com/playlist/1", " "))
        assertEquals("A list", Links.nameIn("https://x.org", "A list"))
    }

    @Test fun `kept things are read back as written`() {
        val l = listOf(Kept("https://open.spotify.com/playlist/1", "Morning\tslow", "com.spotify.music"), Kept("https://x.org/a", "", ""))
        assertEquals(listOf("Morning slow", ""), Kept.decode(Kept.encode(l)).map { it.name })
        assertEquals(l.map { it.link }, Kept.decode(Kept.encode(l)).map { it.link })
    }
}
