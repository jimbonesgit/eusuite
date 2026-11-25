package net.thunderbird.feature.navigation.drawer.dropdown.ui

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.thunderbird.components.core.outcome.fold
import net.thunderbird.components.ui.bolt.atom.Switch
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyMedium
import net.thunderbird.components.ui.bolt.atom.text.TextBodySmall
import net.thunderbird.components.ui.bolt.organism.BasicDialog
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import net.thunderbird.core.android.account.LegacyAccountDtoManager
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.api.data.repository.FolderDetailsRepository
import net.thunderbird.feature.mail.folder.api.data.repository.PartialUpdatableFolderDetails
import net.thunderbird.feature.mail.folder.api.data.repository.PushFolderTrackingRepository
import net.thunderbird.feature.navigation.drawer.dropdown.R
import org.koin.core.context.GlobalContext

/**
 * eumail (layer file, laid by eumail/android/apply.py; docs/EUMAIL.md §10.12): one plain line under the account
 * at the top of the folder drawer saying how this account's new mail arrives ("New mail arrives at once · also
 * checks every 15 minutes"), and on a tap the two choices behind it: push on or off, and how often it checks.
 * Reads only what Thunderbird already keeps (the account's check interval, its folders' push switches); push
 * on = the Inbox's own push switch (Settings › folder › Push), push off = every folder's off.
 */
private data class CheckFacts(
    val id: AccountId,
    val uuid: String,
    val minutes: Int,
    val canPush: Boolean,
    val inboxId: Long?,
)

@Composable
internal fun EumailCheckLine(accountId: String, modifier: Modifier = Modifier) {
    // No Koin (previews, the drawer's own tests): no line.
    val koin = remember { GlobalContext.getOrNull() } ?: return
    val accounts = remember { koin.getOrNull<LegacyAccountDtoManager>() } ?: return
    val pushFolders = remember { koin.getOrNull<PushFolderTrackingRepository>() }
    val folderDetails = remember { koin.getOrNull<FolderDetailsRepository>() }

    val factsFlow = remember(accountId) {
        accounts.getAccountFlow(accountId).map { account ->
            account?.let {
                CheckFacts(
                    id = it.id,
                    uuid = it.uuid,
                    minutes = it.automaticCheckIntervalMinutes,
                    // IMAP has push (IDLE); POP3 has none. Gmail is IMAP.
                    canPush = it.incomingServerSettings.type == "imap",
                    inboxId = it.inboxFolderId,
                )
            }
        }.distinctUntilChanged()
    }
    val facts by factsFlow.collectAsState(initial = null)
    val shown = facts ?: return // the unified inbox has no account of its own

    val pushFlow = remember(shown.id, pushFolders) {
        pushFolders?.observeEnabled(shown.id)?.map { outcome -> outcome.fold(onSuccess = { it }, onFailure = { false }) }
            ?: flowOf(false)
    }
    val pushOn by pushFlow.collectAsState(initial = false)
    val alarmsAllowed = rememberExactAlarmsAllowed()
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val push = shown.canPush && pushOn
    val every = everyText(context, shown.minutes)
    val text = when {
        push && alarmsAllowed && every != null -> stringResource(R.string.navigation_drawer_dropdown_eumail_line_push, every)
        push && alarmsAllowed -> stringResource(R.string.navigation_drawer_dropdown_eumail_line_push_only)
        push && every != null -> stringResource(R.string.navigation_drawer_dropdown_eumail_line_push_waiting, every)
        push -> stringResource(R.string.navigation_drawer_dropdown_eumail_line_push_waiting_only)
        every != null && shown.canPush -> stringResource(R.string.navigation_drawer_dropdown_eumail_line_timer_push_off, every)
        every != null -> stringResource(R.string.navigation_drawer_dropdown_eumail_line_timer, every)
        shown.canPush -> stringResource(R.string.navigation_drawer_dropdown_eumail_line_manual_push_off)
        else -> stringResource(R.string.navigation_drawer_dropdown_eumail_line_manual)
    }

    TextBodySmall(
        text = text,
        color = BoltTheme.colors.onSurfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .clickable { open = true }
            .padding(horizontal = BoltTheme.spacings.triple, vertical = BoltTheme.spacings.default),
    )

    if (open) {
        EumailCheckDialog(
            canPush = shown.canPush,
            pushOn = push,
            alarmsAllowed = alarmsAllowed,
            every = every,
            onPushChange = { on ->
                scope.launch(Dispatchers.IO) {
                    if (on) {
                        val inbox = shown.inboxId ?: return@launch
                        folderDetails?.update(shown.id, PartialUpdatableFolderDetails(folderId = inbox, isPushEnabled = true))
                    } else {
                        pushFolders?.disable(shown.id)
                    }
                }
            },
            onAllowAlarms = { openAlarmPermission(context) },
            onChangeInterval = {
                open = false
                openFetchingMailSettings(context, shown.uuid)
            },
            onDismiss = { open = false },
        )
    }
}

