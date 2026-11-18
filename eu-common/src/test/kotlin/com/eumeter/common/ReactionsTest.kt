package com.eumeter.common

import com.eumeter.common.Reactions.Row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReactionsTest {

    private fun r(text: String): Reactions.Reaction = Reactions.detect(text).also { assertNotNull("should read as a reaction: $text", it) }!!
    private fun none(text: String) = assertNull("should stay a message: $text", Reactions.detect(text))

    // ── real-world phrasings ────────────────────────────────────────────────

    @Test fun whatsAppAndSignalEnglish() {
        r("Reacted 👍 to \"see you at 6\"").let { assertEquals("👍", it.emoji); assertEquals("see you at 6", it.quote); assertNull(it.who) }
        r("Reacted ❤️ to: “see you at 6”").let { assertEquals("❤️", it.emoji); assertEquals("see you at 6", it.quote) }
        r("Reacted 😂 to your message").let { assertEquals(true, it.mine); assertNull(it.quote) }
        r("Reacted 👍 to a photo").let { assertTrue(it.media); assertNull(it.mine) }
        r("Reacted 🙏🏽 to \"thanks so much for…").let { assertEquals("🙏🏽", it.emoji); assertEquals("thanks so much for…", it.quote) }
        r("Reacted with 🔥 to \"the new place\"").let { assertEquals("🔥", it.emoji) }
    }

    @Test fun namedReactorsTelegramMessengerInstagram() {
        r("Anna reacted ❤️ to your message").let { assertEquals("Anna", it.who); assertEquals(true, it.mine) }
        r("Anna reacted 👍 to your message \"hi there\"").let { assertEquals("hi there", it.quote); assertEquals(true, it.mine) }
        r("Mum reacted ❤ to your message: \"home by 8\"").let { assertEquals("❤", it.emoji); assertEquals("home by 8", it.quote) }
        r("Anna Maria Lopez reacted 😮 to your photo").let { assertEquals("Anna Maria Lopez", it.who); assertTrue(it.media) }
        r("Anna reacted to your message with 😆").let { assertEquals("😆", it.emoji); assertEquals("Anna", it.who) }
        r("Anna reacted 👍").let { assertEquals("Anna", it.who); assertNull(it.quote) }
    }

    @Test fun theirOwnReactionFromAnotherDevice() {
        r("You reacted 👍 to \"ok\"").let { assertTrue(it.you); assertNull(it.who) }
    }

    @Test fun iMessageTapbacks() {
        r("Liked \"see you at 6\"").let { assertEquals("👍", it.emoji); assertEquals("see you at 6", it.quote) }
        r("Loved “dinner?”").let { assertEquals("❤️", it.emoji) }
        r("Laughed at \"he did what\"").let { assertEquals("😂", it.emoji) }
        r("Emphasized \"tomorrow at 9\"").let { assertEquals("‼️", it.emoji) }
        r("Questioned \"tomorrow at 9\"").let { assertEquals("❓", it.emoji) }
        r("Disliked \"rain again\"").let { assertEquals("👎", it.emoji) }
        r("Loved an image").let { assertEquals("❤️", it.emoji); assertTrue(it.media) }
        r("Liked a photo").let { assertTrue(it.media) }
        r("Anna liked your message").let { assertEquals("Anna", it.who); assertEquals(true, it.mine) }
    }

    @Test fun takenBack() {
        r("Removed a like from \"see you at 6\"").let { assertTrue(it.removed); assertEquals("👍", it.emoji); assertEquals("see you at 6", it.quote) }
        r("Removed a heart from “dinner?”").let { assertTrue(it.removed); assertEquals("❤️", it.emoji) }
        r("Removed 👍 from \"ok\"").let { assertTrue(it.removed); assertEquals("👍", it.emoji) }
    }

    @Test fun otherLanguages() {
        r("Hat mit 👍 auf „bis morgen“ reagiert").let { assertEquals("👍", it.emoji); assertEquals("bis morgen", it.quote) }
        r("Anna hat mit ❤️ auf deine Nachricht reagiert").let { assertEquals("Anna", it.who); assertEquals(true, it.mine) }
        r("Reagierte mit 😂 auf: „was für ein Tag“").let { assertEquals("was für ein Tag", it.quote) }
        r("A réagi par 👍 à « à demain »").let { assertEquals("à demain", it.quote) }
        r("Anna a réagi à votre message par ❤️").let { assertEquals(true, it.mine); assertEquals("Anna", it.who) }
        r("Reaccionó con 👍 a \"nos vemos\"").let { assertEquals("nos vemos", it.quote) }
        r("Reaccionó a tu mensaje con 😂").let { assertEquals(true, it.mine) }
        r("Reagiu com ❤️ a \"até já\"").let { assertEquals("até já", it.quote) }
        r("Reagiu à sua mensagem com 👍").let { assertEquals(true, it.mine) }
        r("Ha reagito con 👍 a \"a domani\"").let { assertEquals("a domani", it.quote) }
        r("Heeft gereageerd met 👍 op \"tot morgen\"").let { assertEquals("tot morgen", it.quote) }
        r("Reageerde 😂 op je bericht").let { assertEquals(true, it.mine) }
        r("Отреагировала 👍 на ваше сообщение").let { assertEquals(true, it.mine) }
        r("A aimé « à demain »").let { assertEquals("👍", it.emoji) }
        r("Le encantó \"la foto\"").let { assertEquals("❤️", it.emoji) }
        r("Curtiu \"bom dia\"").let { assertEquals("👍", it.emoji) }
    }

    // ── false-positive guards ───────────────────────────────────────────────

    @Test fun ordinaryMessagesStayMessages() {
        none("I liked the movie")
        none("Liked it a lot")
        none("Liked \"Dune\" a lot, you should watch it")
        none("Loved it!")
        none("Loved the photo you sent")
        none("He reacted badly to the news")
        none("lol I reacted 😂 to that")
        none("she reacted 😂 when she saw it")
        none("Reacted badly")
        none("Liked")
        none("Gefällt mir")
        none("I reacted ❤️ to your message")
        none("Removed the old files from the drive")
        none("see you at 6")
        none("")
    }

    @Test fun emojiTest() {
        assertTrue(Reactions.isEmoji("👍")); assertTrue(Reactions.isEmoji("❤️")); assertTrue(Reactions.isEmoji("👍🏽")); assertTrue(Reactions.isEmoji("‼️"))
        assertFalse(Reactions.isEmoji("ok")); assertFalse(Reactions.isEmoji("!!")); assertFalse(Reactions.isEmoji("")); assertFalse(Reactions.isEmoji("a👍"))
    }

    // ── which message it is about ───────────────────────────────────────────

    private val chat = listOf(
        Row(1, "see you at 6", out = true, time = 1_000),
        Row(2, "great, where?", out = false, time = 2_000),
        Row(3, "[picture]", out = true, time = 3_000, media = true),
        Row(4, "the usual place by the river, the one with the blue door", out = true, time = 4_000),
        Row(5, "ok", out = false, time = 5_000),
    )

    @Test fun quoteFindsItsMessage() {
        assertEquals(1L, Reactions.target(r("Reacted 👍 to \"see you at 6\""), false, 6_000, chat))
        // apps cut long quotes short
        assertEquals(4L, Reactions.target(r("Reacted ❤️ to \"the usual place by the river…\""), false, 6_000, chat))
        // a quote that matches nothing points at nothing: shown as a line, never under the wrong message
        assertNull(Reactions.target(r("Reacted 👍 to \"something else entirely\""), false, 6_000, chat))
    }

    @Test fun withoutQuoteTheSideDecides() {
        // their reaction, to "your message": the person's newest
        assertEquals(4L, Reactions.target(r("Reacted 😂 to your message"), false, 6_000, chat))
        // a photo: the newest picture on that side
        assertEquals(3L, Reactions.target(r("Loved an image"), false, 6_000, chat))
        // the person's own reaction (from another device): the other side's newest
        assertEquals(5L, Reactions.target(r("Reacted 👍"), true, 6_000, chat))
        assertNull(Reactions.target(r("Reacted 👍"), false, 6_000, emptyList()))
    }

    @Test fun resolveAllSkipsReactionsAsTargets() {
        val rows = chat + Row(6, "Reacted 👍 to \"ok\"", out = true, time = 6_000) + Row(7, "Reacted ❤️ to your message", out = false, time = 7_000)
        val m = Reactions.resolveAll(rows)
        assertEquals("👍" to 5L, m[6])
        assertEquals("❤️" to 4L, m[7])
        assertEquals(2, m.size)
    }

    @Test fun chipsKeepEachPersonsLatest() {
        val g = listOf(
            Reactions.Given("Anna", "👍", false, 1), Reactions.Given("Ben", "👍", false, 2),
            Reactions.Given("Anna", "❤️", false, 3), Reactions.Given("Ben", "👍", true, 4), Reactions.Given("You", "👍", false, 5),
        )
        assertEquals(listOf(Reactions.Chip("❤️", listOf("Anna")), Reactions.Chip("👍", listOf("You"))), Reactions.chips(g))
        assertEquals("You", Reactions.given("Reacted 👍 to \"ok\"", "", out = true, time = 1)!!.who)
        assertEquals("Anna", Reactions.given("Anna reacted 👍", "Family", out = false, time = 1)!!.who)
        assertEquals("Ben", Reactions.given("Reacted 👍", "Ben", out = false, time = 1)!!.who)
        assertNull(Reactions.given("hello", "Ben", out = false, time = 1))
    }
}
