package com.eumeter.keys.desktop

import com.eumeter.common.EuApps
import com.eumeter.common.SealedCarry
import com.eumeter.keys.ui.ProtectPlatform
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Which apps eusafe hands their carry key at an unlock (docs/EUSAFE_PROTECT.md P4; fresh review 2026-12-19): one that
 * wants one, and one that holds one (so a key follows the words when eusafe is recovered with other words); never an
 * app that says neither, never an app not named for a key. Made-up keys only.
 */
class CarryKeyHandTest {
    private class Fake(val says: Map<String, Set<String>>) : ProtectPlatform {
        val handed = ArrayList<String>()
        override val deviceName = "test"
        override fun installed() = emptyList<EuApps.App>()
        override fun offers(app: EuApps.App) = says[app.name]
        override fun openBackup(app: EuApps.App) = error("not asked")
        override fun restoreInto(app: EuApps.App, write: (java.io.OutputStream) -> Unit) = error("not asked")
        override fun carryStore() = error("not asked")
        override fun folderStore(ref: String) = null
        override fun emptyFolder(ref: String) = null
        override fun loadState() = null
        override fun saveState(text: String) {}
        override fun loadKeys() = null
        override fun saveKeys(bytes: ByteArray?) {}
        override fun giveCarryKey(app: EuApps.App, key: ByteArray): Boolean { handed += app.name; return true }
    }

    private val keys = mapOf("eumessages" to ByteArray(32) { 1 }, "euweather" to ByteArray(32) { 2 })

    @Test fun wantedOrHeldIsHandedNothingElse() {
        assertEquals(listOf("eumessages"), Fake(mapOf("eumessages" to setOf(SealedCarry.WANTED))).handCarryKeys(keys))
        // held: handed again, so a new key (other words) replaces the old one at the app
        assertEquals(listOf("eumessages"), Fake(mapOf("eumessages" to setOf(SealedCarry.HAS))).handCarryKeys(keys))
        assertEquals(emptyList<String>(), Fake(mapOf("eumessages" to setOf("hello"))).handCarryKeys(keys))
        assertEquals(emptyList<String>(), Fake(emptyMap()).handCarryKeys(keys))
    }
}
