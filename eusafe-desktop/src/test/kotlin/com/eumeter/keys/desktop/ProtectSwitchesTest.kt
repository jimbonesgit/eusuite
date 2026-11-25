package com.eumeter.keys.desktop

import com.eumeter.common.EuApps
import com.eumeter.common.FamilySwitches
import com.eumeter.desk.DeskSwitches
import com.eumeter.keys.core.Phrase
import com.eumeter.keys.core.protect.ProtectKeys
import com.eumeter.keys.ui.ProtectRunner
import com.eumeter.keys.ui.ProtectSwitches
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * eumeter's "What is recorded" turns Protect's switches: one per app that can
 * be backed up (named), and carrying — written into the very list the Protect
 * page keeps, and only switched on once the backup keys are on this device.
 */
class ProtectSwitchesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun ask(runner: ProtectRunner, op: String, arg: String? = null, afterOn: () -> Unit = {}): JSONObject =
        DeskSwitches.answer(op, JSONObject().apply { if (arg != null) put("arg", arg) }, ProtectSwitches.offers(runner, afterOn))!!

    @Test fun perAppSwitchesRoundTrip() {
        val askApp = { app: EuApps.App, req: JSONObject, _: Long ->
            if (req.optString("op") == "hello") JSONObject().put("ok", true).put("offers", org.json.JSONArray(
                if (app == EuApps.EUMETER) listOf("backup") else emptyList())) else null
        }
        val data = tmp.newFolder("data")
        val platform = DesktopProtect(data, askApp, isInstalled = { it == EuApps.EUMETER || it == EuApps.EUVIEW }, workRoot = tmp.newFolder("work"))
        val runner = ProtectRunner(platform)

        // only an app that offers a backup is listed (euview doesn't), with its name; then carrying
        val listed = FamilySwitches.decode(ask(runner, FamilySwitches.OP_LIST).getString(FamilySwitches.KEY_JSON))
        assertEquals(listOf(FamilySwitches.State("eumeter", false, "eumeter"), FamilySwitches.State(ProtectSwitches.CARRY, false)), listed)

        // no backup keys on this device yet: nothing is switched on, and the answer says so
        val refused = FamilySwitches.decode(ask(runner, FamilySwitches.OP_SET, "eumeter=on").getString(FamilySwitches.KEY_JSON))
        assertFalse(refused.first { it.id == "eumeter" }.on)

        // with the keys kept: on, in the list the Protect page reads; the first backup is asked for once a destination exists
        platform.saveKeys(ProtectKeys.of(Phrase(ByteArray(32) { 5 })).export())
        var soon = 0
        ask(runner, FamilySwitches.OP_SET, "carry=on")
        val on = FamilySwitches.decode(ask(runner, FamilySwitches.OP_SET, "eumeter=on") { soon++ }.getString(FamilySwitches.KEY_JSON))
        assertTrue(on.first { it.id == "eumeter" }.on)
        assertEquals(1, soon)
        val page = ProtectRunner(DesktopProtect(data, askApp, isInstalled = { it == EuApps.EUMETER }, workRoot = tmp.newFolder("work2")))
        assertTrue(page.state.app("eumeter").on)
        assertTrue(page.state.carry)

        // off at once
        ask(runner, FamilySwitches.OP_SET, "eumeter=off")
        page.reload()
        assertFalse(page.state.app("eumeter").on)
    }
}
