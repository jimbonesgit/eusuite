package com.eumeter.eumessages

import android.app.Application

/**
 * A backup handed back by eusafe (docs/EUSAFE_PROTECT.md) is
 * staged beside the data while eumessages runs, and put in place HERE, when the
 * process starts and before any database or setting is opened. What it
 * replaces is set aside (eu-restore/before-<time>/), never deleted.
 */
class App : Application() {
    override fun onCreate() {
        com.eumeter.seam.EuBackup.applyPendingRestore(this)
        super.onCreate()
        letTheOldBellGo()
        // a Mark all read whose Undo time passed while eumessages was gone goes now (HeldRead)
        HeldRead.resume(this)
        // the person's own WhatsApp backup, looked for every few hours while that switch is on (wabackup/WaBackup)
        runCatching { com.eumeter.eumessages.wabackup.WaBackup.schedule(this) }
        // Settings › Computer › Carry with eusync, while on: the sealed journal follows the store (PhoneCarry)
        runCatching { PhoneCarry.start(this) }
    }

    /**
     * eumeter's bell lived in eumessages 2026-11-18..20 and is euhome's now
     * (every switch in eumeter). Once: its standing line in the shade, its
     * two channels, its history file and its settings go. A do-not-disturb
     * it turned on is put back when the listener binds (InboxService).
     */
    private fun letTheOldBellGo() {
        val prefs = getSharedPreferences("prefs", MODE_PRIVATE)
        if (prefs.getBoolean("oldBellGone", false)) return
        runCatching {
            val nm = getSystemService(android.app.NotificationManager::class.java)
            nm.cancel(Int.MAX_VALUE - 11)
            nm.deleteNotificationChannel("tray_line")
            nm.deleteNotificationChannel("tray_after")
        }
        runCatching { java.io.File(filesDir, "tray.json").delete() }
        prefs.edit().apply {
            for (k in listOf("bellKeep", "bellEmails", "bellOnly", "bellOnlySince", "followRooms", "roomOnlyInBell", "roomHoldName", "traySince")) remove(k)
        }.putBoolean("oldBellGone", true).apply()
    }
}
