package com.eumeter.euclock

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel

/**
 * What stands between euclock's OWN ring and the person (only without
 * eumeter, or for what eumeter didn't take: with eumeter, eumeter rings and
 * these are its to hold).
 *
 * Before 2026-11-22 a refused notification ask was remembered for good and
 * the only trace was one line in Settings: an alarm sat in the list looking
 * armed while its ring could not show over the lock screen. Now the Alarms
 * and Timers tabs say so, at the top, for as long as it is true, with the
 * one Android switch that mends it. Nothing in the ring path reads this: it
 * only tells.
 */
internal object RingHealth {
    data class Gap(val words: String, val fix: Intent)

    fun gaps(ctx: Context): List<Gap> {
        val out = ArrayList<Gap>()
        val pkg = Uri.fromParts("package", ctx.packageName, null)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val refused = Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (refused || nm?.areNotificationsEnabled() == false) out += Gap(
            "Android isn't letting euclock show notifications, so an alarm or timer can't show when it rings.",
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName),
        )
        if (Build.VERSION.SDK_INT in 31..32 &&
            runCatching { ctx.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() }.getOrNull() == false
        ) out += Gap(
            "Android isn't letting euclock ring at an exact time: an alarm may come minutes late.",
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg),
        )
        if (Build.VERSION.SDK_INT >= 34 && nm != null && !nm.canUseFullScreenIntent()) out += Gap(
            "A ringing alarm can't open over the lock screen: it would only be a notification.",
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg),
        )
        if (Build.VERSION.SDK_INT >= 28 &&
            runCatching { ctx.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted }.getOrNull() == true
        ) out += Gap(
            "Android is restricting euclock in the background: an alarm may not ring at all.",
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg),
        )
        return out
    }
}

/** The standing word at the top of Alarms and Timers while anything in [RingHealth.gaps] is true; nothing otherwise. */
@Composable
internal fun RingHealthBanner() {
    val ctx = LocalContext.current
    var gaps by remember { mutableStateOf(RingHealth.gaps(ctx)) }
    // read again on every return: the switch is flipped in Android's settings, not here
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) gaps = RingHealth.gaps(ctx)
        }
        lifecycle.addObserver(watch)
        onDispose { lifecycle.removeObserver(watch) }
    }
    val gap = gaps.firstOrNull() ?: return
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp)).background(c.errorContainer).padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(gap.words, style = MaterialTheme.typography.bodyMedium, color = c.onErrorContainer)
        TextButton(
            onClick = {
                runCatching { ctx.startActivity(gap.fix.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure {
                    // a phone without that exact page: the app's own page in Android's settings has every switch
                    runCatching {
                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            },
            contentPadding = PaddingValues(0.dp),
        ) { EuLabel(if (gaps.size > 1) "Fix in Android's settings (1 of ${gaps.size})" else "Fix in Android's settings") }
    }
}
