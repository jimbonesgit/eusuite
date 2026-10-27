package com.eumeter.app.data.time

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Android 12+ exact-alarm access, asked THE MOMENT it first matters and
 * never before: saving an armed alarm in the editor, arming one from its
 * panel, moving its time, starting a countdown. The ask itself is one
 * dialog on the home screen (the surface every one of those returns to);
 * this is the single flag every requester raises so the editor's save
 * asks as immediately as a panel tap does (James, 2026-09-23: "permission
 * for alarm wasn't asked immediately"). On Android 13+ the manifest's
 * USE_EXACT_ALARM makes the grant automatic and this ask moot; on 12 it
 * still matters — an INEXACT ring cannot start the ring service from the
 * background (James, 2026-10-27: a silent alarm), so declining is not the
 * harmless choice it was described as. The guard and the alarm screen's
 * own restart now cover that case, but exact is what an alarm should be.
 */
@Singleton
class ExactAlarmAsk @Inject constructor(
    private val timeSignals: TimeSignalScheduler,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) {
    private val _pending = MutableStateFlow(false)
    val pending: StateFlow<Boolean> = _pending.asStateFlow()

    /** Raise the ask if the grant is missing; a no-op once granted. */
    fun requestIfMissing() {
        if (timeSignals.exactGrantMissing()) _pending.value = true
    }

    /** An ALARM was armed: both asks that matter to a ring. */
    fun requestForAlarm() {
        requestIfMissing()
        requestFullScreenIfMissing()
    }

    fun dismiss() { _pending.value = false }

    /**
     * ANDROID 14+: showing an alarm full screen over the lock screen is its
     * own permission, and an app installed outside the Play Store often does
     * not have it — the alarm then only rings, as a plain notification.
     * Asked at the same moments as exact timing.
     */
    private val _fullScreen = MutableStateFlow(false)
    val fullScreenPending: StateFlow<Boolean> = _fullScreen.asStateFlow()
    fun requestFullScreenIfMissing() {
        if (android.os.Build.VERSION.SDK_INT < 34) return
        val mgr = context.getSystemService(android.app.NotificationManager::class.java) ?: return
        if (!mgr.canUseFullScreenIntent()) _fullScreen.value = true
    }
    fun dismissFullScreen() { _fullScreen.value = false }

    /** The on-open check runs once per app launch, not on every return home. */
    @Volatile var checkedOnOpen = false
}
