package com.eumeter.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which Bluetooth settings a click opens: the session's own desktop first, never one desktop assumed. */
class BluetoothSettingsTest {
    private fun on(vararg have: String): (String) -> Boolean = { it in have }

    @Test fun eachDesktopOpensItsOwnPage() {
        assertEquals(listOf("gnome-control-center", "bluetooth"), BluetoothSettings.command("ubuntu:GNOME", on("gnome-control-center", "blueman-manager")))
        assertEquals(listOf("systemsettings", "kcm_bluetooth"), BluetoothSettings.command("KDE", on("systemsettings", "gnome-control-center")))
        assertEquals(listOf("kcmshell5", "kcm_bluetooth"), BluetoothSettings.command("KDE", on("kcmshell5")))
    }

    @Test fun anotherDesktopsPageIsNeverTaken() {
        // GNOME's settings are installed, but the session is Xfce: its page would not be the person's
        assertEquals(listOf("blueman-manager"), BluetoothSettings.command("XFCE", on("gnome-control-center", "blueman-manager")))
        assertNull(BluetoothSettings.command("XFCE", on("gnome-control-center")))
    }

    @Test fun nothingInstalledMeansNoButton() {
        assertNull(BluetoothSettings.command("GNOME", on()))
        assertNull(BluetoothSettings.command(null, on()))
        assertEquals(listOf("blueberry"), BluetoothSettings.command(null, on("blueberry")))
    }
}
