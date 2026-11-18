package com.eumeter.eumessages

import android.app.Application

/**
 * Only one job: a backup handed back by eulock (docs/EULOCK_PROTECT.md) is
 * staged beside the data while eumessages runs, and put in place HERE, when the
 * process starts and before any database or setting is opened. What it
 * replaces is set aside (eu-restore/before-<time>/), never deleted.
 */
class App : Application() {
    override fun onCreate() {
        com.eumeter.seam.EuBackup.applyPendingRestore(this)
        super.onCreate()
    }
}
