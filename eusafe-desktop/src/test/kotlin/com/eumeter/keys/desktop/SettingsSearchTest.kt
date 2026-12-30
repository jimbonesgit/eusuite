package com.eumeter.keys.desktop

import com.eumeter.keys.ui.GROUP_DEVICE
import com.eumeter.keys.ui.GROUP_FILL
import com.eumeter.keys.ui.GROUP_LOOK
import com.eumeter.keys.ui.GROUP_MOVING
import com.eumeter.keys.ui.GROUP_RECOVERY
import com.eumeter.keys.ui.GROUP_VAULT
import com.eumeter.keys.ui.SettingsWords
import com.eumeter.look.EuSettingsSearch
import com.eumeter.look.EuSettingsSearch.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * eusafe's grouped settings (F4; eu-look EuSettings): every row that stood on
 * the single page is in a group and can be found, on the phone and the
 * computer, and results come in the groups' own order.
 */
class SettingsSearchTest {
    private val titles = mapOf(
        GROUP_DEVICE to "This phone", GROUP_RECOVERY to "Recovery", GROUP_FILL to "Autofill",
        GROUP_MOVING to "Bring in and export", GROUP_LOOK to "Look", GROUP_VAULT to "This vault",
    )
    private fun entries(words: Map<String, List<com.eumeter.look.EuSetting>>) = words.flatMap { (g, items) ->
        listOf(Entry(g, titles.getValue(g), "", "")) + items.map { Entry(g, titles.getValue(g), it.label, it.words) }
    }
    private val phone = SettingsWords.of("phone", typedOnly = false, quickLabel = "Unlock with fingerprint", fillName = "Autofill", protect = true)
    private val computer = SettingsWords.of("computer", typedOnly = true, quickLabel = "", fillName = "Filling in eubrowser", protect = false)
    private fun find(words: Map<String, List<com.eumeter.look.EuSetting>>, q: String) =
        EuSettingsSearch.find(entries(words), q).map { it.group + "/" + (it.label ?: "") }

    @Test fun theGroupsStandInThePagesOrder() {
        assertEquals(listOf(GROUP_DEVICE, GROUP_RECOVERY, GROUP_FILL, GROUP_MOVING, GROUP_LOOK, GROUP_VAULT), phone.keys.toList())
    }

    @Test fun everyRowOfTheOldPageIsInAGroupOnThePhone() {
        val labels = phone.values.flatten().map { it.label }
        for (row in listOf(
            "PIN or passphrase", "Unlock with fingerprint", "Lock by itself after", "Clear copies after",
            "Your 24 words", "Test your recovery", "The backup folder", "If eusafe itself is gone",
            "Autofill", "Bring in passwords", "Export", "Protect", "Theme", "Tones follow the day and seasons",
            "About this vault", "Password health", "Remembered per site", "Remove eusafe from this phone…",
        )) assertTrue(row, row in labels)
        assertEquals(labels.size, labels.distinct().size)
    }

    @Test fun theComputerHasNoFingerprintAndNoProtectRow() {
        val labels = computer.values.flatten().map { it.label }
        assertTrue("Passphrase" in labels)
        assertEquals(listOf("$GROUP_DEVICE/Start with the computer"), find(computer, "autostart")); assertTrue("the phone starts its apps itself", find(phone, "autostart").isEmpty())
        assertFalse("PIN or passphrase" in labels)
        assertFalse(labels.any { it.contains("fingerprint", ignoreCase = true) })
        assertFalse("Protect" in labels)
        assertTrue("Filling in eubrowser" in labels)
        assertTrue("Remove eusafe from this computer…" in labels)
    }

    @Test fun aSettingIsFoundByItsWordsOrWhatAPersonCallsIt() {
        assertEquals(listOf("$GROUP_DEVICE/Clear copies after"), find(phone, "clipboard"))
        assertEquals(listOf("$GROUP_DEVICE/Unlock with fingerprint"), find(phone, "biometric"))
        assertEquals(listOf("$GROUP_MOVING/Bring in passwords"), find(phone, "bitwarden"))
        assertEquals(listOf("$GROUP_VAULT/Remove eusafe from this phone…"), find(phone, "uninstall"))
        assertEquals(listOf("$GROUP_LOOK/Theme"), find(phone, "dark"))
        assertEquals(listOf("$GROUP_FILL/Filling in eubrowser"), find(computer, "eubrowser fill"))
    }

    @Test fun resultsKeepTheGroupsOrderNeverAToZ() {
        // "24 words": the recovery words before Protect's backups, as the groups stand
        assertEquals(listOf("$GROUP_RECOVERY/Your 24 words", "$GROUP_MOVING/Protect"), find(phone, "24 words"))
    }

    @Test fun aSectionThatIsNotShownIsNotFound() {
        assertTrue(find(phone, "couldn't be read").isEmpty())
        val broken = SettingsWords.of("phone", false, "Unlock with fingerprint", "Autofill", protect = true, problems = true)
        assertEquals(listOf("$GROUP_RECOVERY/Lines that couldn't be read"), find(broken, "couldn't be read"))
        // no way of filling in on this device: no such group's words
        assertTrue(SettingsWords.of("phone", false, "x", fillName = null, protect = false).getValue(GROUP_FILL).isEmpty())
    }
}
