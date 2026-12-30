package com.eumeter.eumessages.signal

import android.content.Context
import com.eumeter.eumessages.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.state.impl.InMemorySignalProtocolStore
import kotlin.random.Random

/**
 * The link is the record, and Signal's notifications stand in for it while it does not get there (SignalRule): the
 * real Store and SignalLink.place over an SQLite in memory, made-up people. The cases a0 to d2 are those of the
 * reading of 30 Dec 2026; each says what a person should see.
 */
class SignalRecordTest {
    private lateinit var c: Context; private lateinit var store: Store; private lateinit var ss: SignalStore
    private val T = 1_798_600_000_000L
    private fun <T> make(k: Class<T>): T = k.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }.newInstance(c)
    private fun put(k: Class<*>, v: Any) = k.getDeclaredField("instance").apply { isAccessible = true }.set(null, v)
    @Before fun fresh() {
        c = Context(); store = make(Store::class.java); put(Store::class.java, store); ss = make(SignalStore::class.java); put(SignalStore::class.java, ss)
        ss.setName("ada", "Ada"); ss.setName("bo", "Bo"); ss.setName("cy", "Cy")
    }
    private var now = T
    /** A notification of Signal's, and the link not there: its lines are shown. */
    private fun notif(key: String, title: String, vararg m: Incoming, group: Boolean = false, down: Boolean = true) {
        store.hear(Parsed(key, title, group = group, styled = true, messages = m.toList()), now); if (down) store.reveal()
    }
    /** The link connects afresh, brings [queued], and the server says that was all. */
    private fun round(queued: () -> Unit = {}) { val r = SignalRule.Round(store); queued(); r.complete(now) }
    private fun link(who: String, at: Long, text: String, out: Boolean = false, group: String? = null, emoji: String? = null) =
        SignalLink.place(c, store, ss, group?.let { "grp:$it" } ?: "aci:$who", who, at, text, out, emoji = emoji)
    private fun m(who: String, at: Long, text: String) = Incoming(who, text, at, false)
    private fun all() = store.readableDatabase.rawQuery("SELECT c.key, c.title, m.sender, m.text, m.time-$T, m.gone, m.out FROM msg m JOIN conv c ON c.id=m.conv ORDER BY m.time, m.id", null).use {
        buildList { while (it.moveToNext()) add("${it.getString(0)} (${it.getString(1)}) | ${it.getString(2)}: ${it.getString(3)} @${it.getLong(4)}${if (it.getInt(5) != 0) " GONE" else ""}${if (it.getInt(6) != 0) " mine" else ""}") } }
    private fun says(vararg want: String) = assertEquals(want.joinToString("\n"), all().joinToString("\n"))
    private fun edit(who: String, target: Long, at: Long, words: String) { if (store.convByKey(SIGNAL, "aci:$who")?.let { store.reword(it.id, target, false, words, at, who) } != true) link(who, at, words) }

    @Test fun a0_notificationFirstThenLink() {
        notif("sc-1", "Ada", m("Ada", T, "hello")); says("sc-1 (Ada) | Ada: hello @0")      // readable while the link is down
        round { link("ada", T, "hello") }; says("aci:ada (Ada) | Ada: hello @0"); assertNull(store.convByKey(SIGNAL, "sc-1")); assertEquals(1, store.convByKey(SIGNAL, "aci:ada")!!.unread)
    }
    @Test fun a1_linkFirstThenNotification() { link("ada", T, "hello"); notif("sc-1", "Ada", m("Ada", T, "hello"), down = false); says("aci:ada (Ada) | Ada: hello @0"); round(); says("aci:ada (Ada) | Ada: hello @0") }
    @Test fun a2_linkDownForHoursThenBack() {
        notif("sc-1", "Ada", m("Ada", T, "one")); notif("sc-1", "Ada", m("Ada", T, "one"), m("Ada", T + 5000, "one")); assertEquals(2, all().size)
        round { link("ada", T, "one"); link("ada", T + 5000, "one"); link("ada", T + 9000, "three") }; assertEquals(3, all().size); assertTrue(all().all { it.startsWith("aci:ada") })
    }
    @Test fun a3_twoAdas() { notif("sc-1", "Ada", m("Ada", T, "x")); notif("sc-2", "Ada", m("Ada", T + 5, "y")); ss.setName("ada2", "Ada"); round { link("ada2", T + 5, "y"); link("ada", T, "x") }
        says("aci:ada (Ada) | Ada: x @0", "aci:ada2 (Ada) | Ada: y @5") }
    @Test fun b1_senderClockAhead() { for (i in 0..2) round { link("ada", T + i * 60_000, "w$i") }.also { notif("sc-1", "Ada", *(0..i).map { m("Ada", T + it * 60_000 - 1500, "w$it") }.toTypedArray(), down = i == 1) }; round(); assertEquals(3, all().size) }
    @Test fun b2_nameOnlyPrivacy() { for (i in 0..2) { link("ada", T + i * 60_000, "w$i"); notif("sc-1", "Ada", *(0..i).map { m("Ada", T + it * 60_000, "New message") }.toTypedArray(), down = i == 1) }; round(); assertEquals(3, all().size) }
    @Test fun b3_firstIsAPicture_linkFirst() { link("ada", T, SignalPictures.WAITING); notif("sc-1", "Ada", m("Ada", T, "📷 Photo")); round(); says("aci:ada (Ada) | Ada: [picture] @0") }
    @Test fun b4_firstIsAPicture_notificationFirst() { notif("sc-1", "Ada", m("Ada", T, "📷 Photo")); round { link("ada", T, SignalPictures.WAITING) }; says("aci:ada (Ada) | Ada: [picture] @0") }
    @Test fun b5_newYearBothReact() {
        val wish = "Reacted ❤️ to: \"Happy new year\""; val line = "Reacted ❤️ to “Happy new year”"
        store.ingest(SIGNAL, Parsed("sc-2", "Bo", group = false, styled = true, messages = listOf(m("Bo", T - 90_000_000, "an old word of Bo's"))))      // from before linking
        notif("sc-2", "Bo", m("Bo", T + 1000, wish)); notif("sc-1", "Ada", m("Ada", T + 2000, wish))
        round { link("ada", T + 1900, line, emoji = "❤️"); link("bo", T + 900, line, emoji = "❤️"); link("bo", T + 60_000, "and to you!") }
        notif("sc-2", "Bo", m("Bo", T + 120_000, "party at nine"))
        says("sc-2 (Bo) | Bo: an old word of Bo's @-90000000", "aci:bo (Bo) | Bo: $line @900", "aci:ada (Ada) | Ada: $line @1900", "aci:bo (Bo) | Bo: and to you! @60000", "sc-2 (Bo) | Bo: party at nine @120000")
        round { link("bo", T + 120_000, "party at nine") }; assertEquals(1, all().count { "party" in it }); assertTrue(all().any { it.startsWith("sc-2") && "old word" in it })
    }
    @Test fun b6_twoGroupsOfOneName() {
        notif("sc-9", "Climbing", m("Bo", T, "in the first"), group = true); link("cy", T + 1000, "in the second", group = "g2"); store.nameGroup(SIGNAL, "grp:g2", "Climbing")
        assertNotNull(store.convByKey(SIGNAL, "sc-9"))
        round { link("bo", T, "in the first", group = "g1"); for (i in 1..2) link("bo", T + i * 60_000, "first again $i", group = "g1") }
        assertEquals(4, all().size); assertTrue(all().none { it.startsWith("grp:g2") && "first" in it })
    }
    @Test fun b7_myOwnSameWordsTwice() { link("ada", T, "ok", out = true); link("ada", T + 60_000, "ok", out = true); assertEquals(2, all().size) }
    @Test fun b8_whatIsDeletedHereStaysDeleted() {
        link("ada", T, "a"); notif("sc-1", "Ada", m("Ada", T, "a"), down = false); round(); store.deleteMsg(1)
        notif("sc-1", "Ada", m("Ada", T, "a"), m("Ada", T + 5, "b")); says("sc-1 (Ada) | Ada: b @5"); round { link("ada", T, "a"); link("ada", T + 5, "b") }; says("aci:ada (Ada) | Ada: b @5")
    }
    @Test fun b9_groupSameInstant() { link("bo", T, "yes", group = "g"); notif("sc-9", "Climbing", m("Bo", T, "yes"), m("Cy", T, "no"), group = true); ss.setName("bo2", "Bo"); round { link("cy", T, "no", group = "g"); link("bo2", T, "yes", group = "g") }; assertEquals(3, all().size) }
    @Test fun c1_editNotificationFirst() {
        link("ada", T - 5, "before"); link("ada", T, "hallo"); notif("sc-1", "Ada", m("Ada", T - 5, "before"), m("Ada", T, "hallo")); notif("sc-1", "Ada", m("Ada", T - 5, "before"), m("Ada", T + 30_000, "hello"))
        round { edit("ada", T, T + 30_000, "hello") }; says("aci:ada (Ada) | Ada: before @-5", "aci:ada (Ada) | Ada: hello @0")
    }
    @Test fun c2_editOfAReplyNotificationFirst() {
        link("ada", T - 5, "before"); link("ada", T, "↩ “tea?”\nhallo"); notif("sc-1", "Ada", m("Ada", T - 5, "before"), m("Ada", T + 30_000, "hello"))
        round { edit("ada", T, T + 30_000, "↩ “tea?”\nhello") }; assertEquals(2, all().size)
    }
    @Test fun c3_editLinkFirst() { link("ada", T, "hallo"); edit("ada", T, T + 30_000, "hello"); notif("sc-1", "Ada", m("Ada", T + 30_000, "hello")); round(); says("aci:ada (Ada) | Ada: hello @0") }
    @Test fun c4_oneReadElsewhereIsNotTakenBack() { notif("sc-1", "Ada", m("Ada", T, "a"), m("Ada", T + 5, "b")); notif("sc-1", "Ada", m("Ada", T + 5, "b")); assertTrue(all().none { "GONE" in it })
        round { link("ada", T, "a"); link("ada", T + 5, "b") }; says("aci:ada (Ada) | Ada: a @0", "aci:ada (Ada) | Ada: b @5") }
    @Test fun d1_unopenedThenSentAgain() {
        link("ada", T, SignalRule.UNSHOWN); round(); notif("sc-1", "Ada", m("Ada", T, "hello")); says("aci:ada (Ada) | Ada: ${SignalRule.UNSHOWN} @0")      // never nothing
        round { link("ada", T, "hello") }; link("ada", T, "hello"); says("aci:ada (Ada) | Ada: hello @0"); assertEquals(1, store.convByKey(SIGNAL, "aci:ada")!!.unread); assertEquals("hello", store.convByKey(SIGNAL, "aci:ada")!!.lastText)
    }
    @Test fun d2_nobodyLosesInOneInstant() { notif("sc-2", "Bo", m("Bo", T, "good night")); link("ada", T, SignalRule.UNSHOWN); notif("sc-1", "Ada", m("Ada", T, "hi")); round { link("bo", T, "good night"); link("ada", T, "hi") }
        assertEquals(setOf("aci:bo (Bo) | Bo: good night @0", "aci:ada (Ada) | Ada: hi @0", "sc-2 (Bo) | Bo: good night @0"), all().toSet()); assertEquals(3, all().size) }      // (Bo's stood here to be read while something would not open: twice, never lost)

    // ── what the server's word does not cover ───────────────────────────────

    @Test fun whatCameAfterTheConnectionBeganIsNotOverYet() {
        val r = SignalRule.Round(store); notif("sc-1", "Ada", m("Ada", T, "just now")); r.complete(now); says("sc-1 (Ada) | Ada: just now @0"); assertTrue(store.unsettled())
    }
    @Test fun nothingIsOverWhenTheLinkCouldNotKeepAllItBrought() {
        notif("sc-1", "Ada", m("Ada", T, "hi")); val r = SignalRule.Round(store); r.sound = false; assertNull(r.complete(now)); assertEquals(1, all().size); assertTrue(store.unsettled())
    }
    @Test fun aMessageNobodyCouldBeNamedForKeepsTheNotificationsRow() {
        notif("sc-1", "Ada", m("Ada", T, "hi"), m("Ada", T + 9, "ho"), down = false); round { store.unplaced(T); link("ada", T + 9, "ho") }
        says("sc-1 (Ada) | Ada: hi @0", "aci:ada (Ada) | Ada: ho @9"); round(); assertEquals(2, all().size)
    }
    @Test fun whatTheServerMayHaveLetGoOfStays() { notif("sc-1", "Ada", m("Ada", T, "hi")); now = T + 26 * 86_400_000L; round(); says("sc-1 (Ada) | Ada: hi @0") }
    @Test fun linkedAnewAllThatStandsStays() { notif("sc-1", "Ada", m("Ada", T, "hi"), down = false); store.keepHeard(); round(); says("sc-1 (Ada) | Ada: hi @0") }
    @Test fun theOneOnScreenIsNotTakenFromUnderTheReader() {
        notif("sc-1", "Ada", m("Ada", T, "hi")); val id = store.convByKey(SIGNAL, "sc-1")!!.id; store.openConv = id; round { link("ada", T, "hi") }; assertEquals(2, all().size)
        store.openConv = -1; for (i in 1..100) if (all().size > 1) Thread.sleep(20); says("aci:ada (Ada) | Ada: hi @0")
    }
    @Test fun anAnswerGivenMeanwhileStays() {
        notif("sc-1", "Ada", m("Ada", T, "hi")); val id = store.convByKey(SIGNAL, "sc-1")!!.id; store.addOutgoing(id, "yes", T + 50); val failed = store.addOutgoing(id, "not gone", T + 60, Sending.FAILED)
        round { link("ada", T, "hi") }; link("ada", T + 55, "yes", out = true); round()
        says("aci:ada (Ada) | Ada: hi @0", "sc-1 (Ada) | : yes @50 mine", "aci:ada (Ada) | : yes @55 mine", "sc-1 (Ada) | : not gone @60 mine"); assertTrue(failed > 0)
    }
    @Test fun aRowNumberGivenAgainIsNotTheOldOne() { notif("sc-1", "Ada", m("Ada", T, "hi")); store.deleteConv(store.convByKey(SIGNAL, "sc-1")!!.id); link("ada", T + 1, "new"); round(); says("aci:ada (Ada) | Ada: new @1") }
    @Test fun aConversationOfTheSameNameIsNeverTaken() {
        store.ingest(SIGNAL, Parsed("t:Ada", "Ada", group = false, styled = true, messages = listOf(m("Ada", T - 9, "from a file")))); link("ada", T, "hi"); notif("sc-1", "Ada", m("Ada", T + 1, "x"))
        says("t:Ada (Ada) | Ada: from a file @-9", "aci:ada (Ada) | Ada: hi @0", "sc-1 (Ada) | Ada: x @1")
    }
    @Test fun rowsAnEarlierVersionLandedAreNotDoubled() {
        store.ingest(SIGNAL, Parsed("aci:ada", "Ada", group = false, styled = true, messages = listOf(m("Ada", T, "hi")), own = true)); link("ada", T, "hi"); link("ada", T, "hi"); says("aci:ada (Ada) | Ada: hi @0")
    }
    @Test fun someoneMayWriteWhatATakenBackMessageReads() { link("ada", T, "one"); link("ada", T + 1, "This message was deleted."); assertEquals(2, all().size); assertTrue(all().none { "GONE" in it }) }

    private fun words() = store.readableDatabase.rawQuery("SELECT text FROM heard", null).use { q -> buildList { while (q.moveToNext()) add(q.getString(0)) } }
    private fun provisional(): Long { notif("sc-1", "Ada", m("Ada", T, "hi")); return store.convByKey(SIGNAL, "sc-1")!!.id }
    @Test fun aMessageWaitingToGoKeepsItsConversation() { val id = provisional(); store.addPending(id, "see you at nine", T + 3_600_000); round { link("ada", T, "hi") }; assertEquals(id, store.pending().single().conv); assertNotNull(store.conv(id)) }
    @Test fun aReminderKeepsItsConversation() { val id = provisional(); store.setRemind(id, T + 9, "ask her"); round { link("ada", T, "hi") }; assertEquals("ask her", store.conv(id)!!.remindNote) }
    @Test fun wordsReadAreNotReplacedByOpenSignal() {
        notif("sc-1", "Ada", m("Ada", T, "the code is 4711")); round { link("ada", T, SignalRule.UNSHOWN) }; round(); assertEquals(2, all().size); assertTrue(all().any { "4711" in it })
    }
    @Test fun wordsReadStayWhenTheConnectionThatCouldNotOpenItDropped() {
        notif("sc-1", "Ada", m("Ada", T, "the code is 4711")); SignalRule.Round(store); link("ada", T, SignalRule.UNSHOWN); round(); assertTrue(all().any { "4711" in it })
    }
    @Test fun aStickerSeenByTheLinkAloneMakesNoSecondConversation() { link("ada", T, SignalRule.UNSHOWN); notif("sc-1", "Ada", m("Ada", T, "Sticker")); assertFalse(store.unsettled()); round(); assertEquals(1, all().size) }
    @Test fun aStickerBeforeAnOutageDoesNotKeepTheOutagesRows() { link("ada", T, SignalRule.UNSHOWN); notif("sc-1", "Ada", m("Ada", T + 60_000, "hi")); round { link("ada", T + 60_000, "hi") }; assertEquals(2, all().size) }
    @Test fun whatTheLinkBroughtAsksForNoConnection() {
        link("ada", T, "hi"); notif("sc-1", "Ada", m("Ada", T, "hi"), down = false); assertFalse(store.unsettled())
        notif("sc-2", "Bo", m("Bo", T, "hi"), down = false); assertTrue(store.unsettled())      // two of one instant, one brought
    }
    @Test fun aLineThatIsOverKeepsNoWordsAndIsKnownAgain() {
        notif("sc-1", "Ada", m("Ada", T, "a secret"), down = false); round { link("ada", T, "a secret") }; assertEquals(emptyList<String>(), words()); assertFalse(store.hear(Parsed("sc-1", "Ada", false, true, listOf(m("Ada", T, "a secret"))), now))
        store.deleteAll(); notif("sc-1", "Ada", m("Ada", T, "a secret"), m("Ada", T + 5, "more")); store.deleteAll(); assertEquals(emptyList<String>(), words()); notif("sc-1", "Ada", m("Ada", T, "a secret"), m("Ada", T + 5, "more")); assertEquals(emptyList<String>(), all())
    }
    @Test fun aConversationsNumberIsNotGivenAgain() { val id = provisional(); round { link("ada", T, "hi") }; store.deleteConv(store.convByKey(SIGNAL, "aci:ada")!!.id); link("bo", T + 5, "hello"); assertTrue(store.convByKey(SIGNAL, "aci:bo")!!.id > id + 1) }

    /** The whole way in: opened, and ended before it was written; brought again, Signal says "duplicate". */
    @Test fun aReadingCutOffLeavesTheNotificationsWords() {
        val me = "11111111-2222-3333-4444-555555555555"; val ann = "99999999-2222-3333-4444-555555555555"; val id = IdentityKeyPair.generate()
        SignalStore::class.java.getDeclaredField("cached").apply { isAccessible = true }.set(ss, SignalStore.Account(me, null, "+490000", 3, "x", id, null, 7, 7, null, false))
        val k = SignalCore.signedKeys(id, 1, 2); ss.storeSignedPreKey(1, k.signed); ss.storeLastResortKyber(k.lastResort); val pre = SignalCore.oneTimePreKeys(10, 1).single().also { ss.storePreKey(it.id, it) }
        val keys = JSONObject().put("identityKey", SignalCore.enc(id.publicKey.serialize())).put("devices", JSONArray().put(JSONObject().put("deviceId", 3).put("registrationId", 7)
            .put("signedPreKey", SignalCore.signedJson(k.signed)).put("preKey", SignalCore.preKeyJson(pre)).put("pqPreKey", SignalCore.kyberJson(k.lastResort)))).toString()
        val a = InMemorySignalProtocolStore(IdentityKeyPair.generate(), 5); val addr = SignalProtocolAddress(ann, 1); SignalCore.startSessions(a, addr, me, SignalCore.bundles(keys))
        fun sent(words: String, at: Long) = SignalCore.messagesJson(a, addr, me, listOf(3), SignalProtos.contentWithData(SignalProtos.dataMessageBytes(words, at)), at).getJSONArray("messages").getJSONObject(0)
            .let { SignalProtos.Envelope(it.getInt("type"), ann, 1, at, SignalCore.dec(it.getString("content")), null, at + 1, me) }
        val receive = SignalLink::class.java.declaredMethods.first { it.name.startsWith("receive") && it.parameterCount == 2 }.apply { isAccessible = true }
        val one = sent("one", T); receive.invoke(SignalLink, c, one); assertEquals(1, all().size)
        notif("sc-1", "Ann", m("Ann", T, "one"), down = false); round { receive.invoke(SignalLink, c, one) }; assertEquals(1, all().size)      // brought twice, and written: nothing stays beside it
        val two = sent("two", T + 5); notif("sc-1", "Ann", m("Ann", T + 5, "two")); SignalCore.open(ss, me, "+490000", 3, SignalCore.trust(), two)
        round { receive.invoke(SignalLink, c, two) }; assertTrue(all().toString(), all().any { "two" in it }); assertEquals(1, ss.counter("unopened", 0))
    }

    @Test fun theClockAheadAtLinking() { assertTrue(SignalRule.justLinked(T + 5000, T)); assertFalse(SignalRule.justLinked(T + 31_000, T)); assertFalse(SignalRule.justLinked(T, T + 3 * 3_600_000)); assertFalse(SignalRule.justLinked(T, null)) }

    /** When the link connects of itself. */
    @Test fun connectionsKeepApart() {
        val p = SignalRule.Pace(); val s = 1000L
        assertEquals(2 * s, p.next(T, 0, standing = false)); assertEquals(50 * s, p.next(T, T - 10 * s, standing = true)); assertEquals(60 * s, p.next(T, T + 9_999 * s, standing = true))
        assertTrue(p.tooSoon(T, T - 10 * s)); assertFalse(p.tooSoon(T, T - 60 * s)); assertFalse(p.tooSoon(T, T + 9_999 * s))
        assertEquals(listOf(30L, 60, 120, 240, 480, null), List(6) { p.failed(T, null, false)?.div(s) })
        p.fine(); assertEquals(30 * s, p.failed(T, null, false)); assertNull(p.failed(T, null, turnedAway = true))
        p.fine(); assertEquals(600 * s, p.failed(T, 600 * s, false)); assertEquals(599 * s, p.rest(T + s)); assertEquals(599 * s, p.next(T + s, T, standing = true)); assertEquals(600 * s, p.rest(T - 9_999 * s)); assertEquals(0L, p.rest(T + 600 * s))
        assertEquals(90_000L, SignalWords.askedToWait(java.util.concurrent.ExecutionException(org.signal.libsignal.net.RetryLaterException(java.time.Duration.ofSeconds(90))))); assertNull(SignalWords.askedToWait(java.io.IOException("x")))
    }

    // ── any order ───────────────────────────────────────────────────────────

    /** [shut] = the link cannot open it; [kind] = it opens, and is something only Signal shows; [named] = its writer can be told; [cut] = eumessages was ended between opening and writing it. */
    private class Said(val who: String, val group: String?, val at: Long, val text: String, val shut: Boolean, val kind: Boolean, val named: Boolean, val cut: Boolean) {
        val key get() = group?.let { "grp:$it" } ?: "aci:$who"; val place get() = "sc-" + (group ?: who); val whole get() = !shut && !kind && named && !cut
    }

    /**
     * People of the same names, groups of the same name, the same words, clocks that run ahead or behind, notifications that
     * say only a name, connections that drop, messages that would not open, answers and waiting messages written meanwhile.
     */
    @Test fun afterTheLinkHasCaughtUpEveryMessageStandsOnceWhereItBelongs() {
        for (seed in 0 until 400) {
            fresh(); val r = Random(seed); now = T; val calm = seed % 2 == 0      // calm: all the link brings, it can open and show
            val people = listOf("ada", "ada2", "bo", "cy").onEach { ss.setName(it, it.take(3).trimEnd('2').replaceFirstChar(Char::uppercase)) }
            val skew = people.associateWith { listOf(0L, 0L, 1500L, 90_000L, -40_000L).random(r) }; val nameOnly = r.nextInt(3) == 0
            val sent = ArrayList<Said>(); val queue = ArrayDeque<Said>(); val listed = HashMap<String, ArrayList<Incoming>>(); val told = HashMap<Said, Incoming>()
            val answers = ArrayList<String>(); val later = ArrayList<String>(); val read = HashSet<Said>()
            var open: SignalRule.Round? = null
            fun rows(where: String) = store.readableDatabase.rawQuery("SELECT c.key, l.who, m.time, m.text FROM msg m JOIN conv c ON c.id=m.conv LEFT JOIN linked l ON l.msg=m.id WHERE $where", null).use { q -> buildList { while (q.moveToNext()) add("${q.getString(0)} ${q.getString(1)} ${q.getLong(2)} ${q.getString(3)}") } }.sorted()
            fun bring(s: Said) { when {
                s.cut || !s.named -> store.unplaced(s.at)
                s.shut -> { store.unplaced(s.at, s.who); link(s.who, s.at, SignalRule.UNSHOWN, group = s.group) }
                else -> link(s.who, s.at, if (s.kind) SignalRule.UNSHOWN else s.text, group = s.group)
            } }
            fun post(s: Said) {
                val name = ss.person(s.who).second
                val l = listed.getOrPut(s.place) { ArrayList() }; if (r.nextInt(4) == 0) l.clear()      // read on another device
                val m = Incoming(name, if (nameOnly) "New message" else s.text, if (s.at < now) s.at else now, false); l += m
                store.hear(Parsed(s.place, if (s.group != null) "Climbing" else name, s.group != null, true, l.toList()), now); told[s] = m
            }
            fun Said.standsAsTold() = told[this]?.let { t -> rows("c.key='$place'").any { it.endsWith(" ${t.time} ${t.text}") } } == true
            repeat(r.nextInt(5, 40)) {
                now += listOf(0L, 1L, 400L, 30_000L, 700_000L).random(r)
                when (r.nextInt(8)) {
                    0, 1, 2 -> {
                        val who = people.random(r); val at = now + skew[who]!!; fun one(of: Int) = !calm && r.nextInt(of) == 0
                        if (sent.none { it.who == who && it.at == at }) Said(who, if (r.nextInt(3) == 0) listOf("g1", "g2").random(r) else null, at, listOf("ok", "yes", "Reacted ❤️ to “ok”", "happy new year").random(r), one(10), one(10), !one(12), one(12)).let { s ->
                            sent += s; queue += s; if (r.nextInt(5) > 0) post(s)      // (a muted chat shows none)
                            if (open != null && r.nextBoolean()) while (queue.isNotEmpty()) bring(queue.removeFirst())
                        }
                    }
                    3 -> { store.reveal(); read += sent.filter { it.standsAsTold() } }                  // the link did not get there
                    4 -> { open = SignalRule.Round(store); repeat(r.nextInt(3)) { queue.removeFirstOrNull()?.let { s -> bring(s); if (r.nextInt(3) == 0) bring(s) } } }      // dropped midway; some come twice
                    5 -> store.convByKey(SIGNAL, "sc-" + (people + "g1" + "g2").random(r))?.let { c ->
                        if (r.nextBoolean()) "answer ${answers.size}".let { answers += it; store.addOutgoing(c.id, it, now) } else "later ${later.size}".let { later += it; store.addPending(c.id, it, now + 86_400_000) }
                    }
                    else -> { val o = SignalRule.Round(store); while (queue.isNotEmpty()) bring(queue.removeFirst()); o.complete(now); open = o }
                }
            }
            val last = SignalRule.Round(store); while (queue.isNotEmpty()) bring(queue.removeFirst()); last.complete(now)
            assertFalse("seed $seed", store.unsettled())
            assertEquals("seed $seed", sent.filter { it.named && !it.cut }.map { "${it.key} ${it.who} ${it.at} ${if (it.whole) it.text else SignalRule.UNSHOWN}" }.sorted(), rows("c.key LIKE 'aci:%' OR c.key LIKE 'grp:%'"))
            // words that stood here to be read are here still; and what the link could not open is here as it was told
            // (two of one instant, one of them never told of: that alone is not known, docs §S)
            fun alone(s: Said) = sent.none { it !== s && it.at == told[s]!!.time }
            for (s in sent) if (!s.whole && (s in read || s in told && !s.kind && alone(s))) assertTrue("seed $seed: the words of ${s.place} ${s.at - T} are gone", s.standsAsTold())
            // beside the record stand the person's own words, all of them, and nothing else where the link brought all
            assertEquals("seed $seed", answers.sorted(), store.readableDatabase.rawQuery("SELECT text FROM msg WHERE out=1", null).use { q -> buildList { while (q.moveToNext()) add(q.getString(0)) } }.sorted())
            assertEquals("seed $seed", later.sorted(), store.pending().filter { store.conv(it.conv) != null }.map { it.text }.sorted())
            if (calm) assertEquals("seed $seed", 0, rows("c.key LIKE 'sc-%' AND m.out=0").size)
            assertEquals("seed $seed", 0, store.readableDatabase.rawQuery("SELECT COUNT(*) FROM heard", null).use { it.moveToFirst(); it.getInt(0) })
        }
    }
}
