package com.eumeter.keys

import com.eumeter.keys.fill.EarlyEnter
import com.eumeter.keys.fill.EarlyEnter.Do
import com.eumeter.keys.fill.FillPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * THE UNLOCK FIRST, THE REST BEHIND IT (2026-12-27, docs/EUSAFE.md §14.58). The order of what happens when another app asks for eusafe: the
 * seal, the card, and only then the reading of the asking screen; and nothing of the vault before that reading is judged. No Android runs here, so
 * the order is read from the source, and what is decided from plain values.
 */
class UnlockFirstTest {
    private val src = File("src/main/kotlin/com/eumeter/keys/fill/FillActivity.kt").readText().lines().filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") || it.trimStart().startsWith("/*") }.joinToString("\n")
    private val create = src.substringAfter("override fun onCreate").substringBefore("private fun changed()")
    private fun at(s: String, inside: String = create) = inside.indexOf(s).also { assertTrue("not there: $s", it >= 0) }

    @Test fun theCardWaitsNeitherForTheOtherAppsScreenNorForTheRecord() {
        for (slow in listOf("FormParser.parse", "getParcelableExtra", "Apps.read", "isBrowser", "wordsOf", "loadDevice")) assertFalse("$slow stands before the card", slow in create)
        assertTrue("read off the drawing thread", "withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { judge(who) }" in create)
        assertTrue("drawn while the record is read", "LockModel.Screen.Locked, LockModel.Screen.Loading -> UnlockCard(" in create)
        // the seal is judged before anything is drawn, and a false one draws nothing
        assertTrue(at("FillSeal.read(") < at("changed(); return") && at("changed(); return") < at("FillOpen.attach(") && at("FillOpen.attach(") < at("setContent {"))
        // and other apps' windows are off the screen before the box is there
        assertTrue(at("Obscured.hide(this)") < at("FillSeal.read("))
    }

    @Test fun nothingOfTheVaultBeforeTheScreenIsJudged() {
        // every way out of the vault stands behind the verdict: what is matched as it comes, what is decided, what is drawn
        val open = create.substringAfter("LockModel.Screen.Open -> if (j != null)")
        assertTrue("the sheets", open != create); assertTrue("the decision", "if (open && j != null && stage == null)" in create)
        val first = at("FillOffers."); assertTrue("the tap of a login's line", at("if (v == null)") < first)
        assertEquals("one place the verdict comes from", 1, Regex("judged = ").findAll(src).count())
        // a screen that is not the one asked about: what was opened for it is locked, it is said, and nothing is answered
        val no = create.substringAfter("if (v == null)").substringBefore("return@launch"); assertTrue(no, "own.lock()" in no && "changed()" in no && "answer(" !in no)
        val judge = src.substringAfter("private fun judge(").substringBefore("private class Judged(")
        assertTrue("held against the seal both ways", "who.isFor(it.form) && again != null && who.isFor(again)" in judge && "!it.isEmpty && who.isFor(it)" in judge && ".takeIf { !it.formsGone }" in judge)
    }

    /** Android's own prompt covers the card and cannot be corrected: at once only where the seal names the page, else when the asker is judged. */
    @Test fun theFingerIsAskedForAtOnceOnlyForAPageTheSealVouchesFor() {
        assertEquals("shop.example.com", FillPlan.sealedPage("wshop.example.com"))
        for (other in listOf("", "u", "cshop.example.com", "w")) assertNull(other, FillPlan.sealedPage(other))
        assertTrue("fingerMay = page != null || j != null" in create)
        val card = src.substringAfter("private fun UnlockCard("); assertTrue("if (ready && finger && fingerMay) model.askQuick()" in card && "enabled = ready && fingerMay && !model.busy" in card)
        assertFalse("no second way round it", "unlockQuick(" in card.substringBefore("private fun SuggestedCard("))
    }

    @Test fun thePasskeySheetNamesTheAskerBeforeTheRecordIsReadAndBeforeTheFinger() {
        val s = File("src/main/kotlin/com/eumeter/keys/passkey/PasskeyActivity.kt").readText().substringAfter("setContent {").substringBefore("private fun read()")
        val intro = s.indexOf("LockModel.Screen.Loading || (model.screen == LockModel.Screen.Locked && !told) -> Intro(errand)"); val lock = s.indexOf("LockModel.Screen.Locked -> LockedScreen(model)")
        assertTrue("$intro $lock", intro in 0 until lock); assertTrue("a refusal first of all", s.indexOf("errand is Errand.Refused ->") in 0 until intro)
    }

    @Test fun anEarlyEnterIsKeptAndTriedOnce() {
        assertEquals(Do.WAIT, EarlyEnter.pressed(empty = false, ready = false, busy = false)); assertEquals(Do.WAIT, EarlyEnter.pressed(empty = false, ready = false, busy = true))
        assertEquals(Do.NOTHING, EarlyEnter.pressed(empty = true, ready = false, busy = false)); assertEquals(Do.TRY, EarlyEnter.pressed(empty = false, ready = true, busy = false)); assertEquals(Do.NOTHING, EarlyEnter.pressed(empty = false, ready = true, busy = true))
        assertEquals(Do.TRY, EarlyEnter.settled(waited = true, typed = true)); assertEquals("digits alone are no try", Do.NOTHING, EarlyEnter.settled(waited = false, typed = true))
        assertEquals("no PIN opens eusafe here: gone, not tried", Do.FORGET, EarlyEnter.settled(waited = true, typed = false))
        assertTrue("once", "val was = waits; waits = false;" in src)
    }
}
