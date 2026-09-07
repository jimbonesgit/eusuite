package com.eumeter.app

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.content.Context
import android.os.ParcelFileDescriptor

/**
 * THE CONSENT GATE on Android's own backup (Jim: "we don't want anything
 * cloud-stored that is not expressly seen and approved by the user first").
 *
 * eumeter's real backup is the record folder eusync carries — every byte of
 * that path is user-chosen. Android's Auto Backup is a SECOND exit: it
 * copies app data to the user's Google account with no prompt the app ever
 * shows. Rather than allowBackup=false (which would also break
 * device-to-device transfer when moving phones), this agent decides per
 * destination:
 *
 *  - DEVICE-TO-DEVICE transfer (new-phone migration): always allowed —
 *    the data moves between the user's own hands, no cloud involved.
 *  - CLOUD backup: only when the user said yes — asked once at first use,
 *    changeable any time in Settings.
 */
class EumeterBackupAgent : BackupAgent() {

    override fun onFullBackup(data: FullBackupDataOutput) {
        val d2d = android.os.Build.VERSION.SDK_INT >= 31 &&
            (data.transportFlags and FLAG_DEVICE_TO_DEVICE_TRANSFER) != 0
        val cloudOk = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CLOUD_OK, false)
        if (d2d || cloudOk) super.onFullBackup(data)
        // else: contribute nothing — the record leaves only through eusync.
    }

    // Key-value hooks are unused under fullBackupOnly, but the base class
    // is abstract — explicit no-ops rather than dead paths.
    override fun onBackup(
        oldState: ParcelFileDescriptor?,
        data: BackupDataOutput?,
        newState: ParcelFileDescriptor?,
    ) = Unit

    override fun onRestore(
        data: BackupDataInput?,
        appVersionCode: Int,
        newState: ParcelFileDescriptor?,
    ) = Unit

    companion object {
        const val PREFS = "android_backup"
        const val KEY_CLOUD_OK = "cloud_ok"
        const val KEY_ASKED = "asked"
    }
}
