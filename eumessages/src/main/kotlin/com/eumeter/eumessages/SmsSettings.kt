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
            val (n, convs) = withContext(Dispatchers.IO) { runCatching { Sms.importAll(context, store) }.getOrDefault(0 to 0) }
            bringing = false
            brought = if (convs == 0) "No texts found on this phone." else "Brought in $n texts across $convs conversations."
        }
    }
    val askRead = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) bring() }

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
        TextButton(onClick = { Sms.roleRequest(context)?.let { runCatching { askRole.launch(it) } } }, contentPadding = PaddingValues(0.dp)) { EuLabel("Make eumessages the SMS app") }
    } else {
        TextButton(onClick = { runCatching { context.startActivity(Sms.defaultAppsSettings()) } }, contentPadding = PaddingValues(0.dp)) { EuLabel("Choose another SMS app") }
    }
    TextButton(
        enabled = !bringing,
        onClick = { if (Sms.canRead(context)) bring() else askRead.launch(android.Manifest.permission.READ_SMS) },
        contentPadding = PaddingValues(0.dp),
    ) { EuLabel(if (bringing) "Bringing in texts…" else "Bring in the texts already on this phone") }
    brought?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = muted) }
    Spacer(Modifier.height(20.dp))
}
