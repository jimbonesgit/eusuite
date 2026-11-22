package com.eumeter.app.widget

import android.content.pm.LauncherApps
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.eumeter.app.ui.theme.EumeterTheme
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.seam.EuPin
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetSpec

/**
 * "PUT ON HOME" FOR A THING, ANSWERED (2026-11-18; docs/INTEGRATION.md §3.1).
 * Any app on the phone can ask the home app to pin a shortcut — a person, a
 * place, a playlist, a site. Android passes the ask to the home app's
 * activity for CONFIRM_PIN_SHORTCUT, as it passes widgets to
 * PinWidgetActivity. This is that activity, built the same way: it asks the
 * person once (the ask comes from another app, so it is never taken as
 * given), accepts, and leaves the tile for the home to place on the page
 * being looked at (PinInbox).
 *
 *  - A FAMILY app's shortcut carries its `eu://` link (eu-seam's EuPin puts
 *    it in the shortcut's extras): it becomes a LINK tile, which every
 *    device opens in its own copy of that app.
 *    One exception, eutime's link to an alarm, timer or reminder that is
 *    a metric of this record: the home puts that metric's OWN tile there
 *    (HomeViewModel.placePinned) — the same timer, its acts on its face.
 *  - Anyone else's becomes a SHORTCUT tile, started the way a launcher
 *    starts one, on this phone only.
 *
 * No permission is added: Android sends the request to the home app as such.
 */
class PinShortcutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val apps = getSystemService(LauncherApps::class.java)
        val req = runCatching { apps?.getPinItemRequest(intent) }.getOrNull()
        val info = req?.takeIf { it.isValid && it.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT }?.shortcutInfo
        if (req == null || info == null) { finish(); return }
        if (savedInstanceState != null) return

        val pkg = info.`package`
        val label = (info.shortLabel ?: info.longLabel)?.toString()?.takeIf { it.isNotBlank() } ?: "Shortcut"
        val app = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
        // A family link only from a family app: another app can't dress itself as one.
        val link = info.extras?.getString(EuPin.EXTRA_LINK)
            ?.let { EuLink.parse(it) }
            ?.takeIf { EuApps.byPackage(pkg)?.name == it.app }
        val spec = if (link != null)
            WidgetSpec(WidgetKind.LINK, packageName = pkg, url = link.copy(label = link.label ?: label).format())
        else
            WidgetSpec(WidgetKind.SHORTCUT, packageName = pkg, shortcutId = info.id)

        setContent {
            EumeterTheme {
                AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text("Add to your home?") },
                    text = { Text(if (label.equals(app, ignoreCase = true)) "$app, on the page you were on." else "$label, from $app, on the page you were on.") },
                    confirmButton = {
                        TextButton(onClick = {
                            val accepted = runCatching { req.accept() }.getOrDefault(false)
                            if (accepted) {
                                // eutime's own alarm, timer or reminder: the home places the thing's own tile, not a link to it
                                PinInbox.offer(PinInbox.Pending(label, spec, null, metricUid = com.eumeter.common.FamilyClock.pinnedItem(link)))
                                Toast.makeText(this, "$label is on your home", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(this, "Couldn't add $label", Toast.LENGTH_SHORT).show()
                            }
                            finish()
                        }) { Text("Add", maxLines = 1, softWrap = false) }
                    },
                    dismissButton = { TextButton(onClick = { finish() }) { Text("Cancel", maxLines = 1, softWrap = false) } },
                )
            }
        }
    }
}
