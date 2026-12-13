package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val CHANNEL = "UCabcdefghijklmnopqrstuv"   // UC + 22

class LinksTest {
    @Test fun `a channel id is UC and twenty-two more`() {
        assertTrue(Links.isChannel(CHANNEL))
        assertFalse(Links.isChannel(null)); assertFalse(Links.isChannel("")); assertFalse(Links.isChannel("UCshort"))
        assertFalse(Links.isChannel("XX" + CHANNEL.drop(2))); assertFalse(Links.isChannel("$CHANNEL&x=1"))
    }

    @Test fun `a video is shared by its watch address, a source's entry by its page or what plays`() {
        assertEquals("https://www.youtube.com/watch?v=abc", Links.of(card("abc")))
        assertEquals("https://example.org/ep1", Links.of(Card("e1", "Episode", fromSource = true, link = "https://example.org/ep1", mediaUrl = "https://example.org/ep1.mp3")))
        assertEquals("https://example.org/ep1.mp3", Links.of(Card("e1", "Episode", fromSource = true, mediaUrl = "https://example.org/ep1.mp3")))
        assertNull(Links.of(Card("e1", "Episode", fromSource = true)))
    }

    @Test fun `a channel's feed and page are written from its id`() {
        assertEquals("https://www.youtube.com/feeds/videos.xml?channel_id=$CHANNEL", Links.channelFeed(CHANNEL))
        assertEquals("https://www.youtube.com/channel/$CHANNEL", Links.channel(CHANNEL))
    }
}

class CardActionsTest {
    @Test fun `a plain card with nothing around it can be shared, copied and hidden`() {
        assertEquals(listOf(CardAction.SHARE, CardAction.COPY_LINK, CardAction.HIDE), CardActions.of(card("a"), CardActions.Around()))
    }

    @Test fun `the queue is offered only when there is one, and never for what is playing`() {
        val queue = CardActions.Around(queueExists = true, playingId = "p")
        assertEquals(listOf(CardAction.PLAY_NEXT, CardAction.ADD_TO_QUEUE), CardActions.of(card("a"), queue).take(2))
        assertFalse(CardAction.PLAY_NEXT in CardActions.of(card("p"), queue))
        assertFalse(CardAction.PLAY_NEXT in CardActions.of(card("a"), CardActions.Around()))
        assertFalse(CardAction.ADD_TO_QUEUE in CardActions.of(Card("e", "Episode", fromSource = true, mediaUrl = "https://example.org/e.mp4"), queue))
    }

    @Test fun `everything at once comes in the order of use`() {
        val full = Card("a", "A", channelId = CHANNEL, link = "https://example.org/a")
        assertEquals(
            listOf(CardAction.PLAY_NEXT, CardAction.ADD_TO_QUEUE, CardAction.PLAY_ON_TV, CardAction.QUEUE_ON_TV, CardAction.SHARE, CardAction.COPY_LINK,
                CardAction.OPEN_CHANNEL, CardAction.OPEN_IN_BROWSER, CardAction.HIDE, CardAction.REMOVE_FROM_WATCHED),
            CardActions.of(full, CardActions.Around(queueExists = true, tvOffers = true, tvPlaying = true, watched = true)))
    }

    @Test fun `the TV's queue needs a TV that plays`() {
        val acts = CardActions.of(card("a"), CardActions.Around(tvOffers = true))
        assertTrue(CardAction.PLAY_ON_TV in acts); assertFalse(CardAction.QUEUE_ON_TV in acts)
    }

    @Test fun `a channel is opened only by a real id, and not from a source's entry`() {
        assertFalse(CardAction.OPEN_CHANNEL in CardActions.of(Card("a", "A", channelId = "nope"), CardActions.Around()))
        assertFalse(CardAction.OPEN_CHANNEL in CardActions.of(Card("a", "A", channelId = CHANNEL, fromSource = true, mediaUrl = "https://example.org/a.mp4"), CardActions.Around()))
    }

