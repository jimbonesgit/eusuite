package com.eumeter.euclock

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.euclock.core.Book
import com.eumeter.euclock.core.LapRow
import com.eumeter.euclock.core.Mark
import com.eumeter.euclock.core.RunRow
import com.eumeter.euclock.core.Stopwatch
import com.eumeter.euclock.core.Tags
import com.eumeter.euclock.core.TimeText
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

// ── settings ───────────────────────────────────────────────────────────────

@Composable
fun SettingsPage(
    theme: ThemeMode,
    setTheme: (ThemeMode) -> Unit,
    notificationsOn: Boolean,
    setNotifications: (Boolean) -> Unit,
    store: ClockStore,
    eumeter: Boolean?,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    EuTopBar("Settings", onBack = onBack)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        EuSection("Theme")
        Spacer(Modifier.height(4.dp))
        listOf(ThemeMode.DARK to "Dark", ThemeMode.LIGHT to "Light", ThemeMode.SYSTEM to "As the phone").forEach { (mode, label) ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = theme == mode, onClick = { setTheme(mode) }, role = Role.RadioButton)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = theme == mode, onClick = null)
                Spacer(Modifier.width(12.dp))
                Text(label, style = MaterialTheme.typography.bodyLarge)
            }
        }
        com.eumeter.look.EuTonesRow()
        Spacer(Modifier.height(20.dp))
        EuSwitchRow(
            "Show in notifications", notificationsOn,
            onChange = { setNotifications(it); Notifier.sync(ctx, store.keeper.book.value) },
            about = "Each running stopwatch, quietly, with Lap, Pause and Reset",
        )
        Spacer(Modifier.height(12.dp))
        var keep by remember { mutableStateOf(Prefs(ctx).keepRuns) }
        KeepRunsRow(keep) { keep = it; Prefs(ctx).keepRuns = it }
        val blocked = Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (notificationsOn && blocked) {
            Text("Android isn't letting eutime show notifications.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = {
                ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
            }, contentPadding = PaddingValues(0.dp)) { EuLabel("Allow in Android's settings") }
        }
        Spacer(Modifier.height(20.dp))
        EuSection("What rings", when (eumeter) {
            true -> "eumeter is on this phone: it keeps every alarm, timer and reminder in its record and rings them. eutime shows and edits them, with more options."
            false -> "eumeter isn't on this phone: eutime rings its own alarms and timers. If eumeter is installed later, they move to eumeter and it rings them."
            null -> ""
        })
        if (eumeter == false) {
            // eutime's own countdowns: one sound, eumeter's picker and its Random (each eumeter timer keeps its own)
            var timerSound by remember { mutableStateOf(Prefs(ctx).timerSound) }
            Spacer(Modifier.height(8.dp))
            Text("Timers", style = MaterialTheme.typography.bodyMedium)
            com.eumeter.ui.phone.RingSoundRow(
                sound = timerSound,
                onPick = { timerSound = it; Prefs(ctx).timerSound = it },
                onClear = { timerSound = ""; Prefs(ctx).timerSound = "" },
                timer = true,
            )
        }
        if (eumeter == false) {
            // eutime's own ring only: with eumeter on the phone, eumeter rings and this would do nothing
            var vibrate by remember { mutableStateOf(Prefs(ctx).ringVibrate) }
            Spacer(Modifier.height(8.dp))
            EuSwitchRow("Vibrate when ringing", vibrate, onChange = { vibrate = it; Prefs(ctx).ringVibrate = it },
                about = "Alarms and timers that eutime rings")
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, OwnEngine.get(ctx).logText().lines().takeLast(400).reversed().joinToString("\n"))
            runCatching { ctx.startActivity(Intent.createChooser(send, "Share alarm log")) }
        }, contentPadding = PaddingValues(0.dp)) { EuLabel("Share alarm log…") }
    }
}
