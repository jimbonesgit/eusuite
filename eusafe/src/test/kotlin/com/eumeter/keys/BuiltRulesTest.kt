package com.eumeter.keys

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * RULES THAT LIVE IN THE SOURCE AND THE MANIFEST, READ AS TEXT (2026-12-24, docs/EUSAFE.md §14.45), so that a new box
 * or a new component cannot quietly forget them:
 *  - every box that hides what is typed tells the keyboard it is a password's (it then learns and suggests nothing);
 *  - only the launcher screen and the three services Android binds are open to other apps, each service behind
 *    Android's own permission; no screen has a task of the app's name another app could join; nothing is backed up.
 */
class BuiltRulesTest {
    private val module = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "eusafe/src/main/AndroidManifest.xml").isFile }
    private fun sources() = listOf(File(module, "eusafe/src/main/kotlin"), File(module, "eusafe-ui/kotlin")).flatMap { d -> d.walkTopDown().filter { it.extension == "kt" }.toList() }

    @Test fun everyBoxThatHidesItsTextIsASecretToTheKeyboard() {
        val dots = Regex("""PasswordVisualTransformation\(\)|HiddenWords""")
        var seen = 0
        for (f in sources()) {
            val lines = f.readLines()
            lines.forEachIndexed { i, line ->
                if (line.trimStart().startsWith("import ") || line.trimStart().startsWith("*") || line.trimStart().startsWith("//") || !dots.containsMatchIn(line)) return@forEachIndexed
                if (Regex("""(val|object) HiddenWords""").containsMatchIn(line)) return@forEachIndexed
                seen++
                // the same call (a few lines around) names a password's keyboard: secretKeys, or the type itself
                val around = lines.subList(maxOf(0, i - 4), minOf(lines.size, i + 12)).joinToString("\n")
                assertTrue("${f.name}:${i + 1} hides what is typed but its keyboard is an ordinary one (use SecretBox, eusafe-ui Unlock.kt)",
                    "secretKeys(" in around || "KeyboardType.Password" in around || "KeyboardType.NumberPassword" in around)
            }
        }
        assertTrue("the boxes were found at all: $seen", seen >= 4)
        // and Material's own box is not used for a secret behind the shared one's back
        for (f in sources()) assertFalse("${f.name} hides text in a plain OutlinedTextField",
            Regex("""(?<![A-Za-z.])OutlinedTextField\([^\n]*PasswordVisualTransformation""").containsMatchIn(f.readText()))
    }

    @Test fun onlyWhatAndroidMustReachIsOpenAndNothingIsBackedUp() {
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(module, "eusafe/src/main/AndroidManifest.xml"))
        fun attr(e: org.w3c.dom.Element, name: String) = e.getAttribute("android:$name")
        val app = doc.getElementsByTagName("application").item(0) as org.w3c.dom.Element
        assertEquals("false", attr(app, "allowBackup")); assertEquals("false", attr(app, "fullBackupContent")); assertTrue(attr(app, "dataExtractionRules").isNotEmpty())
        val open = HashMap<String, String>()
        for (tag in listOf("activity", "service", "receiver", "provider", "activity-alias")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as org.w3c.dom.Element
                if (e.parentNode !== app) continue
                // (a component with an intent filter and no word of its own would be open by default on old Androids: every one says)
                if (e.getElementsByTagName("intent-filter").length > 0) assertTrue("${attr(e, "name")} has a filter and does not say whether it is open", attr(e, "exported").isNotEmpty())
                if (attr(e, "exported") == "true") open[attr(e, "name")] = attr(e, "permission")
                if (tag == "activity") assertTrue("${attr(e, "name")}: a task of the app's own name can be joined by another app's screen",
                    e.hasAttribute("android:taskAffinity") && attr(e, "taskAffinity").isEmpty())
            }
        }
        assertEquals(mapOf(
            ".MainActivity" to "",
            ".CodeActivity" to "",   // a one-time-code link's own way in, decided and argued in docs/EUSAFE.md §14.54
            ".fill.FillService" to "android.permission.BIND_AUTOFILL_SERVICE",
            ".LockTileService" to "android.permission.BIND_QUICK_SETTINGS_TILE",
            ".passkey.PasskeyProviderService" to "android.permission.BIND_CREDENTIAL_PROVIDER_SERVICE",
        ), open)
        // (these five are the SOURCE's; the built app has two more, brought by the family door and WorkManager: the
        // written list eusafe/exported.allow, judged on the built file by check-apk-permissions.py --exported; §14.46)
        // no internet, in the source at least (the built file is read by scripts/release/check-apk-permissions.py)
        val uses = doc.getElementsByTagName("uses-permission")
        for (i in 0 until uses.length) assertFalse("INTERNET" in (uses.item(i) as org.w3c.dom.Element).getAttribute("android:name"))
    }
}
