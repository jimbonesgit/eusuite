package com.eumeter.keys.ui

import com.eumeter.common.EuApps
import com.eumeter.common.FamilySwitches

/**
 * EUSAFE'S SWITCHES FOR EUMETER'S "WHAT IS RECORDED" (docs/TRACKED.md §4),
 * phone and desktop alike — Settings › Protect's own switches, kept in the
 * same list ([ProtectRunner.update], the very change the Protect page makes):
 *
 *  - one per app that can be backed up (id and name = the app's family name):
 *    is it sealed into eusafe's backups? Turning one on needs eusafe's backup
 *    keys on this device; until eusafe has been unlocked once with Protect in
 *    use there are none, nothing is switched on, and the list says so (it
 *    stays off). Never anything of the vault itself.
 *  - `carry` — "Carry with eusync": the sealed backups also into eusafe's
 *    carry folder, which eusync carries.
 *
 * [afterOn]: what follows a switch turned on (the first backup soon: the
 * phone asks its background job, the desktop runs what is due).
 */
object ProtectSwitches {
    const val CARRY = "carry"

    fun offers(runner: ProtectRunner, afterOn: () -> Unit = {}): List<FamilySwitches.Offer> {
        runner.reload()
        val s = runner.state
        val installed = runCatching { runner.platform.installed() }.getOrDefault(emptyList())
        val apps = ProtectRunner.rowsFor(installed, s).filter { app ->
            val offers = s.app(app.name).offers.takeIf { it.isNotEmpty() } ?: runCatching { runner.platform.offers(app) }.getOrNull().orEmpty()
            s.app(app.name).on || "backup" in offers
        }
        return apps.map { app ->
            FamilySwitches.Offer(app.name, { runner.state.app(app.name).on }, { on -> turn(runner, app, on, afterOn) }, name = app.name)
        } + FamilySwitches.Offer(CARRY, { runner.state.carry }, { on ->
            runner.platform.setCarry(on)
            runner.update { it.copy(carry = on) }
        })
    }

    /** As the Protect page's switch: off at once; on only with the backup keys kept on this device. */
    private fun turn(runner: ProtectRunner, app: EuApps.App, on: Boolean, afterOn: () -> Unit) {
        if (on && runner.keys() == null) return
        runner.update { it.with(app.name) { a -> a.copy(on = on) }.copy(seen = it.seen + app.name) }
        if (on && runner.state.hasDestination()) runCatching(afterOn)
    }
}