    @Test fun `a source's entry with nothing to share is still hidden, and is never removed from watched`() {
        assertEquals(listOf(CardAction.HIDE), CardActions.of(Card("e", "Episode", fromSource = true), CardActions.Around(watched = true)))
    }
}

class FollowTest {
    private val store = FakeStore()
    private val sources = Sources(store)

    @Test fun `following adds the channel's feed as a source of the person's, named after the channel`() {
        val made = Follow.add(sources, CHANNEL, " A Channel ")
        assertNotNull(made)
        assertEquals(listOf(Source(made!!.id, "A Channel", "https://www.youtube.com/feeds/videos.xml?channel_id=$CHANNEL", SourceKind.FEED)), sources.list)
        assertEquals(made, Sources(store).list.single())      // kept
    }

    @Test fun `following twice keeps one source`() {
        val first = Follow.add(sources, CHANNEL, "A Channel")
        assertEquals(first, Follow.add(sources, CHANNEL, "Another name"))
        assertEquals(1, sources.list.size)
    }

    @Test fun `a followed channel is found whatever it was renamed to, and not found once removed`() {
        val made = Follow.add(sources, CHANNEL, "A Channel")!!
        sources.edit(made.id, "Mine", made.address, SourceKind.FEED)
        assertEquals("Mine", Follow.find(sources.list, CHANNEL)!!.name)
        sources.remove(made.id)
        assertNull(Follow.find(sources.list, CHANNEL))
    }

    @Test fun `a feed the person typed in themselves counts as following`() {
        sources.add("Typed", "http://youtube.com/feeds/videos.xml?x=1&channel_id=$CHANNEL", SourceKind.FEED)
        assertNotNull(Follow.find(sources.list, CHANNEL))
        assertNull(Follow.find(sources.list, CHANNEL.dropLast(1) + "X"))
    }

    @Test fun `a channel with no name is named by its id, and what is not a channel is not followed`() {
        assertEquals(CHANNEL, Follow.add(sources, CHANNEL, null)!!.name)
        assertNull(Follow.add(sources, "not-a-channel", "x"))
        assertEquals(1, sources.list.size)
    }

    @Test fun `a page with the same address is not following`() {
        sources.add("Page", Links.channelFeed(CHANNEL), SourceKind.PAGE)
        assertNull(Follow.find(sources.list, CHANNEL))
    }
}

class HiddenTest {
    private val store = FakeStore()

    @Test fun `a hidden video leaves every list and stays hidden next time`() {
        val hidden = Hidden(store)
        hidden.hide(card("b", "Bee"))
        assertEquals(listOf("a", "c"), hidden.visible(listOf(card("a"), card("b"), card("c"))).map { it.videoId })
        val again = Hidden(store)
        assertTrue(again.isHidden("b")); assertEquals("Bee", again.list.single().title)
    }

    @Test fun `nothing hidden hides nothing`() {
        val cards = listOf(card("a"), card("b"))
        assertEquals(cards, Hidden(store).visible(cards))
    }

    @Test fun `shown again one at a time or all at once`() {
        val hidden = Hidden(store)
        hidden.hide(card("a")); hidden.hide(card("b")); hidden.hide(card("c"))
        assertEquals(listOf("c", "b", "a"), hidden.list.map { it.id })     // newest first
        hidden.show("b")
        assertFalse(hidden.isHidden("b")); assertTrue(hidden.isHidden("a"))
        hidden.showAll()
        assertTrue(Hidden(store).list.isEmpty())
    }

    @Test fun `hidden twice is listed once, and the list forgets its oldest past its size`() {
        val hidden = Hidden(store, most = 2)
        hidden.hide(card("a")); hidden.hide(card("a")); hidden.hide(card("b")); hidden.hide(card("c"))
        assertEquals(listOf("c", "b"), hidden.list.map { it.id })
    }

    @Test fun `a title with a tab or a line end in it survives`() {
        Hidden(store).hide(card("a", "One\tTwo\nThree"))
        assertEquals("One\tTwo\nThree", Hidden(store).list.single().title)
    }
}

