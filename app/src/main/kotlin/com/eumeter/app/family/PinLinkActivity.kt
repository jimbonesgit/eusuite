package com.eumeter.app.family

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.eumeter.app.MainActivity
import com.eumeter.app.ui.theme.EumeterTheme
import com.eumeter.app.widget.PinInbox
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.common.FamilyClock
import com.eumeter.seam.EuPin
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetSpec

/**
 * "ADD TO EUMETER" FROM A FAMILY APP, WHEN EUMETER IS NOT THE PHONE'S HOME
 * (Jim, 2026-11-22: "eu apps should always get a direct route to grid. if
 * eumeter isnt home app, there should be add to eumeter as well as add to
 * home"). Android's pin request goes to the home app alone, so with another
 * launcher a thing could reach eumeter's grid only through "No tile here ›
 * Put here". This is the direct way: the family app starts this activity
 * with its `eu://` link (eu-seam EuPin.toEumeter), and from there it is
 * PinShortcutActivity's flow — eumeter asks once, and on a yes leaves the
 * tile for the home to place (PinInbox → HomeViewModel.placePinned: a LINK
 * tile, or the thing's own tile for eutime's alarm, timer or reminder).
 *
 * The home isn't on screen here (another launcher is), so after the yes
 * eumeter is opened: the person sees the tile land, and nothing waits in
 * memory for a process that might be ended first.
 *
 * FAMILY_SEAM (signature) guards it in the manifest: only an app signed as
 * eumeter can start it, and the link must name a family app. No permission
 * is added.
 */
class PinLinkActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = intent?.takeIf { it.action == EuPin.ACTION_PIN_LINK }?.getStringExtra(EuPin.EXTRA_LINK)?.let { EuLink.parse(it) }
        val from = link?.let { EuApps.byName(it.app) }
        val pkg = from?.androidPackage
        if (link == null || from == null || pkg == null) { finish(); return }
        val label = link.label?.takeIf { it.isNotBlank() } ?: from.name
        val spec = WidgetSpec(WidgetKind.LINK, packageName = pkg, url = link.copy(label = label).format())

        setContent {
            EumeterTheme {
                AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text("Add to eumeter?") },
                    text = { Text(if (label.equals(from.name, ignoreCase = true)) "${from.name}, on the page you were last on." else "$label, from ${from.name}, on the page you were last on.") },
                    confirmButton = {
                        TextButton(onClick = {
                            // eutime's own alarm, timer or reminder: the home places the thing's own tile, not a link to it
                            PinInbox.offer(PinInbox.Pending(label, spec, null, metricUid = FamilyClock.pinnedItem(link)))
                            Toast.makeText(this, "$label is on eumeter's home", Toast.LENGTH_SHORT).show()
                            runCatching { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            finish()
                        }) { Text("Add", maxLines = 1, softWrap = false) }
                    },
                    dismissButton = { TextButton(onClick = { finish() }) { Text("Cancel", maxLines = 1, softWrap = false) } },
                )
            }
        }
    }
}
