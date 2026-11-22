package com.eumeter.seam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "eu apps should always get a direct route to grid. if eumeter isnt home
 * app, there should be add to eumeter as well as add to home" (Jim,
 * 2026-11-22). Which items every family app's menu shows.
 */
class EuPinTest {
    private fun labels(home: Boolean, eumeter: Boolean, eumeterIsHome: Boolean) = EuPin.waysFor(home, eumeter, eumeterIsHome).map { it.label }

    @Test fun eumeterAsTheHomeAppIsOneItemAsBefore() {
        assertEquals(listOf("Put on home"), labels(home = true, eumeter = true, eumeterIsHome = true))
        assertEquals(EuPin.Route.HOME, EuPin.waysFor(true, true, true).single().route)
    }

    @Test fun eumeterInstalledButAnotherLauncherIsHomeGivesBothRoutes() {
        val ways = EuPin.waysFor(homeTakesPins = true, eumeterTakesLinks = true, eumeterIsHome = false)
        assertEquals(listOf("Add to eumeter", "Add to home"), ways.map { it.label })
        assertEquals(listOf(EuPin.Route.EUMETER, EuPin.Route.HOME), ways.map { it.route })
        // a launcher that takes no pin requests: eumeter's grid is still one tap away
        assertEquals(listOf("Add to eumeter"), labels(home = false, eumeter = true, eumeterIsHome = false))
    }

    @Test fun withoutEumeterItIsTheLaunchersShortcutOrNothing() {
        assertEquals(listOf("Put on home"), labels(home = true, eumeter = false, eumeterIsHome = false))
        assertTrue(labels(home = false, eumeter = false, eumeterIsHome = false).isEmpty())
        assertTrue(labels(home = false, eumeter = true, eumeterIsHome = true).isEmpty())
    }
}