class PhoneSettingsTest {
    private val store = FakeStore()

    @Test fun `the small window is on and background sound is off until the person says otherwise`() {
        val settings = PhoneSettings(store)
        assertTrue(settings.pictureInPicture); assertFalse(settings.backgroundSound); assertFalse(settings.nextInBackground)
        assertTrue(store.held.isEmpty())           // reading writes nothing
    }

    @Test fun `what is chosen is kept`() {
        PhoneSettings(store).apply { pictureInPicture = false; backgroundSound = true; nextInBackground = true }
        val again = PhoneSettings(store)
        assertFalse(again.pictureInPicture); assertTrue(again.backgroundSound); assertTrue(again.nextInBackground)
        again.backgroundSound = false
        assertFalse(PhoneSettings(store).backgroundSound)
    }

    @Test fun `a damaged value reads as the default`() {
        store.write(PhoneSettings.PIP, "maybe"); store.write(PhoneSettings.BACKGROUND, "")
        assertTrue(PhoneSettings(store).pictureInPicture); assertFalse(PhoneSettings(store).backgroundSound)
    }
}

class AwayTest {
    @Test fun `leaving shrinks a playing video where the phone offers it and the setting is on`() {
        assertTrue(Away.shrinks(playing = true, setting = true, offered = true))
        assertFalse(Away.shrinks(playing = false, setting = true, offered = true))
        assertFalse(Away.shrinks(playing = true, setting = false, offered = true))
        assertFalse(Away.shrinks(playing = true, setting = true, offered = false))
    }

    @Test fun `sound goes on behind only when chosen, only while playing, never after the small window was closed`() {
        assertTrue(Away.keepsSound(playing = true, setting = true, windowClosed = false))
        assertFalse(Away.keepsSound(playing = true, setting = false, windowClosed = false))
        assertFalse(Away.keepsSound(playing = false, setting = true, windowClosed = false))
        assertFalse(Away.keepsSound(playing = true, setting = true, windowClosed = true))
    }

    @Test fun `the end is followed on screen, and behind it only when the person said so`() {
        assertTrue(Away.followsEnd(onScreen = true, soundBehind = false, nextBehind = false))
        assertFalse(Away.followsEnd(onScreen = false, soundBehind = true, nextBehind = false))
        assertTrue(Away.followsEnd(onScreen = false, soundBehind = true, nextBehind = true))
        assertFalse(Away.followsEnd(onScreen = false, soundBehind = false, nextBehind = true))
    }

    @Test fun `the small window takes the picture's shape, inside what Android accepts`() {
        assertEquals(1920 to 1080, Away.shape(1920, 1080))
        assertEquals(1080 to 1920, Away.shape(1080, 1920))
        assertEquals(239 to 100, Away.shape(3000, 1000))
        assertEquals(100 to 239, Away.shape(1000, 3000))
        assertEquals(16 to 9, Away.shape(0, 0))
    }
}

class SettingsSearchTest {
    @Test fun `nothing typed shows everything`() { assertTrue(SettingsSearch.matches("  ", "Quality")) }

    @Test fun `every word typed must be somewhere in the row, whatever the case`() {
        assertTrue(SettingsSearch.matches("BACK sound", "Keep playing in the background", "Sound goes on with the screen off"))
        assertFalse(SettingsSearch.matches("back picture", "Keep playing in the background", "Sound goes on"))
        assertTrue(SettingsSearch.matches("sponsor", "Skip marked parts", null, "SponsorBlock"))
    }
}

class QueueTest {
    private val trail = Trail()

    @Test fun `play next goes right after what plays, add to queue after what was queued`() {
        trail.opened(card("a"))
        trail.addToQueue(card("q1")); trail.addToQueue(card("q2")); trail.playNext(card("n"))
        assertEquals(listOf("n", "q1", "q2"), trail.queue.map { it.videoId })
        assertEquals("n", trail.next()!!.videoId)
    }

