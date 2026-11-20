package com.eumeter.euclock

import android.app.Application

/**
 * Only one job: a backup handed back by eulock (docs/EULOCK_PROTECT.md) is
 * staged beside the data while euclock runs, and put in place HERE, when the
 * process starts and before the stopwatch book or any setting is read. What
 * it replaces is set aside (eu-restore/before-<time>/), never deleted.
 */
class EuclockApp : Application() {
    override fun onCreate() {
        com.eumeter.seam.EuBackup.applyPendingRestore(this)
        super.onCreate()
    }
}
