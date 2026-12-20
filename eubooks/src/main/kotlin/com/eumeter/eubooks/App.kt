package com.eumeter.eubooks

import android.app.Application

/** A backup handed back by eusafe is put in place here, before anything of eubooks is opened (eu-seam EuBackup, as euweather's). */
class App : Application() {
    override fun onCreate() {
        com.eumeter.seam.EuBackup.applyPendingRestore(this)
        super.onCreate()
    }
}