    @Test fun `what plays is not queued, and a video is queued once`() {
        trail.opened(card("a"))
        trail.playNext(card("a")); trail.addToQueue(card("b")); trail.addToQueue(card("c")); trail.addToQueue(card("b"))
        assertEquals(listOf("c", "b"), trail.queue.map { it.videoId })
    }

    @Test fun `the queue stays when something else is opened, and plays after it`() {
        trail.opened(card("a")); trail.addToQueue(card("q"))
        trail.opened(card("x"))
        assertEquals("x", trail.current!!.videoId)
        assertEquals("q", trail.next()!!.videoId)
        assertEquals("a", trail.previous()!!.videoId)
    }

    @Test fun `what lay ahead from going back is dropped by something new, the queue is not`() {
        trail.opened(card("a")); trail.opened(card("b")); trail.opened(card("c"))
        trail.opened(card("a"), fromTrail = true)          // back twice: b and c lie ahead
        trail.addToQueue(card("q"))
        trail.opened(card("x"))
        assertEquals(listOf("q"), trail.queue.map { it.videoId })
        assertEquals("q", trail.next()!!.videoId)
    }

    @Test fun `a queued video that is reached is no longer queued`() {
        trail.opened(card("a")); trail.addToQueue(card("q")); trail.addToQueue(card("r"))
        trail.opened(trail.next()!!, fromTrail = true)
        assertEquals("q", trail.current!!.videoId)
        assertEquals(listOf("r"), trail.queue.map { it.videoId })
        assertEquals("a", trail.previous()!!.videoId)
    }

    @Test fun `opening a queued video from a list takes it out of the queue`() {
        trail.opened(card("a")); trail.addToQueue(card("q")); trail.addToQueue(card("r"))
        trail.opened(card("r"))
        assertEquals("r", trail.current!!.videoId)
        assertEquals(listOf("q"), trail.queue.map { it.videoId })
    }

    @Test fun `queueing something played before moves it ahead`() {
        trail.opened(card("a")); trail.opened(card("b"))
        trail.playNext(card("a"))
        assertEquals("b", trail.current!!.videoId)
        assertNull(trail.previous())
        assertEquals("a", trail.next()!!.videoId)
    }

    @Test fun `clearing the queue keeps what was played`() {
        trail.opened(card("a")); trail.opened(card("b")); trail.addToQueue(card("q"))
        trail.clearQueue()
        assertTrue(trail.queue.isEmpty()); assertNull(trail.next())
        assertEquals("b", trail.current!!.videoId); assertEquals("a", trail.previous()!!.videoId)
    }
}

class FinishedTest {
    @Test fun `watched to the end is finished, a place partway is not`() {
        assertTrue(Resume.finished(Kept(600_000, 600_000)))
        assertTrue(Resume.finished(Kept(598_000, 600_000)))
        assertFalse(Resume.finished(Kept(300_000, 600_000)))
        assertFalse(Resume.finished(Kept(0, 0)))
    }
}

class ChannelShelvesTest {
    @Test fun `a channel's shelves load by the rules of a section's, and an answer for the section left is dropped`() {
        val data = FakeData()
        var state: HomeState = HomeState.Loading
        val model = HomeModel(data) { state = it }
        model.open(Section.HOME)
        model.openChannel(CHANNEL)
        assertEquals(listOf("section:HOME", "channel:$CHANNEL"), data.asks.map { it.what })
        assertTrue(data.asks[0].cancelled)
        data.asks[0].onBatch(listOf(shelf("Old", "x")))
        assertEquals(HomeState.Loading, state)
        data.asks[1].onBatch(listOf(shelf("Uploads", "a", "b")))
        data.asks[1].onDone()
        assertEquals(listOf("a", "b"), (state as HomeState.Shown).shelves.single().cards.map { it.videoId })
        model.refresh()
        assertEquals("channel:$CHANNEL", data.asks.last().what)
    }
}
