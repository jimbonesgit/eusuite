package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * "Not all photos show if multiple sent together" (Jim, 2026-12-17). WhatsApp names a message's time to the
 * second, and several photos sent together carry the same second, the same sender and the same words ("📷 Photo"):
 * by the old rule (time, sender, text) they were one message, and their pictures were kept under one file name.
 */
class SeveralPicturesTest {
    private data class K(val time: Long, val sender: String, val text: String)
    private val photo = K(1_766_000_000_000, "Ann", "📷 Photo")

    @Test fun threePhotosInOnePostingAreThreeMessages() {
        assertEquals(listOf(0, 1, 2), Landing.fresh(emptyList(), listOf(photo, photo, photo)))
    }

    @Test fun theSamePostingAgainAddsNothing() {
        assertEquals(emptyList<Int>(), Landing.fresh(listOf(photo, photo, photo), listOf(photo, photo, photo)))
    }

    @Test fun aThirdPhotoAfterTwoHeldIsNew() {
        assertEquals(listOf(2), Landing.fresh(listOf(photo, photo), listOf(photo, photo, photo)))
    }

    @Test fun aRepostThatShowsFewerAddsNothing() {
        assertEquals(emptyList<Int>(), Landing.fresh(listOf(photo, photo, photo), listOf(photo)))
    }

    @Test fun eachPictureHasAFileOfItsOwn() {
        val names = (0 until 3).map { InboxService.pictureName("com.whatsapp", "k", photo.time, photo.sender, Landing.nth(listOf(photo, photo, photo), it)) }
        assertEquals(3, names.toSet().size)
        // the first keeps the name it always had: pictures kept before are still found
        assertEquals(InboxService.pictureName("com.whatsapp", "k", photo.time, photo.sender, 0), names[0])
        assertNotEquals(names[0], names[1])
    }
}
