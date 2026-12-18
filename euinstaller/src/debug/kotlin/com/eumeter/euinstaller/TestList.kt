package com.eumeter.euinstaller

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.eumeter.euinstaller.core.Family

/**
 * A DEBUG BUILD ONLY: points euinstaller at a list served to the emulator by the test computer
 * (euinstaller/tests/e2e.sh), and back:
 *   adb shell am broadcast -n com.eumeter.euinstaller/.TestList --es url http://10.0.2.2:<port>/eu-index.json
 *   adb shell am broadcast -n com.eumeter.euinstaller/.TestList            (back to the public list)
 * --ez auto false|true also switches "Update by itself" (the test steps one at a time; the daily check runs as soon as
 * it is set, which would otherwise race them).
 */
class TestList : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val url = intent.getStringExtra("url")
        val store = Store(ctx)
        store.testList = url?.takeIf { it.startsWith(Family.TEST_HOST) }
        store.lastPublished = null
        if (intent.hasExtra("auto")) { store.auto = intent.getBooleanExtra("auto", true); Updater.schedule(ctx) }
        resultData = store.testList ?: "public"
    }
}
