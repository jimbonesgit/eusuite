package com.eumeter.keys

import com.eumeter.keys.fill.FillPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The eighth hostile read (2026-12-26, docs/EUSAFE.md §14.54) on the phone: a page at no name of the web, and where a code link comes in. */
class EighthReaderTest {
    /** A believed browser's page at "localhost" was named `the app "(no name)"`: in the title, the words, Android's own prompt and the line under them. */
    @Test fun aPageAtLocalhostIsAPageAndNotAnApp() {
        val page = "http://localhost"; val chrome = "com.android.chrome"
        assertEquals("localhost, not secure (http)", FillPlan.whereWords(page, chrome, null, false, false, null))
        assertEquals("Fill localhost", FillPlan.title("x", page, false)); assertEquals("To fill localhost, not secure (http)", FillPlan.promptWords(page, chrome, null, false, null))
        assertNull(FillPlan.idLine(page, chrome, false)); assertTrue(FillPlan.numbers(page)); assertFalse("still asked about", FillPlan.tapFills(listOf("http://localhost"), page))
        // an app's own screen is as it was
        assertTrue(FillPlan.whereWords(null, chrome, null, false, false, null).startsWith("the app \"(no name)\""))
    }

    /** Whatever an app hands to eusafe's own screen by naming it, Android keeps none of it: such a start is answered by a clean one (2026-12-27). */
    @Test fun eusafesOwnScreenIsOpenedWithNothingInHand() {
        fun c(action: String? = null, data: Boolean = false, type: String? = null, clip: Boolean = false, id: String? = null, cat: Set<String>? = null, sel: Boolean = false) = MainDoor.clean(action, data, type, clip, id, cat, sel)
        assertTrue(c()); assertTrue("a launcher", c("android.intent.action.MAIN", cat = setOf("android.intent.category.LAUNCHER"))); assertTrue(c(MainActivity.ACTION_SEARCH)); assertTrue(c(MainActivity.ACTION_CODES))
        assertFalse("a link sent by name", c("android.intent.action.VIEW", data = true)); assertFalse("a key in any of the words Android writes down", c("otpauth://totp/x?secret=JBSWY3DP"))
        assertFalse(c(data = true)); assertFalse(c(type = "text/JBSWY3DP")); assertFalse(c(clip = true)); assertFalse(c(id = "JBSWY3DP")); assertFalse(c(cat = setOf("JBSWY3DP"))); assertFalse(c(sel = true))
        // ONLY a clean start at its own task's root goes on; in another's task never, however often and however quickly (the tenth read)
        val go = MainDoor.Answer.GO_ON; val anew = MainDoor.Answer.ANEW; val end = MainDoor.Answer.END
        assertEquals(go, MainDoor.answer(clean = true, root = true, now = 9_000)); assertEquals("a link by name", anew, MainDoor.answer(clean = false, root = true, now = 9_000))
        assertEquals("the first in another's task", anew, MainDoor.answer(clean = true, root = false, now = 10_000))
        for (t in 10_001L..10_010L) for (c in listOf(true, false)) assertEquals("and no ring", end, MainDoor.answer(c, root = false, now = t))
        assertEquals(end, MainDoor.answer(true, false, 15_000)); assertEquals(anew, MainDoor.answer(true, false, 15_001)); assertEquals("its own task is not held up by it", go, MainDoor.answer(true, true, 15_002))
        assertEquals("nor by a clock put back", anew, MainDoor.answer(true, false, 1))
        // before anything of the vault, and gone before the clean one is started
        val all = File("src/main/kotlin/com/eumeter/keys/MainActivity.kt").readText().substringAfter("class MainActivity"); val src = all.substringAfter("override fun onCreate").substringBefore("setContent")
        val gone = src.indexOf("finishAndRemoveTask()"); val start = src.indexOf("startActivity(anew(intent))"); val out = src.indexOf("return", start); val vault = src.indexOf("Held.attach(")
        assertTrue("$gone $start $out $vault", gone in 0 until start && start < out && out < vault && "if (answer != MainDoor.Answer.GO_ON) {" in src && "if (answer == MainDoor.Answer.ANEW) startActivity" in src)
        // and the same where it runs already: a clean start follows, before anything of what came is read
        val late = all.substringAfter("override fun onNewIntent").substringBefore("private fun anew"); assertTrue(late, late.indexOf("if (!MainDoor.clean(intent)) { startActivity(anew(intent)); return }") in 0 until late.indexOf("takeDoor(intent)"))
        assertTrue("nothing of what came goes on", "Intent(this, MainActivity::class.java).setAction(came?.action?.takeIf { it == ACTION_SEARCH || it == ACTION_CODES }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)" in all)
    }

    /** A code link is taken by a screen of its own that is not among the recent apps, and once. */
    @Test fun aCodeLinkComesInWhereAndroidKeepsNothingOfIt() {
        val m = File("src/main/AndroidManifest.xml").readText(); val door = m.substringAfter("android:name=\".CodeActivity\"").substringBefore("</activity>")
        for (w in listOf("android:excludeFromRecents=\"true\"", "android:noHistory=\"true\"", "android:taskAffinity=\"\"", "android:scheme=\"otpauth\"")) assertTrue(w, w in door)
        assertFalse("eusafe's own screen takes none", "android:scheme" in m.substringAfter("android:name=\".MainActivity\"").substringBefore("</activity>"))
        CodeDoor.leave("otpauth://totp/x?secret=JBSWY3DPEHPK3PXP", "a link", 5); assertEquals("a link", CodeDoor.take(6)!!.second); assertNull("once", CodeDoor.take(7))
        CodeDoor.leave("otpauth://totp/x?secret=JBSWY3DPEHPK3PXP", "a link", 5); assertNull("not on a later day", CodeDoor.take(6 + CodeDoor.KEPT_MS)); assertNull("and gone by then", CodeDoor.take(6))
        val src = File("src/main/kotlin/com/eumeter/keys/MainActivity.kt").readText().substringAfter("class CodeActivity").substringBefore("\n}\n")
        assertTrue("finishAndRemoveTask()" in src && "FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY" in src && "putExtra" !in src)
        // it answers nobody, keeps nothing, writes no log, and never touches the vault or shows a thing
        for (w in listOf("setResult", "onSaveInstanceState", "Log.", "println", "setContent", "Held.", "Vaults", "extras", "sendBroadcast")) assertFalse(w, w in src)
        assertEquals("one screen is started, eusafe's own, with nothing in hand", 1, src.split("startActivity(").size - 1)
        assertTrue("startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))" in src)
    }
}
