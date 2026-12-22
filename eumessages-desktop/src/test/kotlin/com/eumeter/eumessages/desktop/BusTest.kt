package com.eumeter.eumessages.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BusTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun note(app: String, title: String, body: String, exe: String, cookie: Long = 1) = Note(app, title, body, ":1.5", cookie, exe = exe)
    private val signal = "/opt/Signal/signal-desktop"
    private val eubrowser = "/home/x/.local/share/eubrowser/firefox/firefox"

    /** A muted conversation still counts what comes in (its own grey figure) and is out of every total (2026-12-13). */
    @Test fun mutedCountsItsOwnAndIsOutOfTheTotals() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        bus.take(note("Signal", "Ada", "one", signal))
        val ada = store.conversations(null, "", false, false).single().conv
        store.markRead(ada.id); store.setNotify(ada.id, 1)
        bus.take(note("Signal", "Ada", "two", signal, 2))
        bus.take(note("Signal", "Ada", "three", signal, 3))
        bus.take(note("Signal", "Bo", "hi", signal, 4))
        val now = store.conversations(null, "", false, false).associate { it.conv.title to it.conv.unread }
        assertEquals(mapOf("Ada" to 2, "Bo" to 1), now)
        assertEquals(1, store.unreadCount())
        assertEquals(listOf(Sources.SIGNAL), store.unreadSources())
        // unmuted again, it is news like any other
        store.setNotify(ada.id, 0)
        assertEquals(2, store.unreadCount())
    }

    @Test fun signalDirectAndGroup() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        bus.take(note("Signal", "Ada", "see you at 7", signal))
        bus.take(note("Signal", "Ada", "bring the &lt;key&gt; &amp; the map", signal, 2))
        bus.take(note("Signal", "Bo in Family", "who is cooking?", signal, 3))
        bus.take(note("Signal", "Cy in Family", "me", signal, 4))
        val hits = store.conversations(null, "", false, false)
        assertEquals(listOf("Family", "Ada"), hits.map { it.conv.title })
        val family = hits[0].conv; val ada = hits[1].conv
        assertTrue(family.group); assertFalse(ada.group)
        assertEquals(Sources.SIGNAL, ada.pkg)
        assertEquals(listOf("Bo", "Cy"), store.messages(family.id).map { it.sender })
        assertEquals("bring the <key> & the map", store.messages(ada.id).last().text)
        assertEquals(2, ada.unread)
        assertEquals(signal, store.exeOf(Sources.SIGNAL))
    }

    @Test fun markAllReadUndoesToEachCount() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        bus.take(note("Signal", "Ada", "one", signal))
        bus.take(note("Signal", "Ada", "two", signal, 2))
        bus.take(note("Signal", "Bo", "hi", signal, 3))
        val before = store.conversations(null, "", false, false).associate { it.conv.title to it.conv.unread }
        assertEquals(mapOf("Ada" to 2, "Bo" to 1), before)
        val done = DeskHeldRead.markAllRead(store, null, null, null, store.conversations(null, "", false, false).map { it.conv }, emptyList())
        assertEquals(2, done.batch.counts.size)
        assertEquals(0, store.unreadCount())
        // held, written down: a restart would find it
        assertEquals(listOf(done.batch.id), DeskHeldRead.of(Store(store.home)).all().map { it.id })
        DeskHeldRead.undo(store, done.batch)
        assertEquals(before, store.conversations(null, "", false, false).associate { it.conv.title to it.conv.unread })
        assertEquals(listOf(Sources.SIGNAL, Sources.SIGNAL), store.unreadSources())
        // taken back: nothing is left to send
        assertTrue(DeskHeldRead.of(store).all().isEmpty())
    }

    @Test fun aHeldReadKeepsThePhonesOldCountOut() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        bus.take(note("Signal", "Ada", "one", signal))
        val ada = store.conversations(null, "", false, false).single().conv
        DeskHeldRead.resume(store, null, null, null)
        DeskHeldRead.markAllRead(store, null, null, null, listOf(ada), emptyList())
        // the phone, not told yet, still says 1: the held read stands
        store.setUnread(setOf(ada.pkg), mapOf((ada.pkg to ada.key) to 1))
        assertEquals(0, store.conv(ada.id)!!.unread)
    }

    @Test fun aSentBatchIsGoneAndUndoAfterwardsSendsNothing() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        bus.take(note("Signal", "Ada", "one", signal))
        val ada = store.conversations(null, "", false, false).single().conv
        val done = DeskHeldRead.markAllRead(store, null, null, null, listOf(ada), emptyList())
        DeskHeldRead.send(store, null, null, null, done.batch.id)
        assertTrue(DeskHeldRead.of(store).all().isEmpty())
    }

    @Test fun signalWithholdingContentIsNotedNotKept() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        bus.take(note("Signal", "Signal", "New message", signal))
        assertTrue(store.conversations(null, "", false, false).isEmpty())
        assertTrue(store.sources().single().hiddenAt > 0)
    }

    @Test fun chromeNamesItsSite() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        bus.take(note("Google Chrome", "Dee", "web.whatsapp.com\n\nrunning late", "/opt/google/chrome/chrome"))
        bus.take(note("Google Chrome", "Dee", "<a href=\"https://web.whatsapp.com/\">web.whatsapp.com</a>\n\nfive minutes", "/opt/google/chrome/chrome", 2))
        val c = store.conversations(null, "", false, false).single().conv
        assertEquals(Sources.WHATSAPP, c.pkg)
        assertEquals(listOf("running late", "five minutes"), store.messages(c.id).map { it.text })
    }

    @Test fun aBrowserThatNamesNoSiteWaitsToBeTold() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        bus.take(note("Firefox", "Eve", "hello", eubrowser))
        assertTrue(store.conversations(null, "", false, false).isEmpty())
        assertEquals("b:eubrowser", store.pref("heard"))
        store.setPref("browser.eubrowser", Sources.WHATSAPP)
        bus.take(note("Firefox", "Eve", "hello again", eubrowser, 2))
        val c = store.conversations(null, "", false, false).single().conv
        assertEquals(Sources.WHATSAPP, c.pkg); assertEquals("hello again", c.lastText)
        // the person says it is a group: "Name: words" is then a sender and their words
        store.setGroup(c.id, true)
        bus.take(note("Firefox", "Eve", "Finn: on my way", eubrowser, 3))
        assertEquals("Finn", store.messages(c.id).last().sender); assertEquals("on my way", store.messages(c.id).last().text)
    }

    @Test fun otherProgramsAreOnlyNamedUntilSwitchedOn() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        bus.take(note("Software Updater", "Updates", "12 updates", "/usr/bin/update-notifier"))
        assertTrue(store.conversations(null, "", false, false).isEmpty())
        assertEquals("p:Software Updater", store.pref("heard"))
        assertTrue(store.sources().isEmpty())
    }

    @Test fun aLineFromTheMonitor() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        store.setPref("on.desktop:eumessages-probe", "1")
        bus.line("""{"type":"method_call","endian":"l","flags":0,"version":1,"cookie":3,"sender":":1.8039","destination":"org.freedesktop.Notifications","path":"/org/freedesktop/Notifications","interface":"org.freedesktop.Notifications","member":"Notify","payload":{"type":"susssasa{sv}i","data":["eumessages-probe",0,"","Probe Person","hello from the probe\nsecond \"line\"",["default","Activate"],{"desktop-entry":{"type":"s","data":"probe"},"urgency":{"type":"y","data":1}},1500]}}""")
        // the desktop's own copy of the same notification is not a second message
        bus.line("""{"type":"method_call","cookie":6297,"sender":":1.45","destination":":1.40","interface":"org.freedesktop.Notifications","member":"Notify","payload":{"type":"susssasa{sv}i","data":["eumessages-probe",0,"","Probe Person","hello from the probe\nsecond \"line\"",["default","Activate"],{"x-shell-sender-pid":{"type":"u","data":1552333},"x-shell-sender":{"type":"s","data":":1.8039"}},1500]}}""")
        val c = store.conversations(null, "", false, false).single().conv
        assertEquals("Probe Person", c.title)
        assertEquals(1, store.messages(c.id).size)
        assertEquals("hello from the probe\nsecond \"line\"", store.messages(c.id).single().text)
    }

    private fun notify(cookie: Long, title: String, body: String) =
        """{"type":"method_call","cookie":$cookie,"sender":":1.8039","destination":"org.freedesktop.Notifications","interface":"org.freedesktop.Notifications","member":"Notify","payload":{"type":"susssasa{sv}i","data":["eumessages-probe",0,"","$title","$body",[],{},-1]}}"""
    private fun answer(cookie: Long, id: Long) =
        """{"type":"method_return","cookie":9$cookie,"reply_cookie":$cookie,"sender":":1.40","destination":":1.8039","payload":{"type":"u","data":[$id]}}"""
    private fun closedSignal(id: Long, reason: Int) =
        """{"type":"signal","sender":":1.40","destination":":1.8039","interface":"org.freedesktop.Notifications","member":"NotificationClosed","payload":{"type":"uu","data":[$id,$reason]}}"""

    @Test fun closedByItsProgramIsReadThereDismissedIsNot() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        bus.later = { _, f -> f() }
        store.setPref("on.desktop:eumessages-probe", "1")
        bus.line(notify(3, "Ada", "are you there"))
        bus.line(answer(3, 42))
        val ada = store.conversations(null, "", false, false).single().conv.id
        // the person dismissed it: not read
        bus.line(closedSignal(42, Parse.CLOSED_DISMISSED))
        assertEquals(1, store.conv(ada)!!.unread)
        // a new message; the program withdraws its notification (opened in its window, or read on the phone): read
        bus.line(notify(4, "Ada", "hello?"))
        bus.line(answer(4, 43))
        assertEquals(2, store.conv(ada)!!.unread)
        bus.line(closedSignal(43, Parse.CLOSED_BY_CALL))
        assertEquals(0, store.conv(ada)!!.unread)
        // an id that is not (or no longer) the program's notification for a conversation says nothing
        bus.line(notify(5, "Ada", "one more"))
        bus.line(answer(5, 44))
        bus.line(closedSignal(43, Parse.CLOSED_BY_CALL))
        assertEquals(1, store.conv(ada)!!.unread)
    }

    /**
     * A message and the closing of its notification within one millisecond: the order the bus told them in decides,
     * not the clock (which tied, so "read there" was missed now and then). Many times over, as fast as it goes.
     */
    @Test fun readThereGoesByTheOrderHeardNotByTheClock() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        bus.later = { _, f -> f() }
        store.setPref("on.desktop:eumessages-probe", "1")
        var id = 100L
        repeat(60) { i ->
            // a message, then its program withdraws the notification: read
            bus.line(notify(1000L + i * 3, "Ada", "message $i")); bus.line(answer(1000L + i * 3, ++id))
            val ada = store.conversations(null, "", false, false).single().conv.id
            bus.line(closedSignal(id, Parse.CLOSED_BY_CALL))
            assertEquals("round $i: closed after its message", 0, store.conv(ada)!!.unread)
            // the program closes the old one and posts a new message at once: nothing was read
            bus.line(notify(1001L + i * 3, "Ada", "first $i")); bus.line(answer(1001L + i * 3, ++id))
            val old = id
            bus.later = { _, f -> bus.line(notify(1002L + i * 3, "Ada", "second $i")); bus.line(answer(1002L + i * 3, ++id)); f() }      // the new one arrives before the check runs
            bus.line(closedSignal(old, Parse.CLOSED_BY_CALL))
            bus.later = { _, f -> f() }
            assertEquals("round $i: closed to post a new one", 2, store.conv(ada)!!.unread)
            store.markRead(ada)
        }
    }

    @Test fun closingTheOldToPostTheNewReadsNothing() {
        val now = 10_000L
        assertTrue(Parse.closedReads(Parse.CLOSED_BY_CALL, ours = false, closedAt = now, newsSince = null))
        assertTrue(Parse.closedReads(Parse.CLOSED_BY_CALL, ours = false, closedAt = now, newsSince = now - 5_000))
        assertFalse(Parse.closedReads(Parse.CLOSED_BY_CALL, ours = false, closedAt = now, newsSince = now + 200))
        assertFalse(Parse.closedReads(Parse.CLOSED_BY_CALL, ours = true, closedAt = now, newsSince = null))
        assertFalse(Parse.closedReads(Parse.CLOSED_DISMISSED, ours = false, closedAt = now, newsSince = null))
        assertFalse(Parse.closedReads(Parse.CLOSED_EXPIRED, ours = false, closedAt = now, newsSince = null))
        assertFalse(Parse.closedReads(Parse.CLOSED_UNDEFINED, ours = false, closedAt = now, newsSince = null))
    }

    @Test fun clickingTheProgramsOwnNotificationOpensItThere() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        store.setPref("on.desktop:eumessages-probe", "1")
        bus.line(notify(3, "Bo", "lunch?"))
        bus.line(answer(3, 50))
        val bo = store.conversations(null, "", false, false).single().conv.id
        bus.line("""{"type":"signal","interface":"org.freedesktop.Notifications","member":"ActionInvoked","payload":{"type":"us","data":[50,"default"]}}""")
        assertEquals(0, store.conv(bo)!!.unread)
    }

    @Test fun storeKeepsDraftsReadStateAndSearch() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        bus.take(note("Signal", "Ada", "the blue door", signal))
        val id = store.conversations(null, "", false, false).single().conv.id
        store.setDraft(id, "half a thought"); store.markRead(id); store.setAddr(id, "+44 7700 900123")
        val c = store.conv(id)!!
        assertEquals("half a thought", c.draft); assertEquals(0, c.unread); assertEquals("+44 7700 900123", c.addr)
        assertEquals("the blue door", store.conversations(null, "blue", false, false).single().snippet)
        store.addOutgoing(id, "on my way", System.currentTimeMillis())
        assertEquals("", store.conv(id)!!.draft); assertTrue(store.conv(id)!!.lastOut)
        store.setNotify(id, 1)
        bus.take(note("Signal", "Ada", "quietly", signal, 9))
        // a quiet conversation counts its own (the phone's rule) and is out of the inbox's total
        assertEquals(1, store.conv(id)!!.unread); assertEquals(0, store.unreadCount())
        store.deleteConv(id)
        assertNull(store.conv(id))
    }

    private class FakeWire : Wire {
        val written = ArrayList<String>(); lateinit var hear: (String) -> Unit
        override fun start(onLine: (String) -> Unit) { hear = onLine }
        override fun write(line: String) { written += line }
        override fun stop() {}
    }

    /** One request, one answer, as eubrowser's layer asks. */
    private fun askWeb(path: java.nio.file.Path, line: String): org.json.JSONObject =
        java.nio.channels.SocketChannel.open(java.net.UnixDomainSocketAddress.of(path)).use { c ->
            c.write(java.nio.ByteBuffer.wrap((line + "\n").toByteArray()))
            val out = java.io.ByteArrayOutputStream(); val b = java.nio.ByteBuffer.allocate(4096)
            while (true) { b.clear(); val n = c.read(b); if (n < 0) break; out.write(b.array(), 0, n) }
            org.json.JSONObject(out.toString(Charsets.UTF_8))
        }

    /** LIVE (-Peumessages.live): a throwaway, unlinked, windowless Signal takes typing and Enter over the private line. */
    @Test fun theSignalLineTypesAndPressesEnter() {
        org.junit.Assume.assumeTrue(System.getProperty("eumessages.live") == "1" && File("/opt/Signal/signal-desktop").canExecute())
        val dir = tmp.newFolder()
        val p = ProcessBuilder(chromiumLine("/opt/Signal/signal-desktop", File(dir, "data"), File(dir, "line"), visible = false))
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        try {
            val cdp = Cdp(File(dir, "line/in"), File(dir, "line/out"))
            var page: String? = null
            val end = System.currentTimeMillis() + 30_000
            while (page == null && System.currentTimeMillis() < end) { page = runCatching { cdp.page() }.getOrNull(); if (page == null) Thread.sleep(300) }
            assertTrue("a window to talk to", page != null)
            // an unlinked Signal shows no conversations
            // its window is still loading at first: an answer cut off by that is asked again
            var ready = ""
            while (ready.isEmpty() && System.currentTimeMillis() < end) { ready = runCatching { cdp.eval(page!!, SignalPage.READY) }.getOrDefault(""); if (ready.isEmpty()) Thread.sleep(300) }
            Thread.sleep(2000)
            assertEquals("false", cdp.eval(page!!, SignalPage.READY))
            assertEquals("signed-out", cdp.eval(page, SignalPage.open("Ada", "")))
            cdp.call("Emulation.setFocusEmulationEnabled", org.json.JSONObject().put("enabled", true), page)
            cdp.eval(page, """(() => { const t = document.createElement('div'); t.id = 'probe'; t.contentEditable = 'true'; document.body.append(t);
                t.addEventListener('keydown', e => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); window.__sent = t.innerText + '|trusted=' + e.isTrusted; t.textContent = ''; } });
                t.focus(); return 'ok'; })()""")
            cdp.call("Input.insertText", org.json.JSONObject().put("text", "one"), page)
            cdp.key(page, "Enter", 13, shift = true)
            cdp.call("Input.insertText", org.json.JSONObject().put("text", "two"), page)
            assertEquals("one two", cdp.eval(page, "document.getElementById('probe').innerText.replace(/\\s+/g, ' ').trim()"))
            cdp.key(page, "Enter", 13, shift = false)
            assertEquals("one two|trusted=true", cdp.eval(page, "String(window.__sent).replace(/\\s+/g, ' ')"))
            assertEquals("", cdp.eval(page, "document.getElementById('probe').innerText.trim()"))
            cdp.close()
        } finally { p.destroy(); if (!p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly() }
    }

    @Test fun eubrowserSendsWithNoPhone() {
        val store = Store(tmp.newFolder())
        val sock = tmp.newFolder().toPath().resolve("run/web.sock")
        val web = Web(store, sock).also { it.start() }
        val id = store.ingest(Sources.WHATSAPP, Parsed("t:Ada", "Ada", false, false, listOf(Incoming("Ada", "hello", 1000, false)))).conv
        val conv = store.conv(id)!!
        // no browser asking: nothing can be sent this way
        assertFalse(web.canSend(conv))
        val asking = java.util.concurrent.CompletableFuture.supplyAsync { askWeb(sock, """{"op":"next","ready":["com.whatsapp"]}""") }
        val end = System.currentTimeMillis() + 5000
        while (!web.canSend(conv) && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue(web.canSend(conv))
        web.send(conv, "on my way")
        val job = asking.get(5, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals("Ada", job.getString("title")); assertEquals("on my way", job.getString("text")); assertEquals("com.whatsapp", job.getString("pkg"))
        assertEquals("on my way", store.conv(id)!!.lastText)
        // not "sent" until the page says so
        assertEquals(SendState.SENDING, store.messages(id).last().state)
        // the page says it went: it stays, and only now is it sent
        askWeb(sock, """{"op":"done","n":${job.getLong("send")},"ok":true}""")
        assertEquals("on my way", store.conv(id)!!.lastText); assertNull(web.failed)
        assertEquals(SendState.SENT, store.messages(id).last().state)
        // the page refuses the next: it stays in the thread as not sent, with why (kept with the row), and is not the conversation's last word
        val again = java.util.concurrent.CompletableFuture.supplyAsync { askWeb(sock, """{"op":"next","ready":["com.whatsapp"]}""") }
        Thread.sleep(200)
        web.send(conv, "second")
        val job2 = again.get(5, java.util.concurrent.TimeUnit.SECONDS)
        askWeb(sock, """{"op":"done","n":${job2.getLong("send")},"ok":false,"why":"two-chats"}""")
        val second = store.messages(id).last()
        assertEquals("second", second.text); assertEquals(SendState.FAILED, second.state); assertTrue(second.note.contains("more than one"))
        assertEquals("on my way", store.conv(id)!!.lastText); assertEquals(mapOf(id to "second"), store.notSent())
        assertEquals(id, web.failed!!.first); assertTrue(web.failed!!.second.contains("more than one"))
        web.stop()
    }

    @Test fun thePhoneLinkBringsMessagesAndSendsAnswers() {
        val store = Store(tmp.newFolder()); val bus = Bus(store); val wire = FakeWire()
        store.setPref("link.addr", "AA:BB"); store.setPref("link.name", "Phone")
        val link = Link(store, bus, eusync = { null }, recheckMs = 0) { wire }.also { it.start() }
        // heard from the desktop first, by name only, while the phone was away
        bus.take(note("Signal", "Ada", "see you at 7", signal))
        val t = System.currentTimeMillis() - 60_000
        wire.hear("#ready"); wire.hear("#up")
        wire.hear("""{"t":"hello","v":1,"epoch":"e1","name":"Pixel"}""")
        assertTrue(link.up)
        assertEquals("since", org.json.JSONObject(wire.written.last()).getString("t"))
        wire.hear("""{"t":"msg","id":7,"pkg":"${Sources.SIGNAL}","key":"sig-ada","title":"Ada","group":false,"addr":"+447700900123","sender":"Ada","text":"see you at 7","time":$t,"out":false}""")
        wire.hear("""{"t":"msg","id":8,"pkg":"${Sources.SIGNAL}","key":"sig-ada","title":"Ada","group":false,"addr":"","sender":"Ada","text":"bring the map","time":${t + 30_000},"out":false}""")
        wire.hear("""{"t":"state","convs":[{"pkg":"${Sources.SIGNAL}","key":"sig-ada","unread":1,"reply":true}],"label":{"${Sources.SIGNAL}":"Signal"}}""")
        val c = store.conversations(null, "", false, false).single().conv
        assertEquals("sig-ada", c.key)                                   // the name-only conversation became the real one
        assertEquals(setOf("see you at 7", "bring the map"), store.messages(c.id).map { it.text }.toSet()); assertEquals(2, store.messages(c.id).size)   // told twice, kept once
        assertEquals(1, c.unread); assertEquals("+447700900123", c.addr)
        assertEquals("8", store.pref("link.id"))
        // while linked, the desktop's own copy of a phone-carried source is not taken in again
        bus.take(note("Signal", "Ada", "a third", signal, 9))
        assertEquals(2, store.messages(c.id).size)
        // Enter here = sent there
        assertTrue(link.canSend(c))
        link.send(c, "on my way")
        val sent = org.json.JSONObject(wire.written.last())
        assertEquals("send", sent.getString("t")); assertEquals("on my way", sent.getString("text")); assertEquals("sig-ada", sent.getString("key"))
        assertEquals("on my way", store.conv(c.id)!!.lastText)
        wire.hear("""{"t":"sent","n":${sent.getLong("n")},"ok":true}""")
        // the phone tells the sent message back: still one
        wire.hear("""{"t":"msg","id":9,"pkg":"${Sources.SIGNAL}","key":"sig-ada","title":"Ada","group":false,"addr":"","sender":"","text":"on my way","time":${System.currentTimeMillis()},"out":true}""")
        assertEquals(3, store.messages(c.id).size)
        assertEquals(listOf(SendState.SENT, SendState.SENT, SendState.SENT), store.messages(c.id).map { it.state })
        // a message the phone could not send stays in the thread as not sent, with why — never drawn as sent
        link.send(c, "are you there?")
        val second = org.json.JSONObject(wire.written.last())
        assertEquals(SendState.SENDING, store.messages(c.id).last().state)
        wire.hear("""{"t":"sent","n":${second.getLong("n")},"ok":false}""")
        assertEquals(4, store.messages(c.id).size)
        store.messages(c.id).last().let { assertEquals("are you there?", it.text); assertEquals(SendState.FAILED, it.state); assertTrue(it.note.isNotBlank()) }
        assertEquals("on my way", store.conv(c.id)!!.lastText)
        assertEquals(c.id, link.failed!!.first)
        // out of reach: nothing can be sent through it, and the desktop listens for itself again
        wire.hear("#down")
        assertFalse(link.canSend(c))
        bus.take(note("Signal", "Ada", "back on the desktop", signal, 10))
        assertEquals(5, store.messages(c.id).size)
    }

    @Test fun commandsJoinTheRunningProgram() {
        assertEquals(listOf("firefox"), Hand.command("/snap/firefox/9057/usr/lib/firefox/firefox"))
        assertEquals(listOf(signal), Hand.command(signal))
    }

    /**
     * With -Peumessages.live=1: the real session bus, listening ONLY for a
     * program named "eumessages-probe" (nothing else that passes is read).
     */
    @Test fun liveBus() {
        if (System.getProperty("eumessages.live") != "1") return
        val store = Store(tmp.newFolder()); val bus = Bus(store, only = "eumessages-probe")
        store.setPref("on.desktop:eumessages-probe", "1"); store.deliver = true; store.takeOver = true
        bus.start()
        val until = System.currentTimeMillis() + 8000
        while (!bus.listening && System.currentTimeMillis() < until) Thread.sleep(100)
        assertTrue("listening: " + bus.trouble, bus.listening)
        Thread.sleep(700)
        val p = ProcessBuilder("gdbus", "call", "--session", "--dest", "org.freedesktop.Notifications", "--object-path", "/org/freedesktop/Notifications",
            "--method", "org.freedesktop.Notifications.Notify", "eumessages-probe", "0", "", "Probe Person", "it's a 'live' one\nwith two lines", "[]", "{}", "4000").redirectErrorStream(true).start()
        val theirId = Regex("""\d+""").find(p.inputStream.bufferedReader().readText().substringAfter("uint32"))!!.value.toLong()
        val end = System.currentTimeMillis() + 8000
        while ((store.conversations(null, "", false, false).isEmpty() || bus.ours.isEmpty() || theirId !in bus.closed) && System.currentTimeMillis() < end) Thread.sleep(100)
        val c = store.conversations(null, "", false, false).single().conv
        assertEquals("Probe Person", c.title)
        assertEquals("it's a 'live' one\nwith two lines", c.lastText)
        assertTrue("the program's own notification was taken down", theirId in bus.closed)
        assertEquals("eumessages raised its own", 1, bus.ours.size)
        println("LIVE ok: theirs=$theirId ours=${bus.ours.values} exe=${store.exeOf(c.pkg)}")
        store.markRead(c.id)                      // read here: eumessages' own notification goes too
        Thread.sleep(600)
        assertTrue(bus.ours.isEmpty())
    }

    /** With -Peumessages.shots=<dir>: the window as it looks, filled the way the listener fills it. */
    @Test fun screens() {
        val dir = System.getProperty("eumessages.shots")?.let(::File) ?: return
        dir.mkdirs()
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        store.setPref("browser.eubrowser", Sources.WHATSAPP)
        bus.take(note("Signal", "Ada Lovelace", "Are we still on for Thursday?", signal, 1))
        bus.take(note("Firefox", "Dee", "running late, start without me", eubrowser, 2))
        bus.take(note("Signal", "Bo in Family", "who is cooking tonight?", signal, 3))
        bus.take(note("Signal", "Cy in Family", "me — pasta. https://example.org/recipe", signal, 4))
        bus.take(note("Signal", "Bo in Family", "perfect", signal, 5))
        bus.take(note("Thunderbird", "Grace Hopper", "Minutes from Tuesday attached", "/snap/thunderbird/1312/thunderbird", 6))
        bus.take(note("Software Updater", "Updates", "12 updates", "/usr/bin/update-notifier", 7))
        val family = store.conversations(null, "", false, false).first { it.conv.title == "Family" }.conv.id
        store.addOutgoing(family, "I'll bring bread", System.currentTimeMillis() + 1000)
        // how a message written here can stand: handed to the program, and not sent (each says so on its bubble)
        store.addOutgoing(family, "and wine", System.currentTimeMillis() + 2000, SendState.HANDED, "Copied. Paste in Signal")
        store.addOutgoing(family, "running 10 minutes late", System.currentTimeMillis() + 3000, SendState.FAILED, "The phone did not answer. It may have gone out of reach.")
        fun shot(name: String, open: Long?, settings: Boolean = false, of: Store = store, find: String? = null, new: Boolean = false) {
            val scene = ImageComposeScene(1080, 740, Density(1f)) { App(of, null, startOpen = open, startSettings = settings, startFind = find, startNew = new, send = { _, _ -> Outcome() }) }
            try {
                scene.render(0); scene.render(100_000_000)
                File(dir, "$name.png").writeBytes(scene.render(200_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            } finally { scene.close() }
        }
        shot("1-inbox", null)
        shot("2-thread", family)
        shot("3-settings", null, settings = true)
        // nothing has arrived yet: the ways messages get here, not a bare "No messages yet."
        shot("5-first-run", null, of = Store(tmp.newFolder()))
        // found inside a conversation: the message stood on, the words marked, "1 of 2"
        shot("6-find", family, find = "cooking pasta")
        store.setPrefQuiet(NewChat.NAME, "Ada")
        shot("7-new", null, new = true)
        NewChat.clear(store)
        Look.set(store) { it.copy(mode = 2, accent = "#4D9DE0") }
        shot("4-light-blue", family)
        Look.set(store) { Look() }
    }
}