@Composable
private fun EumailCheckDialog(
    canPush: Boolean,
    pushOn: Boolean,
    alarmsAllowed: Boolean,
    every: String?,
    onPushChange: (Boolean) -> Unit,
    onAllowAlarms: () -> Unit,
    onChangeInterval: () -> Unit,
    onDismiss: () -> Unit,
) {
    BasicDialog(
        headlineText = stringResource(R.string.navigation_drawer_dropdown_eumail_how_title),
        onDismissRequest = onDismiss,
        content = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = BoltTheme.spacings.triple),
                verticalArrangement = Arrangement.spacedBy(BoltTheme.spacings.double),
            ) {
                if (canPush) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f).padding(end = BoltTheme.spacings.double)) {
                            TextBodyMedium(text = stringResource(R.string.navigation_drawer_dropdown_eumail_push_label))
                            TextBodySmall(
                                text = stringResource(R.string.navigation_drawer_dropdown_eumail_push_note),
                                color = BoltTheme.colors.onSurfaceVariant,
                            )
                        }
                        Switch(checked = pushOn, onCheckedChange = onPushChange)
                    }
                    if (pushOn && !alarmsAllowed) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextBodySmall(
                                text = stringResource(R.string.navigation_drawer_dropdown_eumail_alarm_needed),
                                modifier = Modifier.weight(1f),
                            )
                            ButtonText(
                                text = stringResource(R.string.navigation_drawer_dropdown_eumail_alarm_allow),
                                onClick = onAllowAlarms,
                            )
                        }
                    }
                } else {
                    TextBodySmall(
                        text = stringResource(R.string.navigation_drawer_dropdown_eumail_push_impossible),
                        color = BoltTheme.colors.onSurfaceVariant,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextBodyMedium(
                        text = if (every != null) {
                            stringResource(R.string.navigation_drawer_dropdown_eumail_line_timer, every)
                        } else {
                            stringResource(R.string.navigation_drawer_dropdown_eumail_timer_manual)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    ButtonText(
                        text = stringResource(R.string.navigation_drawer_dropdown_eumail_change),
                        onClick = onChangeInterval,
                    )
                }
            }
        },
        buttons = {
            ButtonText(text = stringResource(R.string.navigation_drawer_dropdown_eumail_done), onClick = onDismiss)
        },
    )
}

/** "every 15 minutes", "every hour", "every 2 hours"; null when the account is never checked on a timer. */
private fun everyText(context: Context, minutes: Int): String? {
    if (minutes <= 0) return null
    val resources = context.resources
    return if (minutes < 60 || minutes % 60 != 0) {
        resources.getQuantityString(R.plurals.navigation_drawer_dropdown_eumail_every_minutes, minutes, minutes)
    } else {
        val hours = minutes / 60
        resources.getQuantityString(R.plurals.navigation_drawer_dropdown_eumail_every_hours, hours, hours)
    }
}

/** Push renews its connection with exact alarms; from Android 12 that is a permission the person grants. */
@Composable
private fun rememberExactAlarmsAllowed(): Boolean {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(canScheduleExactAlarms(context)) }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        DisposableEffect(context) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(receiverContext: Context, intent: Intent?) {
                    allowed = canScheduleExactAlarms(context)
                }
            }
            val filter = IntentFilter(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            onDispose { context.unregisterReceiver(receiver) }
        }
    }
    return allowed
}

private fun canScheduleExactAlarms(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return true
    return alarmManager.canScheduleExactAlarms()
}

private fun openAlarmPermission(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

// Thunderbird's own "Fetching mail" settings screen (the check interval is there). The drawer module cannot see
// the launcher's classes, so it names them; apply.py checks both names still exist in the release it lays on.
private const val FEATURE_LAUNCHER = "app.k9mail.feature.launcher.FeatureLauncherActivity"
private const val FETCHING_MAIL_ROUTE = "app://account/settings/fetching_mail/"

private fun openFetchingMailSettings(context: Context, accountUuid: String) {
    val intent = Intent()
        .setClassName(context, FEATURE_LAUNCHER)
        .setData(Uri.parse(FETCHING_MAIL_ROUTE + accountUuid))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}
