package com.eumeter.eumessages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings › Text messages: becoming the phone's SMS app is offered, never
 * pressed; what it changes and what it doesn't yet do is said before the
 * person decides. Without it, texts keep coming in through the SMS app's
 * notifications as always.
 */
@Composable
internal fun SmsSettings(store: Store) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val chips = LocalChips.current
    var isDefault by remember { mutableStateOf(Sms.isDefault(context)) }
    // read again on coming back: "Choose another SMS app" is answered in Android's settings, not here
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) isDefault = Sms.isDefault(context) }
        lifecycle.addObserver(watch)
        onDispose { lifecycle.removeObserver(watch) }
    }
    var brought by remember { mutableStateOf<String?>(null) }
    var bringing by remember { mutableStateOf(false) }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val askRole = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isDefault = Sms.isDefault(context)
        // the SMS app must be able to tell of a text: Android's own question, asked once it is the SMS app
        if (isDefault && android.os.Build.VERSION.SDK_INT >= 33 && !Notifier.allowed(context)) askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    fun bring() {
        bringing = true; brought = null
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Sms.importAll(context, store) }.getOrNull() }
            bringing = false
            // "couldn't read" and "there are none" are different answers
            brought = when {
                r == null -> "The phone's texts couldn't be read. Nothing was brought in."
                r.second == 0 -> "No texts found on this phone."
                else -> "Brought in ${r.first} texts across ${r.second} conversations."
            }
        }
    }
    val askRead = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) bring() else brought = "Android didn't allow eumessages to read the phone's texts, so none were brought in."
    }

    EuSection("Text messages", null)
    Text(
        if (isDefault) "eumessages is the phone's SMS app: texts arrive here, are sent from here, and reading one here marks it read on the phone."
        else "Texts reach eumessages through your SMS app's notifications. eumessages can be the SMS app instead: texts then arrive and go from here directly, and replies work at any time.",
        style = MaterialTheme.typography.bodySmall, color = muted,
    )
    if (!isDefault) {
        Text(
            "Not yet: picture and group messages (MMS). While eumessages is the SMS app they are announced, not fetched, so keep your SMS app if you rely on them. Your SMS app's chat features (RCS) stop while it isn't the SMS app.",
            Modifier, style = MaterialTheme.typography.bodySmall, color = muted,
        )
        TextButton(onClick = {
            // a phone that offers no SMS role (a tablet), or whose dialog doesn't open, says so instead of doing nothing
            val ask = Sms.roleRequest(context)
            if (ask == null) chips.say("This device doesn't let an app be its SMS app.")
            else runCatching { askRole.launch(ask) }.onFailure { chips.say("Android's SMS app dialog didn't open. It is in the phone's Settings › Apps › Default apps › SMS app.") }
        }, contentPadding = PaddingValues(0.dp)) { EuLabel("Make eumessages the SMS app") }
    } else {
        var reports by remember { mutableStateOf(store.smsReports) }
        EuSwitchRow(
            "Ask for delivery reports", reports, { reports = it; store.smsReports = it },
            about = "Each text you send asks the network to say when it reached the other phone; it then shows “Arrived” under it. Off until you switch it on, as in most phones' messaging apps: a few networks charge for these reports. Texts say nothing of being read.",
        )
        TextButton(onClick = {
            runCatching { context.startActivity(Sms.defaultAppsSettings()) }.onFailure { chips.say("Android's default apps page didn't open. It is in the phone's Settings › Apps › Default apps.") }
        }, contentPadding = PaddingValues(0.dp)) { EuLabel("Choose another SMS app") }
    }
    TextButton(
        enabled = !bringing,
        onClick = { if (Sms.canRead(context)) bring() else askRead.launch(android.Manifest.permission.READ_SMS) },
        contentPadding = PaddingValues(0.dp),
    ) { EuLabel(if (bringing) "Bringing in texts…" else "Bring in the texts already on this phone") }
    brought?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = muted) }
    Spacer(Modifier.height(20.dp))
}
