package com.eumeter.app.domain.usecase

import android.content.Context
import com.eumeter.app.data.local.SettingsDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * WHEN CARRYING HAS STOPPED, GO AND START IT (Jim: "open eusync from
 * eumeter... so it's not really remaining a background app at all").
 *
 * eusync is meant to be set up once and then forgotten, which puts it in the
 * exact profile Android is most willing to shut down: a background app the
 * user never opens. A force-stop — a swipe in Settings, or one of the
 * aggressive "cleaner" tools some OEM ROMs ship — clears its scheduled work
 * AND blocks every broadcast to it, including the one that would heal the
 * schedule. From that moment nothing carries anything, and nothing says so.
 *
 * The reliable cure for a stopped app is to LAUNCH it: that clears the
 * stopped flag, runs its onCreate, and re-asserts its schedule. So when
 * eumeter can see that the record has been written and not carried for a
 * long time, it opens eusync — which syncs, and bounces straight back here.
 *
 * THE RULES THAT KEEP THIS FROM BEING OBNOXIOUS:
 *
 *  - ONLY FROM THE FOREGROUND. Android 10+ blocks background activity starts
 *    outright, so a launch attempted from a worker or receiver would fail
 *    silently anyway. It is called from the one place eumeter is certainly
 *    on screen: returning to the app.
 *  - ONLY WHEN GENUINELY OVERDUE. Taking over the screen is a real cost, so
 *    the bar is a record that has gone [STALE_MS] without being carried —
 *    days, not minutes. Ordinary lag never triggers it.
 *  - NEVER MID-USE. It runs at the moment you arrive, before you have begun
 *    doing anything, and never while you are in the middle of something.
 *  - AT MOST ONCE A DAY, so a genuinely broken setup (no account, no folder)
 *    cannot turn into a launch on every single app open.
 */
@Singleton
class EusyncRevivalUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsDataStore,
) {

    private companion object {
        /** Written but not carried for this long = something is wrong. */
        const val STALE_MS = 3L * 24 * 60 * 60_000L

        /** Never bounce more often than this, however broken things look. */
        const val MIN_GAP_MS = 24 * 60 * 60_000L

        const val PREFS = "eusync_revival"
        const val KEY_LAST = "lastRevivedAt"
    }

    /**
     * Launch eusync if carrying looks stopped. Returns true if it was
     * launched, so the caller can say what happened.
     *
     * MUST be called with eumeter in the foreground.
     */
    suspend fun reviveIfStalled(): Boolean {
        // Nothing to carry to, nothing to revive.
        if (settings.storageFolderUri.first() == null) return false

        val status = context.getSharedPreferences("eusync_status", Context.MODE_PRIVATE)
        // The last carry that SUCCEEDED (okAt); older installs only have
        // the last report at all.
        val lastCarry = status.getLong("okAt", status.getLong("at", 0L))
        // Never carried at all is NOT stale — it is unconfigured, and
        // hijacking the screen of someone who has not finished setting up
        // says nothing useful. eusync's own welcome flow owns that case.
        if (lastCarry <= 0L) return false

        val lastWrite = settings.lastRecordWriteAt.first()
        // Nothing has been written since the last carry: everything eumeter
        // has is already over there. A quiet phone is not a broken one.
        if (lastWrite <= lastCarry) return false

        val now = System.currentTimeMillis()
        if (now - lastCarry < STALE_MS) return false

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (now - prefs.getLong(KEY_LAST, 0L) < MIN_GAP_MS) return false

        val intent = context.packageManager
            .getLaunchIntentForPackage("com.eumeter.eusync") ?: return false
        // Tell eusync WHY it was opened, so it can carry and hand the screen
        // straight back instead of sitting there waiting to be read.
        intent.putExtra("eusync_revive", true)
        return runCatching {
            context.startActivity(intent)
            prefs.edit().putLong(KEY_LAST, now).apply()
            true
        }.getOrDefault(false)
    }
}
