package com.eumeter.eureferences

import android.app.Application
import android.content.Context
import com.eumeter.seam.EuBackup
import com.eumeter.seam.EuOffers

/** What eureferences offers the family over its door (eu-seam): its library and settings, to eusafe's sealed backups. */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> = emptyList()
    override fun answer(ctx: Context, method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle? = null
    override fun backup(ctx: Context): EuBackup.Source = EuBackup.Source { out -> EuBackup.writeAppData(ctx, out, skipFiles = { it.endsWith(".tmp") }) }
    override fun restore(ctx: Context): EuBackup.Sink = EuBackup.Sink { input -> EuBackup.stageRestore(ctx, input, "eureferences") }
}

/** A backup handed back is put in place as the process starts, before the library is read. */
class ReferencesApplication : Application() {
    override fun onCreate() { EuBackup.applyPendingRestore(this); super.onCreate() }
}
