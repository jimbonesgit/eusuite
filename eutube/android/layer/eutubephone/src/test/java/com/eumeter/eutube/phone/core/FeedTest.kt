package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every feed here was written by hand for the test; none was fetched from anywhere. */
class FeedTest {
    private val podcast = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE rss [ <!ENTITY note "ignored"> ]>
        <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd" xmlns:atom="http://www.w3.org/2005/Atom">
          <channel>
            <title>Field &amp; Stream Notes</title>
            <link>https://pod.example/</link>
            <atom:link href="https://pod.example/feed.xml" rel="self" type="application/rss+xml"/>
            <itunes:author>A. Maker</itunes:author>
            <itunes:image href="https://pod.example/cover.jpg"/>
            <item>
              <title>Episode 2: <![CDATA[Rivers & <b>reeds</b>]]></title>
              <link>https://pod.example/ep/2</link>
              <guid isPermaLink="false">ep-2</guid>
              <pubDate>Tue, 01 Dec 2026 10:00:00 +0000</pubDate>
              <itunes:duration>1:02:03</itunes:duration>
              <description><![CDATA[<p>First paragraph.</p><p>Second &amp; last.<br/>New line.</p>]]></description>
              <enclosure url="https://media.pod.example/ep2.mp3?token=a&amp;b=1" length="1234" type="audio/mpeg"/>
            </item>
            <item>
              <title>Episode 1</title>
              <link>/ep/1</link>
              <pubDate>Mon, 3 Nov 2026 08:00:00 GMT</pubDate>
              <itunes:duration>754</itunes:duration>
              <itunes:image href="/art/ep1.jpg"/>
              <enclosure url="/media/ep1.m4a" type="audio/x-m4a"/>
            </item>
            <item>
              <title>Show notes only</title>
              <link>https://pod.example/notes</link>
            </item>
          </channel>
        </rss>
    """.trimIndent()

    private val peertube = """
        <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/" xmlns:dc="http://purl.org/dc/elements/1.1/">
          <channel>
            <title>A channel</title>
            <item>
              <title>A film</title>
              <link>https://tube.example/w/abc</link>
              <guid>https://tube.example/w/abc</guid>
              <dc:creator>someone</dc:creator>
              <enclosure url="https://tube.example/files/abc-1080.torrent" type="application/x-bittorrent" length="5"/>
              <media:group>
                <media:content url="https://tube.example/files/abc-2160.mp4" type="video/mp4" height="2160" duration="95"/>
                <media:content url="https://tube.example/files/abc-720.mp4" type="video/mp4" height="720" duration="95"/>
                <media:content url="https://tube.example/files/abc-1080.mp4" type="video/mp4" height="1080" duration="95"/>
                <media:content url="https://tube.example/files/abc-1080.torrent" type="application/x-bittorrent" height="1080"/>
              </media:group>
              <media:thumbnail url="https://tube.example/thumb/abc.jpg" width="560" height="315"/>
            </item>
          </channel>
        </rss>
    """.trimIndent()

    private val atom = """
        <?xml version="1.0" encoding="utf-8"?>
        <feed xmlns="http://www.w3.org/2005/Atom">
          <title>Site videos</title>
          <author><name>The site</name></author>
          <entry>
            <title type="html">Talk &amp;amp; demo</title>
            <id>urn:uuid:1</id>
            <link rel="alternate" type="text/html" href="talks/1"/>
            <link rel="enclosure" type="video/webm" href="files/talk1.webm"/>
            <published>2026-12-02T09:30:00Z</published>
            <summary>Short words.</summary>
          </entry>
          <entry>
            <title>Words only</title>
            <id>urn:uuid:2</id>
            <link href="https://site.example/posts/2"/>
            <updated>2026-11-30T00:00:00+01:00</updated>
          </entry>
        </feed>
    """.trimIndent()

    private val youtube = """
        <feed xmlns:yt="http://www.youtube.com/xml/schemas/2015" xmlns:media="http://search.yahoo.com/mrss/" xmlns="http://www.w3.org/2005/Atom">
          <title>Some creator</title>
          <author><name>Some creator</name></author>
          <entry>
            <id>yt:video:AAAAAAAAAAA</id>
            <yt:videoId>AAAAAAAAAAA</yt:videoId>
            <title>An upload</title>
            <link rel="alternate" href="https://www.youtube.com/watch?v=AAAAAAAAAAA"/>
            <published>2026-12-03T12:00:00+00:00</published>
            <media:group>
              <media:title>An upload</media:title>
              <media:content url="https://www.youtube.com/v/AAAAAAAAAAA?version=3" type="application/x-shockwave-flash" width="640" height="390"/>
              <media:thumbnail url="https://i.example/vi/AAAAAAAAAAA/hq.jpg" width="480" height="360"/>
              <media:description>About the upload.</media:description>
            </media:group>
          </entry>
        </feed>
    """.trimIndent()

    private val source = Source("s1", "Mine", "https://pod.example/feed.xml", SourceKind.FEED)

    // ── RSS ──

    @Test fun aPodcastIsRead() {
        val feed = Feeds.parse(podcast, "https://pod.example/feed.xml")!!
        assertEquals("Field & Stream Notes", feed.title)
        assertEquals(3, feed.items.size)
        val two = feed.items[0]
        assertEquals("ep-2", two.id)
        assertEquals("Episode 2: Rivers & reeds", two.title)
        assertEquals("https://pod.example/ep/2", two.link)
        assertEquals("https://media.pod.example/ep2.mp3?token=a&b=1", two.mediaUrl)
        assertTrue(two.audioOnly)
        assertEquals(3723L, two.durationSeconds)
        assertEquals("2026-12-01", two.day)
        assertEquals("A. Maker", two.author)
        assertEquals("https://pod.example/cover.jpg", two.thumbnail)
        assertEquals("First paragraph.\nSecond & last.\nNew line.", two.description)
    }

    @Test fun relativeAddressesAreCompletedAgainstTheFeeds() {
        val one = Feeds.parse(podcast, "https://pod.example/feed.xml")!!.items[1]
        assertEquals("https://pod.example/ep/1", one.link)
        assertEquals("https://pod.example/media/ep1.m4a", one.mediaUrl)
        assertEquals("https://pod.example/art/ep1.jpg", one.thumbnail)
        assertEquals(754L, one.durationSeconds)
        assertEquals("2026-11-03", one.day)
        assertEquals("https://pod.example/ep/1", one.id)       // no guid: the link is its identity
    }

    @Test fun anEntryWithoutMediaKeepsItsPage() {
        val notes = Feeds.parse(podcast, "https://pod.example/feed.xml")!!.items[2]
        assertNull(notes.mediaUrl)
        assertEquals("https://pod.example/notes", notes.link)
    }

    @Test fun ofSeveralSizesTheLargestUpTo1080IsPlayedAndTorrentsNever() {
        val film = Feeds.parse(peertube)!!.items.single()
        assertEquals("https://tube.example/files/abc-1080.mp4", film.mediaUrl)
        assertFalse(film.audioOnly)
        assertEquals(95L, film.durationSeconds)
        assertEquals("someone", film.author)
        assertEquals("https://tube.example/thumb/abc.jpg", film.thumbnail)
    }

    @Test fun onlyLargerSizesGivesTheSmallestOfThem() {
        val text = peertube.replace("abc-720.mp4\" type=\"video/mp4\" height=\"720\"", "abc-1440.mp4\" type=\"video/mp4\" height=\"1440\"").replace("height=\"1080\" duration", "height=\"4320\" duration")
        assertEquals("https://tube.example/files/abc-1440.mp4", Feeds.parse(text)!!.items.single().mediaUrl)
    }

    @Test fun aTorrentAloneIsNotMedia() {
        val text = """<rss><channel><item><title>t</title><link>https://x.example/1</link><enclosure url="https://x.example/a.torrent" type="application/x-bittorrent"/></item></channel></rss>"""
        assertNull(Feeds.parse(text)!!.items.single().mediaUrl)
    }

    @Test fun withoutAStatedTypeTheEndingDecides() {
        fun media(url: String) = Feeds.parse("""<rss><channel><item><title>t</title><enclosure url="$url"/></item></channel></rss>""")!!.items.single()
        assertEquals("https://x.example/a.MP4?x=1", media("https://x.example/a.MP4?x=1").mediaUrl)
        assertEquals("https://x.example/live/index.m3u8", media("https://x.example/live/index.m3u8").mediaUrl)
        assertTrue(media("https://x.example/a.opus").audioOnly)
        assertNull(media("https://x.example/page.html").mediaUrl)
        assertNull(media("https://x.example/noending").mediaUrl)
        assertNull(media("magnet:?xt=urn:btih:abc").mediaUrl)
    }

    @Test fun rss1ItemsBesideTheChannelAreRead() {
        val text = """<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns="http://purl.org/rss/1.0/" xmlns:dc="http://purl.org/dc/elements/1.1/">
            <channel><title>Old</title></channel>
            <item><title>One</title><link>https://old.example/1</link><dc:date>2026-10-05T01:02:03Z</dc:date></item></rdf:RDF>"""
        val feed = Feeds.parse(text)!!
        assertEquals("Old", feed.title)
        assertEquals("2026-10-05", feed.items.single().day)
    }

    // ── Atom ──

    @Test fun anAtomFeedIsRead() {
        val feed = Feeds.parse(atom, "https://site.example/videos/feed.atom")!!
        assertEquals("Site videos", feed.title)
        val talk = feed.items[0]
        assertEquals("urn:uuid:1", talk.id)
        assertEquals("Talk & demo", talk.title)
        assertEquals("https://site.example/videos/talks/1", talk.link)
        assertEquals("https://site.example/videos/files/talk1.webm", talk.mediaUrl)
        assertEquals("2026-12-02", talk.day)
        assertEquals("The site", talk.author)
        assertEquals("Short words.", talk.description)
        val words = feed.items[1]
        assertNull(words.mediaUrl)
        assertEquals("https://site.example/posts/2", words.link)
        assertEquals("2026-11-30", words.day)
    }

    @Test fun youTubesOwnFeedGivesYouTubeVideos() {
        val upload = Feeds.parse(youtube)!!.items.single()
        assertEquals("AAAAAAAAAAA", upload.youtubeId)
        assertNull(upload.mediaUrl)                           // Flash is not media
        assertEquals("https://i.example/vi/AAAAAAAAAAA/hq.jpg", upload.thumbnail)
        assertEquals("About the upload.", upload.description)
    }

    // ── what is not a feed ──

    @Test fun otherDocumentsAreNotFeeds() {
        assertNull(Feeds.parse("<html><head><title>x</title></head><body>hello</body></html>"))
        assertNull(Feeds.parse(""))
        assertNull(Feeds.parse("just words"))
        assertNull(Feeds.parse("{\"items\":[]}"))
        assertNull(Feeds.parse("<rss></rss>"))
    }

    @Test fun aBrokenFeedGivesWhatCanBeRead() {
        val text = """<rss><channel><title>Cut</title>
            <item><title>Whole</title><link>https://x.example/1</link></item>
            <item><title>Odd &unknown; & bare <b>tag</title><link>https://x.example/2</link></item>
            <item><title>Cut off</title><link>https://x.example/3"""
        val feed = Feeds.parse(text)!!
        assertEquals(listOf("https://x.example/1", "https://x.example/2", "https://x.example/3"), feed.items.map { it.link })
        assertEquals("Odd &unknown; & bare tag", feed.items[1].title)
    }

    @Test fun nothingADocumentNamesIsFetchedOrExpanded() {
        val text = """<?xml version="1.0"?><!DOCTYPE rss [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <rss><channel><title>&xxe;</title><item><title>a</title><link>https://x.example/1</link></item></channel></rss>"""
        assertEquals("&xxe;", Feeds.parse(text)!!.title)
    }

    // ── small rules ──

    @Test fun clocksAreSeconds() {
        assertEquals(3723L, Feeds.clockSeconds("1:02:03"))
        assertEquals(3723L, Feeds.clockSeconds("62:03"))
        assertEquals(754L, Feeds.clockSeconds(" 754 "))
        assertNull(Feeds.clockSeconds("soon"))
        assertNull(Feeds.clockSeconds("0"))
        assertNull(Feeds.clockSeconds(null))
    }

    @Test fun daysAreReadFromBothWaysOfWritingADate() {
        assertEquals("2026-12-01", Feeds.day("Tue, 01 Dec 2026 10:00:00 +0000"))
        assertEquals("2026-09-07", Feeds.day("7 September 2026"))
        assertEquals("2026-12-01", Feeds.day("2026-12-01T10:00:00Z"))
        assertNull(Feeds.day("yesterday"))
        assertNull(Feeds.day(null))
    }

    @Test fun htmlBecomesPlainText() {
        assertEquals("One\nTwo & three", Feeds.plain("<p>One</p><p>Two &amp; <i>three</i></p>"))
        assertEquals("a < b", Feeds.plain("a &lt; b"))
        assertEquals("", Feeds.plain(""))
    }

    @Test fun aPagesFeedIsFound() {
        val html = """<html><head>
            <link rel="stylesheet" href="/s.css">
            <link rel="alternate" type="text/html" hreflang="fr" href="/fr">
            <LINK type='application/atom+xml' rel='alternate feed' title="Videos" href='/videos.atom?a=1&amp;b=2'>
            <link rel="alternate" type="application/rss+xml" href="https://other.example/rss">
            </head><body></body></html>"""
        assertEquals("https://site.example/videos.atom?a=1&b=2", Feeds.discover(html, "https://site.example/watch/"))
        assertNull(Feeds.discover("<html><head><link rel=\"stylesheet\" href=\"/s.css\"></head></html>", "https://site.example/"))
    }

    @Test fun bytesAreReadInTheCharsetTheDocumentNames() {
        val latin = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><rss><channel><title>Café</title></channel></rss>".toByteArray(Charsets.ISO_8859_1)
        assertEquals("Café", Feeds.parse(Feeds.text(latin, "application/xml; charset=utf-8"))!!.title)
        val utf = "<rss><channel><title>Café</title></channel></rss>".toByteArray(Charsets.UTF_8)
        assertEquals("Café", Feeds.parse(Feeds.text(utf, null))!!.title)
        assertEquals("Café", Feeds.parse(Feeds.text(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + utf, "text/xml; charset=ISO-8859-1"))!!.title)
        val header = "<rss><channel><title>Café</title></channel></rss>".toByteArray(Charsets.ISO_8859_1)
        assertEquals("Café", Feeds.parse(Feeds.text(header, "text/xml; charset=\"ISO-8859-1\""))!!.title)
    }

    // ── cards ──

    @Test fun entriesBecomeTheCardsEverythingElseDraws() {
        val cards = Feeds.cards(Feeds.parse(podcast, source.address)!!, source)
        assertEquals(3, cards.size)
        val two = cards[0]
        assertEquals("src:s1:ep-2", two.videoId)
        assertTrue(two.fromSource)
        assertEquals("https://media.pod.example/ep2.mp3?token=a&b=1", two.mediaUrl)
        assertEquals("A. Maker · 2026-12-01", two.subtitle)
        assertEquals("1:02:03", two.badge)
        assertEquals("https://pod.example/ep/2", two.link)
        assertNull(cards[2].mediaUrl)
        assertFalse(RemoteModel.canSend(two))
    }

    @Test fun aYouTubeFeedsCardsAreYouTubeCards() {
        val card = Feeds.cards(Feeds.parse(youtube)!!, source).single()
        assertEquals("AAAAAAAAAAA", card.videoId)
        assertFalse(card.fromSource)
        assertNull(card.mediaUrl)
        assertTrue(RemoteModel.canSend(card))
        assertEquals("Some creator · 2026-12-03", card.subtitle)
    }

    @Test fun anEntrySentTwiceIsOneCard() {
        val text = """<rss><channel><item><guid>a</guid><title>A</title></item><item><guid>a</guid><title>A again</title></item><item><guid>b</guid><title>B</title></item></channel></rss>"""
        assertEquals(listOf("A", "B"), Feeds.cards(Feeds.parse(text)!!, source).map { it.title })
    }

    // ── the reader underneath ──

    @Test fun xmlAttributesAndEntitiesAreRead() {
        val node = Xml.parse("""<a one="1" two='2 &amp; "3"' three=4><b/>text &#233;&#xE9; <!-- gone --><c>in</c></a>""")!!
        assertEquals("1", node.attr("one"))
        assertEquals("2 & \"3\"", node.attr("two"))
        assertEquals("4", node.attr("three"))
        assertEquals(listOf("b", "c"), node.children.map { it.name })
        assertEquals("text éé", node.text)
        assertEquals("in", node.child("c")!!.text)
        assertNotNull(Xml.parse("<a><b></a>"))
        assertNull(Xml.parse("no tags at all"))
    }
}

class FeedMediumTest {
    private fun media(attrs: String) = Feeds.parse("""<rss xmlns:media="http://search.yahoo.com/mrss/"><channel><item><title>t</title><media:content $attrs/></item></channel></rss>""")!!.items.single()

    @org.junit.Test fun mediaRssSayingWhatItIsDecidesWhenTheAddressDoesNot() {
        org.junit.Assert.assertEquals("https://x.example/stream/42", media("""url="https://x.example/stream/42" medium="video"""").mediaUrl)
        org.junit.Assert.assertTrue(media("""url="https://x.example/listen/42" medium="audio"""").audioOnly)
        org.junit.Assert.assertNull(media("""url="https://x.example/watch.html" medium="video"""").mediaUrl)
        org.junit.Assert.assertNull(media("""url="https://x.example/cover.jpg" medium="image"""").mediaUrl)
    }

    @org.junit.Test fun markupInsideATitleIsRead() {
        val item = Feeds.parse("<rss><channel><item><title>Part <i>two</i> of <b>three</b></title><description><p>One</p><p>Two</p></description></item></channel></rss>")!!.items.single()
        org.junit.Assert.assertEquals("Part two of three", item.title)
        org.junit.Assert.assertEquals("OneTwo", item.description)
    }
}
