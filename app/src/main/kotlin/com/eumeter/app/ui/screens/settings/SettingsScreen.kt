package com.eumeter.app.ui.screens.settings

import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuLabel
import com.eumeter.look.EuNavRow
import com.eumeter.look.EuSetting
import com.eumeter.look.EuSettingAnchor
import com.eumeter.look.EuSettingsGroup
import com.eumeter.look.EuSettingsPages
import com.eumeter.look.rememberEuSettingsState
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Today
import androidx.compose.ui.text.style.TextOverflow
import com.eumeter.look.euBarBleed
import com.eumeter.app.EumeterBackupAgent
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForwardIos
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt

/** What eusync last told us: the outcome of the finished run, plus whether
 *  one is happening right this second. eumeter must never quote a stale
 *  timestamp while eusync is visibly working. */
private data class CarryStatus(
    val ok: Boolean,
    val note: String,
    val at: Long,
    val running: Boolean,
    /** eusync stood by for the network — no run, no failure. */
    val waiting: Boolean = false,
)

/** A place in Settings asked for from elsewhere (What is recorded's "Settings" for the bell's copy): taken once when Settings opens. */
object SettingsAt {
    private var at: Pair<String, String?>? = null
    fun open(group: String, setting: String? = null) { at = group to setting }
    fun take(): Pair<String, String?>? = at.also { at = null }
}

@Composable
fun SettingsScreen(
    onBack         : () -> Unit,
    onManageTags   : () -> Unit,
    onManageSurveys: () -> Unit,
    onManageCabinets: () -> Unit = {},
    onManageGoals: () -> Unit = {},
    onRoutines     : () -> Unit = {},
    onHowRecorded  : () -> Unit = {},
    onTracked      : () -> Unit = {},
    onTutorial     : () -> Unit = {},
    viewModel      : SettingsViewModel = hiltViewModel(),
    backupViewModel: BackupViewModel   = hiltViewModel(),
) {
    val context             = LocalContext.current
    val pulseGraceMinutes   by viewModel.pulseGraceMinutes.collectAsStateWithLifecycle()
    val defaultEditLockMode by viewModel.defaultEditLockMode.collectAsStateWithLifecycle()
    val themeChoice         by viewModel.themeChoice.collectAsStateWithLifecycle()
    val followLayouts       by viewModel.followLayouts.collectAsStateWithLifecycle()
    val storageFolderUri    by viewModel.storageFolderUri.collectAsStateWithLifecycle()
    val syncMode            by viewModel.syncMode.collectAsStateWithLifecycle()
    val dayChangeTime       by viewModel.dayChangeTime.collectAsStateWithLifecycle()
    val backupState         by backupViewModel.state.collectAsStateWithLifecycle()

    // Resolve display name for the chosen folder
    val folderDisplayName = storageFolderUri?.let { uriStr ->
        runCatching {
            DocumentFile.fromTreeUri(context, Uri.parse(uriStr))?.name
        }.getOrNull()
    }

    // eumeter records, eusync carries: the storage folder must live ON THIS
    // PHONE. A cloud-provider folder (Drive, Dropbox…) would be eumeter doing
    // its own backup — the exact split we removed. Local-only, validated here.
    var cloudPickRejected by remember { mutableStateOf(false) }
    val folderScope = rememberCoroutineScope()
    val folderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            if (uri.authority != "com.android.externalstorage.documents") {
                cloudPickRejected = true
            } else {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                // HOUSE THE RECORD. Most people tap "Use this folder" on
                // Documents itself, and the record root is not a tidy place:
                // it holds data.json, the writer id, rooms/, cabinets/ and
                // the healing machinery that conflict-renames and deletes
                // files it manages. Poured into Documents that sits on top of
                // the user's own files, and eusync's folder step then asks
                // for a folder "usually called eumeter" that never got made.
                // So make (or reuse) it here, exactly as the record-move flow
                // already does — picking an "eumeter" folder directly still
                // uses it as-is.
                folderScope.launch {
                    val target = withContext(Dispatchers.IO) {
                        runCatching {
                            val picked = DocumentFile.fromTreeUri(context, uri)!!
                            if (picked.name.equals("eumeter", ignoreCase = true)) {
                                picked.uri
                            } else {
                                (picked.findFile("eumeter")?.takeIf { it.isDirectory }
                                    ?: picked.createDirectory("eumeter"))?.uri
                            }
                        }.getOrNull()
                    }
                    // Creating it can fail (odd provider, read-only tree) —
                    // the picked folder still works as a record root, so fall
                    // back to it rather than leaving the user with nothing.
                    viewModel.chooseStorageFolder((target ?: uri).toString())
                }
            }
        }
    }

    if (cloudPickRejected) {
        AlertDialog(
            onDismissRequest = { cloudPickRejected = false },
            title = { Text("Pick a folder on this phone") },
            text = {
                Text(
                    "That folder lives in a cloud service. eumeter records on " +
                        "this phone and never touches the internet: carrying " +
                        "your record to Drive or a server is eusync's job. Pick " +
                        "a folder under this phone's storage (Documents works " +
                        "well), then point eusync's carrying at your cloud.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    cloudPickRejected = false
                    folderPickerLauncher.launch(documentsInitialUri())
                }) { EuLabel("Pick again") }
            },
            dismissButton = {
                TextButton(onClick = { cloudPickRejected = false }) { EuLabel("Cancel") }
            },
        )
    }
    // Auto-dismiss success/error after a moment — user can also tap to dismiss
    LaunchedEffect(backupState) {
        // A failure stays until the next try: four seconds was easy to miss.
        if (backupState is BackupState.Success) {
            kotlinx.coroutines.delay(4_000)
            backupViewModel.acknowledge()
        }
    }

    // SETTINGS, ORGANISED (FAM-6, Jim 2026-11-23: "overwhelming and hard to navigate"): the family's
    // settings pages (eu-look EuSettings). "What is recorded" stays the first row; under it the groups,
    // each with its icon and one line of what is inside, and a search over every setting. Every section
    // is the one that stood in the single long column before: none removed, none renamed.
    val phoneUseCtx = context
    val homeCtx = context
    var captureAllowed by remember { mutableStateOf(com.eumeter.app.family.CaptureActivity.Consent.allowed(phoneUseCtx)) }
        // RE-CHECKED while the screen is open. A one-shot remember{} meant
        // installing eusync from this very screen (the "Get eusync" button
        // below) left it saying "not there" until Settings was reopened.
        val eusyncInstalled by produceState(
            runCatching { context.packageManager.getPackageInfo("com.eumeter.eusync", 0) }.isSuccess,
        ) {
            while (true) {
                kotlinx.coroutines.delay(2_000)
                value = runCatching {
                    context.packageManager.getPackageInfo("com.eumeter.eusync", 0)
                }.isSuccess
            }
        }
    val motionPref by viewModel.motion.collectAsStateWithLifecycle()
    val pages = rememberEuSettingsState()
    LaunchedEffect(Unit) { SettingsAt.take()?.let { (g, f) -> pages.go(g, f) } }
    androidx.activity.compose.BackHandler { if (!pages.back()) onBack() }
    val gap = @Composable { Spacer(Modifier.height(20.dp)) }
    val groups = listOf(
        EuSettingsGroup(
            "days", "Days and recording", "Day change, week start, phone use, the grace window, edit-lock.", Icons.Outlined.Today,
            listOfNotNull(
                EuSetting("Day change time", "day starts midnight 04:00 log grouped previous day"),
                EuSetting("Week starts on", "monday sunday calendar week habit grid"),
                EuSetting("Record phone use", "phone use screen unlock apps usage access euhome"),
                if (captureAllowed.isNotEmpty()) EuSetting("Family", "apps that add reminders entries without asking consent") else null,
                EuSetting("Pulse grace window", "note minutes edit after logging"),
                EuSetting("Default metric edit-lock", "grace window always editable new metrics"),
            ),
        ) {
        EuSettingAnchor("Day change time") {
        // ── Day change time ───────────────────────────────────────────────
        Text(
            text  = "Day change time",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = "Entries logged before this time are grouped with the previous day in the log.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        // TYPED, CHECKED (walkthrough 2026-11-21): every keystroke used to be
        // stored and synced as it stood ("0", "04", "04:", or "4pm" taken
        // as nothing). Now only a real time is saved — read by the same
        // parser as the alarm fields ("4", "430", "4:30am") — a reading that
        // isn't one turns the box red, and leaving shows the saved time.
        var dayChangeText by rememberSaveable { mutableStateOf(dayChangeTime) }
        var dayChangeFocused by remember { mutableStateOf(false) }
        LaunchedEffect(dayChangeTime) { if (!dayChangeFocused) dayChangeText = dayChangeTime }
        val dayChangeBad = dayChangeText.isNotBlank() && com.eumeter.ui.time.parseTypedTime(dayChangeText) == null
        OutlinedTextField(
            value         = dayChangeText,
            onValueChange = { t ->
                dayChangeText = t
                com.eumeter.ui.time.parseTypedTime(t)?.let { if (it != dayChangeTime) viewModel.setDayChangeTime(it) }
            },
            label         = { Text("Time (HH:MM)") },
            isError       = dayChangeBad,
            supportingText = if (dayChangeBad) { { Text("Not a time: like 04:00 or 4am") } } else null,
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth().onFocusChanged { f ->
                val was = dayChangeFocused
                dayChangeFocused = f.isFocused
                if (was && !f.isFocused) dayChangeText = dayChangeTime
            },
        )
        }
        EuSettingAnchor("Week starts on") {
        Spacer(Modifier.height(16.dp))
        val weekStartDay by viewModel.weekStartDay.collectAsStateWithLifecycle()
        Text(
            text  = "Week starts on",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = "The calendar week used everywhere weeks are compared: the habit grid and by-week data views. Metrics with their own weekly reset keep their exact anchor in their \"By period\" view.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier              = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN").forEach { day ->
                androidx.compose.material3.FilterChip(
                    selected = weekStartDay == day,
                    onClick  = { viewModel.setWeekStartDay(day) },
                    label    = { EuLabel(day.lowercase().replaceFirstChar { it.uppercase() }) },
                )
            }
        }
        }
        gap()
        EuSettingAnchor("Record phone use") {
        // ── Phone use (opt-in, this phone only) ───────────────────────────
        Text(
            text  = "Phone use",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = "What Android already records, brought into your record as data: every screen-on stretch, " +
                "every unlock, every stretch each app was open, each its own entry. The metrics arrive archived; " +
                "bring any of them to home from Metrics. Off unless you switch it on.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val phoneUseOn by viewModel.phoneUseEnabled.collectAsStateWithLifecycle()
        // Re-checked whenever the screen comes back (from Android's settings).
        var phoneUseAccess by remember { mutableStateOf(viewModel.phoneUseAccess()) }
        val phoneUseLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
        androidx.compose.runtime.DisposableEffect(phoneUseLifecycle) {
            val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
                if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                    val had = phoneUseAccess
                    phoneUseAccess = viewModel.phoneUseAccess()
                    if (!had && phoneUseAccess) viewModel.importPhoneUseNow()
                }
            }
            phoneUseLifecycle.lifecycle.addObserver(obs)
            onDispose { phoneUseLifecycle.lifecycle.removeObserver(obs) }
        }
        EuSwitchRow(
            "Record phone use",
            phoneUseOn,
            onChange = { on ->
                viewModel.setPhoneUseEnabled(on)
                // The access is euhome's (Jim, 2026-10-29): its screen
                // is one tap from Android's Usage access list.
                if (on && !phoneUseAccess) com.eumeter.app.data.launcher.Euhome.open(phoneUseCtx)
            },
        )
        if (phoneUseOn && !phoneUseAccess) {
            Text(
                text  = if (com.eumeter.app.data.launcher.Euhome.installed(phoneUseCtx))
                            "Waiting for usage access: allow euhome in Android's \"Usage access\" list. euhome reads the log and hands eumeter the stretches; eumeter holds no such access itself."
                        else "Needs euhome, the small separate app that holds this access; it isn't installed.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
            if (com.eumeter.app.data.launcher.Euhome.installed(phoneUseCtx)) androidx.compose.material3.TextButton(onClick = {
                com.eumeter.app.data.launcher.Euhome.open(phoneUseCtx)
            }) { EuLabel("Open euhome") }
        }
        }
        gap()
        EuSettingAnchor("Family") {
        // ── Family: apps the person let add to eumeter without asking (only when there are any) ──
        if (captureAllowed.isNotEmpty()) {
            Text(
                text  = "Family",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text  = "Apps that add reminders (or entries) without asking. Turned off, eumeter asks again next time.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            for (app in captureAllowed.keys.sorted()) com.eumeter.look.EuSwitchRow(app, true, {
                com.eumeter.app.family.CaptureActivity.Consent.revoke(phoneUseCtx, app)
                captureAllowed = com.eumeter.app.family.CaptureActivity.Consent.allowed(phoneUseCtx)
            })
        }
        }
        EuSettingAnchor("Pulse grace window") {
        // ── Pulse grace window ────────────────────────────────────────────
        Text(
            text  = "Pulse grace window",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = "How long after logging a Pulse you can add or edit a note.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text  = "$pulseGraceMinutes minutes",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Slider(
            value         = pulseGraceMinutes.toFloat(),
            onValueChange = { viewModel.setPulseGraceMinutes(it.roundToInt()) },
            valueRange    = 1f..60f,
            steps         = 58,
            modifier      = Modifier.fillMaxWidth(),
        )
        }
        gap()
        EuSettingAnchor("Default metric edit-lock") {
        // ── Default edit-lock mode (I8) ───────────────────────────────────
        Text(
            text  = "Default metric edit-lock",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = "Applied to new metrics when created.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        // The option shown as chosen is the EFFECTIVE one — what a new metric
        // actually gets (EditLockMode.fromStored), whatever spelling the
        // store holds. Nothing is rewritten until an option is tapped.
        val effectiveEditLock = com.eumeter.app.domain.model.Metric.EditLockMode.fromStored(defaultEditLockMode).name
        listOf(
            "GRACE_WINDOW"    to "Grace window",
            "ALWAYS_EDITABLE" to "Always editable",
        ).forEach { (value, label) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier          = Modifier.fillMaxWidth(),
            ) {
                RadioButton(
                    selected = effectiveEditLock == value,
                    onClick  = { viewModel.setDefaultEditLockMode(value) },
                )
                Text(
                    text  = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        }
        },
        EuSettingsGroup(
            "appearance", "Appearance", "Theme, tones, motion, theme colour, home picture, widgets.", Icons.Outlined.Palette,
            listOfNotNull(
                EuSetting("Theme", "dark light night appearance as the device phone system"),
                EuSetting("Tones follow the day and seasons", "brightness warm cool apply to all family apps"),
                EuSetting("Classic motion", "animation zoom drawers doors instant"),
                EuSetting("Theme colour", "accent amber color"),
                EuSetting("Home background image", "picture wallpaper photo"),
                EuSetting("Widgets", "widgets show look defaults"),
            ),
        ) {
        EuSettingAnchor("Theme") {
        // ── Theme toggle (I9) ─────────────────────────────────────────────
        Text(
            text  = "Appearance",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(8.dp))
        // The family's one theme control (eu-look; docs/SWEEP_2026-12-20.md E1): Dark, Light, As the device.
        com.eumeter.look.EuThemeRow(themeChoice, { viewModel.setThemeChoice(it) })
        }
        EuSettingAnchor("Tones follow the day and seasons") {
        // ── Tones (Jim, 2026-11-18): the grounds drift with the day and
        // the year — brighter and cooler at midday, dimmer and warmer at
        // night, a little with the seasons. Never the accent, the text or
        // anything you chose. On by default, this phone only.
        var tonesFollow by remember { mutableStateOf(com.eumeter.app.ui.theme.Tones.follows(phoneUseCtx)) }
        EuSwitchRow(
            "Tones follow the day and seasons",
            tonesFollow,
            onChange = { com.eumeter.app.ui.theme.Tones.setFollows(phoneUseCtx, it); tonesFollow = it },
            about = "The background shades a touch brighter at midday and warmer at night, and drift a little with the seasons, from the clock alone. Your colours and pictures stay as they are.",
        )
        // THE MASTER KEY (Jim, 2026-11-18: "each app deserves them, with a
        // master key in eumeter"): every family app has its own switch; this
        // sets them all to eumeter's, once, over the family door (eu-seam
        // TonesPref). Not a lock — each app's switch stays its own after.
        val familyHere = remember {
            com.eumeter.common.TonesFamily.phoneTargets().any { com.eumeter.seam.EuSeam.installed(phoneUseCtx, it) }
        }
        if (familyHere) {
            val tonesScope = rememberCoroutineScope()
            var tonesSaid by remember { mutableStateOf<String?>(null) }
            var tonesBusy by remember { mutableStateOf(false) }
            TextButton(
                enabled = !tonesBusy,
                onClick = {
                    tonesBusy = true
                    val on = tonesFollow
                    tonesScope.launch {
                        val took = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            com.eumeter.seam.TonesPref.setAll(phoneUseCtx.applicationContext, on)
                        }
                        tonesSaid = if (took.isEmpty()) "No family app answered."
                            else "Tones ${if (on) "on" else "off"} in ${took.joinToString(", ") { it.name }}."
                        tonesBusy = false
                    }
                },
            ) { EuLabel("Apply to all family apps") }
            Text(
                tonesSaid ?: "Sets this switch the same in every family app on this phone. Each app can still change its own.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        }
        EuSettingAnchor("Classic motion") {
        // ── Motion (Jim, 2026-10-30, chosen in the animation playground):
        // apps zoom out of their panel, drawers grow from theirs, rooms open
        // through a door, cabinets pull open — or, classic, none of it.
        val motion by viewModel.motion.collectAsStateWithLifecycle()
        EuSwitchRow(
            "Classic motion",
            motion == "classic",
            onChange = { viewModel.setClassicMotion(it) },
            about = "Instant drawers and plain fades, instead of apps zooming out of their tile, drawers growing, room doors and cabinet drawers opening.",
        )
        }
        EuSettingAnchor("Theme colour") {
        // ── Theme colour (Jim, 2026-09-15): the app's accent, from the
        // standard amber to any colour — then home is treated exactly as a
        // room in that colour is, except the top bar. Device-local.
        Spacer(Modifier.height(8.dp))
        val themeColorHex by viewModel.themeColorHex.collectAsStateWithLifecycle()
        Text("Theme colour", style = MaterialTheme.typography.bodyMedium)
        Text(
            "Standard amber, or your own: new metrics start in it, as they do in a room. The top bar stays as it is.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        com.eumeter.app.ui.screens.manage.ColourPickerRow(
            selectedHex = themeColorHex,
            onSelectHex = { hex -> viewModel.setThemeColorHex(hex) },
        )
        }
        EuSettingAnchor("Home background image") {
        // ── Home background image (Jim, 2026-10-25; synced 2026-11-06): a
        // picture of your own behind the home grid and its cabinets, carried
        // with the record to every device. Rooms have their own, in their
        // settings — a room is separate.
        Spacer(Modifier.height(8.dp))
        val homeBackgroundPath by viewModel.homeBackgroundPath.collectAsStateWithLifecycle()
        val backgroundFolder by viewModel.storageFolderUri.collectAsStateWithLifecycle()
        val pickBackground = rememberLauncherForActivityResult(
            ActivityResultContracts.PickVisualMedia(),
        ) { uri -> if (uri != null) viewModel.setHomeBackground(uri) }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.weight(1f)) {
                Text("Home background image", style = MaterialTheme.typography.bodyMedium)
                Text(
                    when {
                        homeBackgroundPath == null -> "None: the theme's plain background."
                        backgroundFolder == null -> "A picture of yours, behind home and its cabinets, on this device."
                        else -> "A picture of yours, behind home and its cabinets, on every device."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (homeBackgroundPath != null) {
                TextButton(onClick = { viewModel.setHomeBackground(null) }) { EuLabel("Remove") }
            }
            TextButton(onClick = {
                pickBackground.launch(
                    androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            }) { EuLabel(if (homeBackgroundPath == null) "Choose\u2026" else "Change\u2026") }
        }
        }
        gap()
        EuSettingAnchor("Widgets") {
        // ── Widgets: the record's defaults (synced) ───────────────────────
        Text(
            text  = "Widgets",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        val widgetDefaults by viewModel.widgetDefaults.collectAsStateWithLifecycle()
        com.eumeter.ui.widget.WidgetDefaultsSettings(
            defaults  = widgetDefaults,
            onDisplay = { viewModel.setWidgetDisplay(it) },
            onLook = { viewModel.setWidgetLook(it) },
        )
        }
        },
        EuSettingsGroup(
            "home", "Home screen", "eumeter as the home screen, its gestures, dots, layout across devices.", Icons.Outlined.Home,
            listOfNotNull(
                EuSetting("Use eumeter as a home screen", "launcher home app"),
                EuSetting("Home key returns to a session's room", "rooms sessions"),
                EuSetting("Swipe down on home opens notifications", "shade pull down euhome gesture"),
                EuSetting("Show unlinked apps", "other devices apps"),
                EuSetting("A tile for each newly installed app", "new app install automatic add tile"),
                if (com.eumeter.app.data.launcher.Euhome.installed(homeCtx)) EuSetting("Notification dots on app tiles", "badge euhome") else null,
                EuSetting("Sync the home layout across my devices", "arrangement follow layouts"),
            ),
        ) {
        EuSettingAnchor("Use eumeter as a home screen") {
        // ── eumeter as a home screen (Jim, 2026-10-26): off until asked.
        // Switching it on lists eumeter among Android's home apps and opens
        // the chooser; the other launcher stays installed and untouched.
        Spacer(Modifier.height(8.dp))
        val homeAlias = remember { android.content.ComponentName(homeCtx, "com.eumeter.app.HomeLauncher") }
        var homeOffered by remember {
            mutableStateOf(
                homeCtx.packageManager.getComponentEnabledSetting(homeAlias) ==
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            )
        }
        EuSwitchRow(
            "Use eumeter as a home screen",
            homeOffered,
            onChange = { on ->
                    runCatching {
                        homeCtx.packageManager.setComponentEnabledSetting(
                            homeAlias,
                            if (on) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                            else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            android.content.pm.PackageManager.DONT_KILL_APP,
                        )
                    }
                    homeOffered = on
                    if (on) runCatching {
                        homeCtx.startActivity(Intent(android.provider.Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                },
            about = if (homeOffered) "Android lists eumeter among your home apps. Pick it in the system's Home app settings; an App drawer widget opens everything else. With euhome installed, double-tap empty space on home to lock the screen."
                    else "When on, Android can make eumeter your home screen. Your other launcher stays as it is.",
        )
        }
        EuSettingAnchor("Home key returns to a session's room") {
        // ── Home key → the running session's room (Jim, 2026-11-18): on by
        // default, this phone only. Paused sessions and other devices' don't count.
        var homeToRoom by remember { mutableStateOf(com.eumeter.app.family.OwnSessions.homeToRoom(phoneUseCtx)) }
        EuSwitchRow(
            "Home key returns to a session's room",
            homeToRoom,
            onChange = { com.eumeter.app.family.OwnSessions.setHomeToRoom(phoneUseCtx, it); homeToRoom = it },
            about = "While a room's session runs on this phone, the Home key takes you into that room from anywhere. With several running, the one started last.",
        )
        }
        EuSettingAnchor("Swipe down on home opens notifications") {
        // SWIPE DOWN FOR NOTIFICATIONS — a launcher's gesture, through euhome
        // (Jim, 2026-10-28). Off until asked for; needs euhome on.
        val swipeDown by viewModel.homeSwipeDownNotifications.collectAsStateWithLifecycle()
        EuSwitchRow(
            "Swipe down on home opens notifications",
            swipeDown,
            onChange = { on ->
                    viewModel.setHomeSwipeDownNotifications(on)
                    if (on && com.eumeter.app.data.launcher.Euhome.installed(homeCtx) && !com.eumeter.app.data.launcher.Euhome.serviceOn(homeCtx)) {
                        com.eumeter.app.data.launcher.Euhome.open(homeCtx)
                    }
                },
            modifier = Modifier.padding(top = 4.dp),
            about = if (com.eumeter.app.data.launcher.Euhome.installed(homeCtx)) "At the top of the home screen, pulling down opens the shade, through euhome."
                    else "Needs euhome, the small separate app that can do this; it isn't installed.",
        )
        }
        EuSettingAnchor("Show unlinked apps") {
        // SHOW UNLINKED APPS — per device, flipped on to link, off again after.
        val showUnlinked by viewModel.showUnlinkedApps.collectAsStateWithLifecycle()
        EuSwitchRow(
            "Show unlinked apps",
            showUnlinked,
            onChange = { viewModel.setShowUnlinkedApps(it) },
            modifier = Modifier.padding(top = 4.dp),
            about = "Apps from your other devices that this phone can't open. Off hides them; edit mode still shows them.",
        )
        }
        EuSettingAnchor("A tile for each newly installed app") {
        val newAppTiles by viewModel.newAppTiles.collectAsStateWithLifecycle()
        EuSwitchRow(
            "A tile for each newly installed app",
            newAppTiles,
            onChange = { viewModel.setNewAppTiles(it) },
            modifier = Modifier.padding(top = 4.dp),
            about = "While eumeter is your home screen, an app you install gets a tile on the home's last page, with Undo.",
        )
        }
        EuSettingAnchor("Notification dots on app tiles") {
        // NOTIFICATION DOTS — presence only, through euhome (Jim,
        // 2026-10-29). Nothing to switch here: euhome's access IS the switch.
        if (com.eumeter.app.data.launcher.Euhome.installed(homeCtx)) {
            val notifsOn = com.eumeter.app.data.launcher.Euhome.notifAccessOn(homeCtx)
            // euhome's own account, so a missing dot can be placed here:
            // bound or not, and how many apps it counts right now.
            val notifState by produceState<com.eumeter.app.data.launcher.Euhome.NotifState?>(initialValue = null, notifsOn) {
                value = withContext(Dispatchers.IO) { com.eumeter.app.data.launcher.Euhome.notifState(homeCtx) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Notification dots on app tiles", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (notifsOn) "On: a quiet dot while an app has a notification. euhome keeps only which apps do, never what they say." +
                            (notifState?.let { st ->
                                if (!st.connected) " Android has not connected euhome's listener yet: switching it off and on under Notification access usually does it."
                                else if (st.count == 1) " 1 app has a notification right now." else " ${st.count} apps have a notification right now."
                            } ?: "")
                        else "Off: allow euhome notification access to show a quiet dot while an app has a notification. Only which apps do is kept, never what they say.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { com.eumeter.app.data.launcher.Euhome.open(homeCtx) }) { EuLabel(if (notifsOn) "euhome" else "Allow") }
            }
        }
        }
        EuSettingAnchor("Sync the home layout across my devices") {
        Spacer(Modifier.height(8.dp))
        EuSwitchRow(
            "Sync the home layout across my devices",
            followLayouts,
            onChange = { viewModel.setFollowLayouts(it) },
            about = "On: the latest arrangement from any of your devices wins everywhere, both ways. " +
                        "Off: this device keeps its own layout.",
        )
        }
        },
        EuSettingsGroup(
            "notifications", "Notifications", "The bell: holding notifications, keeping a copy of what arrives.", Icons.Outlined.Notifications,
            listOfNotNull(
                EuSetting("Notifications", "bell hold notifications in the bell also keep a copy conversations emails do not disturb"),
            ),
        ) {
        EuSettingAnchor("Notifications") {
        // ── Notifications: every switch of the bell (Jim, 2026-11-20) ───
        com.eumeter.app.family.NotificationsSettings()
        }
        },
        EuSettingsGroup(
            "manage", "Tags, surveys and more", "Tags, surveys, cabinets, goals, routines; how data is recorded; the tour.", Icons.Outlined.Category,
            listOfNotNull(
                EuSetting("Manage tags", "labels"),
                EuSetting("Manage surveys", "questions"),
                EuSetting("Manage cabinets", "drawers rename delete"),
                EuSetting("Manage goals", "targets met conditions builder"),
                EuSetting("Routines", "alarm record a value ask automation"),
                EuSetting("How data is recorded", "fields rows transparency docs"),
                EuSetting("Tutorial", "tour gestures help"),
            ),
        ) {
        EuSettingAnchor("Manage tags", "Manage surveys", "Manage cabinets", "Manage goals", "Routines", "How data is recorded", "Tutorial") {
        // ── Tag management ────────────────────────────────────
        EuNavRow("Manage tags", onClick = onManageTags)

        // ── Surveys ───────────────────────────────────────────
        EuNavRow("Manage surveys", onClick = onManageSurveys)
        // Cabinets too (Jim): every cabinet, the empty ones included,
        // with rename and delete — the door that the home grid cannot be.
        EuNavRow("Manage cabinets", onClick = onManageCabinets)
        // Goals too (Jim, 2026-12-04): every goal in the record, by where things live.
        EuNavRow("Manage goals", onClick = onManageGoals)

        // ── Routines (docs/ROUTINES.md) ───────────────────────────────────
        EuNavRow("Routines", onClick = onRoutines, about = "At a time or when an alarm is turned off: record a value or ask for one")

        // ── How data is recorded (power-user transparency docs) ───────────
        EuNavRow("How data is recorded", onClick = onHowRecorded, about = "Field-by-field, per metric type: your rows, transparently")

        // ── Tutorial (replayable any time) ────────────────────────────────
        EuNavRow("Tutorial", onClick = onTutorial, about = "The two-minute tour: tiles, gestures, metric types")
        }
        },
        EuSettingsGroup(
            "notes", "Notes and imports", "Where new notes go; bringing in notes, Habits, voice notes.", Icons.Outlined.Description,
            listOfNotNull(
                EuSetting("New notes go to", "compose unsorted drawer inbox loose notes"),
                EuSetting("Import a folder of notes…", "vault markdown obsidian"),
                EuSetting("Import from Habits…", "loop habit tracker zip"),
                EuSetting("Import voice notes…", "audio recordings"),
            ),
        ) {
        EuSettingAnchor("New notes go to", "Import a folder of notes…") {
        // ── Import a folder of notes ──────────────────────────────────────
        // The one-time switch: a vault or folder of markdown copied in as a
        // new cabinet (or a new room). Record-level, so it lives here.
        var importUri by remember { mutableStateOf<Uri?>(null) }
        val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
        ) { uri -> if (uri != null) importUri = uri }
        val importProgress by viewModel.importer.progress.collectAsStateWithLifecycle()
        Text(
            text  = "Notes",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        // ── New notes go to ───────────────────────────────────────────────
        // Where the compose button's loose notes start (§16): Unsorted by
        // default; Home, or any drawer — a vault person points it at their
        // own inbox. Device-local. Standing in a drawer always wins.
        val newNotesKey by viewModel.newNotesGoTo.collectAsStateWithLifecycle()
        var newNotesLabel by remember { mutableStateOf("") }
        LaunchedEffect(newNotesKey) { newNotesLabel = viewModel.newNotesGoToLabel() }
        var newNotesDests by remember { mutableStateOf<List<com.eumeter.ui.cabinet.WindowDestination>?>(null) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("New notes go to", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Where a note from the compose button starts until you file it. " +
                        "Inside a cabinet, a new note is housed there. Home is a choice here, not the default.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { newNotesDests = null; folderScope.launch { newNotesDests = viewModel.newNoteDestinations() } }) {
                Text(newNotesLabel.ifBlank { "Unsorted" }, maxLines = 1)
            }
        }
        newNotesDests?.let { dests ->
            com.eumeter.ui.cabinet.WindowDestinationDialog(
                title = "New notes go to",
                destinations = dests,
                blurb = "Loose notes start here. You can file each one from its editor.",
                onPick = { d -> viewModel.setNewNotesGoTo(d.key); newNotesDests = null },
                onDismiss = { newNotesDests = null },
            )
        }
        Spacer(Modifier.height(8.dp))
        FilledTonalButton(onClick = { importLauncher.launch(null) }) {
            EuLabel("Import a folder of notes\u2026")
        }
        Text(
            text  = "Copy a vault or folder of markdown in: every note filed where its folder was. " +
                "One-time; the source is never touched.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        importUri?.let { uri ->
            VaultImportDialog(
                uri           = uri,
                plan          = { viewModel.importer.plan(uri) },
                inDrawer      = null,
                inRoom        = null,
                roomParentUid = null,
                onStart       = { dest -> viewModel.importer.start(uri, dest); importUri = null },
                onDismiss     = { importUri = null },
            )
        }
        importProgress?.let { prog ->
            VaultImportProgressDialog(prog = prog, onClear = { viewModel.importer.clear() })
        }
        }
        gap()
        EuSettingAnchor("Import from Habits…") {
        // ── Import from Habits ────────────────────────────────────────────
        // History from the Habits app (Loop Habit Tracker), as data: one
        // archived metric per habit, one entry per day it was checked — in
        // the record, kept off home (Jim, 2026-09-30: "just include in the
        // record the data as data"). A plan is shown before anything is
        // written; importing the same export twice adds nothing.
        var habitsUri by remember { mutableStateOf<Uri?>(null) }
        var habitsPlan by remember { mutableStateOf<com.eumeter.app.domain.sync.HabitsExport.Plan?>(null) }
        var habitsFailed by remember { mutableStateOf(false) }
        val habitsLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
        ) { uri -> if (uri != null) { habitsPlan = null; habitsFailed = false; habitsUri = uri } }
        LaunchedEffect(habitsUri) {
            val uri = habitsUri ?: return@LaunchedEffect
            val plan = viewModel.habitsImporter.plan(uri)
            if (plan == null) habitsFailed = true else habitsPlan = plan
        }
        val habitsProgress by viewModel.habitsImporter.progress.collectAsStateWithLifecycle()
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = {
            // Loop writes a zip; some file apps report it as a plain stream.
            habitsLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
        }) {
            EuLabel("Import from Habits…")
        }
        Text(
            text  = "A Loop Habit Tracker export (.zip): each habit becomes an archived metric, " +
                "each checked day an entry. Kept off home; the file is never touched.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        habitsUri?.let {
            com.eumeter.ui.importing.HabitsImportDialog(
                plan      = habitsPlan,
                failed    = habitsFailed,
                onImport  = { plan -> viewModel.habitsImporter.start(plan); habitsUri = null },
                onDismiss = { habitsUri = null },
            )
        }
        habitsProgress?.let { prog ->
            com.eumeter.ui.importing.HabitsImportProgressDialog(prog = prog, onClear = { viewModel.habitsImporter.clear() })
        }
        }
        gap()
        EuSettingAnchor("Import voice notes…") {
        // ── Import voice notes ────────────────────────────────────────────
        // Recordings made elsewhere, each confirmed — when, a note, tags —
        // before it is registered as one of the record's own (Jim,
        // 2026-09-30). The files are copied into the record's audio folder;
        // the originals stay where they are.
        var voiceUris by remember { mutableStateOf<List<Uri>?>(null) }
        val voiceLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments(),
        ) { uris -> if (uris.isNotEmpty()) voiceUris = uris }
        val voiceProgress by viewModel.voiceImporter.progress.collectAsStateWithLifecycle()
        val voiceTags by viewModel.availableTagNames.collectAsStateWithLifecycle()
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = { voiceLauncher.launch(arrayOf("audio/*")) }) {
            EuLabel("Import voice notes…")
        }
        Text(
            text  = "Recordings from another app. Each one is shown with its time and length to " +
                "confirm or correct, with a note and tags if you like, before it joins the record.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        voiceUris?.let { uris ->
            VoiceImportDialog(
                uris          = uris,
                inspect       = { viewModel.voiceImporter.inspect(uris) },
                availableTags = voiceTags,
                onCreateTag   = { viewModel.addTag(it) },
                onStart       = { items -> viewModel.voiceImporter.start(items); voiceUris = null },
                onDismiss     = { voiceUris = null },
            )
        }
        voiceProgress?.let { prog ->
            VoiceImportProgressDialog(prog = prog, onClear = { viewModel.voiceImporter.clear() })
        }
        }
        },
        EuSettingsGroup(
            "storage", "Storage", "The folder your record writes to, Android backup, diagnostics.", Icons.Outlined.Folder,
            listOfNotNull(
                EuSetting("Storage folder", "record files location choose folder"),
                EuSetting("Include in Android backup", "google cloud device backup"),
                EuSetting("Diagnostics", "freeze log alarm log animation playground build"),
            ),
        ) {
        EuSettingAnchor("Storage folder", "Include in Android backup") {
        // ── Storage folder ────────────────────────────────────────────────
        Text(
            text  = "Storage folder",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = "Your record writes here as plain files, a folder on this " +
                "phone. eumeter records and never touches the internet; all " +
                "backup and sync go through the eusync companion, which carries " +
                "this folder (and shared rooms) between devices and people.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier
                .fillMaxWidth()
                .clickable { folderPickerLauncher.launch(documentsInitialUri()) }
                .padding(vertical = 12.dp),
        ) {
            Text(
                text     = folderDisplayName ?: "Not set",
                style    = MaterialTheme.typography.bodyMedium,
                color    = if (folderDisplayName != null)
                    MaterialTheme.colorScheme.onSurface
                else
                    MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector        = Icons.AutoMirrored.Outlined.ArrowForwardIos,
                contentDescription = "Choose folder",
                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(10.dp))
        // ANDROID'S OWN BACKUP — gated on explicit consent (Jim: nothing
        // is cloud-stored that the user hasn't expressly approved). Off,
        // the record leaves this phone only through eusync. Phone-to-phone
        // transfer during a move works either way.
        val backupPrefs = remember {
            context.getSharedPreferences(
                EumeterBackupAgent.PREFS, android.content.Context.MODE_PRIVATE,
            )
        }
        var cloudBackupOk by remember {
            mutableStateOf(backupPrefs.getBoolean(EumeterBackupAgent.KEY_CLOUD_OK, false))
        }
        EuSwitchRow(
            "Include in Android backup",
            cloudBackupOk,
            onChange = {
                    cloudBackupOk = it
                    backupPrefs.edit()
                        .putBoolean(EumeterBackupAgent.KEY_CLOUD_OK, it)
                        .putBoolean(EumeterBackupAgent.KEY_ASKED, true)
                        .apply()
                },
            about = "Lets Android copy your record into your Google " +
                        "account's device backup. Off: it leaves this phone " +
                        "only through eusync.",
        )
        }
        gap()
        EuSettingAnchor("Diagnostics") {
        // ── Diagnostics: the logs and the playground, folded (Jim: sleek
        // until asked). Above eusync, which stays the LAST thing in Settings
        // — findable at the bottom, never pushed.
        Spacer(Modifier.height(16.dp))
        var diagnosticsOpen by rememberSaveable { mutableStateOf(false) }
        com.eumeter.look.EuFoldHeader("Diagnostics", 3, diagnosticsOpen) { diagnosticsOpen = !diagnosticsOpen }
        if (diagnosticsOpen) {
            // THE FREEZE LOG, sendable. FreezeWatch records every main-thread
            // stall to filesDir/freeze.log; "leaving a room freezes the app"
            // has only ever been reasoned about from the code, and the answer
            // is in this file — so it must be possible to hand it over.
            val freezeCtx = androidx.compose.ui.platform.LocalContext.current
            TextButton(onClick = {
                val f = java.io.File(freezeCtx.filesDir, "freeze.log")
                val freeze = if (f.exists()) runCatching { f.readText().takeLast(60_000) }.getOrDefault("")
                             else ""
                // crash.log has been written since the crash hook landed but was
                // never readable from the app — an uncaught exception on the way
                // out of a room would have sat there unseen.
                val c = java.io.File(freezeCtx.filesDir, "crash.log")
                val crash = if (c.exists()) runCatching { c.readText().takeLast(20_000) }.getOrDefault("")
                            else ""
                val text = freeze + (if (crash.isNotBlank()) "\n\n--- crash.log (tail) ---\n$crash" else "")
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "eumeter freeze log")
                    putExtra(Intent.EXTRA_TEXT, text.ifBlank { "(no stalls recorded yet)" })
                }
                freezeCtx.startActivity(Intent.createChooser(send, "Share freeze log"))
            }) {
                Text("Share freeze log\u2026", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            // THE ALARM LOG, sendable: every ring's steps (AlarmLog) — the
            // answer to "it never made a sound" is in this file.
            TextButton(onClick = {
                // Newest first: a target that cuts a long message cuts the old end.
                val text = com.eumeter.app.data.time.AlarmLog.forSharing(freezeCtx)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "eumeter alarm log")
                    putExtra(Intent.EXTRA_TEXT, if (text.isBlank()) "(no rings recorded yet)" else "eumeter alarm log, newest first\n$text")
                }
                freezeCtx.startActivity(Intent.createChooser(send, "Share alarm log"))
            }) {
                Text("Share alarm log\u2026", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }

            // A place to compare candidate animations on pretend panels (Jim,
            // 2026-10-30) — nothing there touches the record.
            TextButton(onClick = {
                freezeCtx.startActivity(Intent(freezeCtx, com.eumeter.app.ui.playground.AnimationPlaygroundActivity::class.java))
            }) {
                Text("Animation playground\u2026", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            // The build on this phone, so "is the fix on the device?" has an
            // answer — kept here with the other diagnostics, not on the page.
            Text(
                text     = "build ${com.eumeter.app.BuildConfig.BUILD_TIME}",
                style    = MaterialTheme.typography.labelSmall,
                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        }
        },
        EuSettingsGroup(
            "eusync", "eusync: backup & sync", "eumeter's side of eusync: the sync button, back up now, the last carry.", Icons.Outlined.Sync,
            listOfNotNull(
                EuSetting("eusync: backup & sync", "carry drive server device name your name"),
                EuSetting("The sync button", "quick sync full check now"),
                EuSetting("Back up now", "backup write record last backup carried"),
            ),
        ) {
        EuSettingAnchor("eusync: backup & sync") {
        // ── Backups & sync — one story (Jim): eumeter WRITES the record
        // to the storage folder; eusync CARRIES it onward. Every backup run
        // ends by handing off to eusync automatically, so this area stays
        // the one place users think about backups.
        Text(
            text  = "eusync: backup & sync",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = "This section is eumeter's side of eusync, the " +
                "companion app that does ALL carrying: backup, sync between " +
                "your devices, shared rooms. eumeter itself never touches " +
                "the internet.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        run {
            // Say what IS true for THIS setup — never imply a carrier that
            // isn't there. One story on every device (Jim): eumeter records,
            // eusync does ALL backup and sync. A folder still living in a
            // cloud provider is the legacy setup — offer the move.
            val folderAuthority = storageFolderUri?.let {
                runCatching { Uri.parse(it).authority }.getOrNull()
            }
            val folderIsCloud = storageFolderUri != null &&
                folderAuthority != "com.android.externalstorage.documents"
            Text(
                text  = when {
                    storageFolderUri == null ->
                        "Pick a storage folder above, a folder on this phone. " +
                            "Backup and sync then run through the eusync " +
                            "companion; eumeter itself never touches the internet."
                    folderIsCloud ->
                        "Your record still writes straight into your cloud " +
                            "folder, the old way. One guided minute moves it " +
                            "onto this phone and hands the carrying to eusync. " +
                            "Nothing in your cloud is deleted; other devices " +
                            "keep working unchanged."
                    eusyncInstalled ->
                        "Your record is on this phone; eusync carries it onward and " +
                            "brings other devices' changes back. \u201CBack up now\u201D " +
                            "writes and hands off in one press."
                    else ->
                        "Your record is on this phone, and staying local like " +
                            "this is fully supported: nothing ever leaves this " +
                            "device. If you want backup, other devices, or " +
                            "shared rooms, the optional eusync companion " +
                            "carries them; eumeter itself never touches the " +
                            "internet."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (folderIsCloud) {
                Spacer(Modifier.height(8.dp))
                Button(onClick = { MoveNudge.request.value = true }) {
                    EuLabel("Move record to this phone\u2026")
                }
            } else if (!eusyncInstalled && storageFolderUri != null) {
                // The store cross-link (two apps is the design): one tap to
                // the Play listing, browser fallback where Play is absent.
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = {
                    val pkg = "com.eumeter.eusync"
                    runCatching {
                        context.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                Uri.parse("market://details?id=$pkg"),
                            ),
                        )
                    }.recoverCatching {
                        context.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                Uri.parse("https://play.google.com/store/apps/details?id=$pkg"),
                            ),
                        )
                    }
                }) {
                    EuLabel("Get eusync")
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        // Names live in eusync now (Jim: identity belongs to the carrier,
        // and each room can override it). The fields below remain only as
        // the fallback when eusync isn't installed.
        if (eusyncInstalled) {
            Text(
                text  = "Your name and this device's name are set in eusync " +
                    "(Names & identity), along with a separate name for " +
                    "each shared room.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
        }
        // Device name — how this device is shown wherever a change is
        // attributed across devices ("edited on …"). Committed explicitly so
        // typing doesn't stamp a rename per keystroke.
        val deviceName by viewModel.deviceName.collectAsStateWithLifecycle()
        var deviceNameDraft by remember(deviceName) { mutableStateOf(deviceName) }
        if (!eusyncInstalled) OutlinedTextField(
            value = deviceNameDraft,
            onValueChange = { deviceNameDraft = it },
            label = { Text("Device name (shown on other devices)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            trailingIcon = {
                if (deviceNameDraft.trim() != deviceName && deviceNameDraft.isNotBlank()) {
                    TextButton(onClick = { viewModel.setDeviceName(deviceNameDraft) }) {
                        EuLabel("Save")
                    }
                }
            },
        )
        Spacer(Modifier.height(8.dp))

        // Your name — the PERSON behind this device's edits. In shared rooms
        // everyone sees who recorded what ("Jim · phone"); one person's
        // devices settle on one identity through their own sync folder.
        val userName by viewModel.userName.collectAsStateWithLifecycle()
        var userNameDraft by remember(userName) { mutableStateOf(userName) }
        if (!eusyncInstalled) OutlinedTextField(
            value = userNameDraft,
            onValueChange = { userNameDraft = it },
            label = { Text("Your name (shown in shared rooms)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            trailingIcon = {
                if (userNameDraft.trim() != userName) {
                    TextButton(onClick = { viewModel.setUserName(userNameDraft) }) {
                        EuLabel("Save")
                    }
                }
            },
        )
        Spacer(Modifier.height(8.dp))

        }
        EuSettingAnchor("The sync button") {
        // ── What the sync button does ────────────────────────────────────
        // NO SCHEDULE HERE, deliberately. WHEN syncing happens is eusync's
        // job through and through (Jim) — it runs its own timer, and it is
        // the app that knows about carriers, rooms and endpoints. eumeter
        // kept a rival schedule (manual / on open / daily / every 15 min)
        // that quietly enqueued its OWN periodic worker, so two things were
        // scheduling the same job with different ideas about it.
        //
        // What is left is the one thing eumeter's own button needs to know:
        // which of the two speeds it means.
        Text(
            text  = "The sync button",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = "eumeter records; eusync carries. Your record is written " +
                "as you use the app and whenever you leave it, and eusync " +
                "picks it up on its own schedule: set that in eusync. This " +
                "only chooses what the sync button on the home screen asks " +
                "for.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        listOf(
            "quick" to ("Quick sync" to
                "Exchanges just what changed recently: a few seconds."),
            "full" to ("Full check" to
                "Compares every file here and in the folder. Use it when you want to " +
                    "be certain nothing is missing."),
        ).forEach { (value, text) ->
            val (label, blurb) = text
            Row(
                verticalAlignment = Alignment.Top,
                modifier          = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.setSyncMode(value) },
            ) {
                RadioButton(
                    selected = syncMode == value,
                    onClick  = { viewModel.setSyncMode(value) },
                )
                Column(Modifier.padding(top = 12.dp)) {
                    Text(
                        text  = label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text  = blurb,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // BOTH SPEEDS, always reachable — whichever is the default, the other
        // is one press away. Same pair eusync itself offers.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { backupViewModel.requestQuickSync() }) {
                EuLabel("Quick sync now")
            }
            FilledTonalButton(onClick = { backupViewModel.startBackup() }) {
                EuLabel("Full check now")
            }
        }
        }
        EuSettingAnchor("Back up now") {
        Spacer(Modifier.height(12.dp))
        // IS EUSYNC ACTUALLY CARRYING? Say so plainly.
        //
        // Everything above talks TO eusync, and until now eumeter never
        // stated whether there was anything on the other end. A sync button
        // that quietly does nothing because the carrier was never set up is
        // indistinguishable from one that is working — which is exactly the
        // doubt that sent us looking for this bug in the first place.
        //
        // Three honest states, each with the action that fits it.
        run {
            val carriedAt by produceState(0L to "") {
                while (true) {
                    val p = context.getSharedPreferences(
                        "eusync_status", android.content.Context.MODE_PRIVATE,
                    )
                    value = p.getLong("at", 0L) to (p.getString("note", "") ?: "")
                    kotlinx.coroutines.delay(2_000)
                }
            }
            val (lastAt, _) = carriedAt
            val everCarried = lastAt > 0L
            val openEusync = {
                context.packageManager
                    .getLaunchIntentForPackage("com.eumeter.eusync")
                    ?.let { context.startActivity(it) }
                Unit
            }
            when {
                !eusyncInstalled -> {
                    // NEUTRAL, and no "yet" (Jim, 2026-09-01: local-only is a
                    // first-class choice, never a fault waiting to be fixed).
                    Text(
                        text  = "eusync isn't installed: your record stays on this " +
                            "phone only, which is fully supported.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Installed but it has never reported a carry: almost always
                // "opened once, never set a carrier up". Naming that is far
                // more use than a silent button.
                !everCarried -> {
                    Text(
                        text  = "eusync is installed but hasn't carried anything " +
                            "yet: it may still need a carrier (Drive, or your " +
                            "own server) choosing. Open it to finish setting up.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(6.dp))
                    FilledTonalButton(onClick = openEusync) { EuLabel("Open eusync") }
                }
                else -> {
                    val mins = (System.currentTimeMillis() - lastAt) / 60_000
                    Text(
                        text  = "eusync is carrying your record, last " +
                            // the clock hidden (EuClock): under a day, how long ago is the hour
                            if (mins < 60 * 24 && com.eumeter.look.EuClock.hidden) "today" else when {
                                mins < 1 -> "moments ago"
                                mins < 60 -> "$mins min ago"
                                mins < 60 * 24 -> "${mins / 60} h ago"
                                else -> "${mins / (60 * 24)} d ago"
                            } +
                            ". It runs on its own in the background; you don't " +
                            "need to open it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    FilledTonalButton(onClick = openEusync) { EuLabel("Open eusync") }
                }
            }
            Text(
                text  = "Carriers, shared rooms, devices, conflicts and the " +
                    "sync schedule all live there.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(8.dp))

        val isBackupRunning = backupState is BackupState.InProgress
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier
                .fillMaxWidth()
                .clickable(
                    enabled = storageFolderUri != null && !isBackupRunning,
                    onClick = { backupViewModel.startBackup() },
                )
                .padding(vertical = 12.dp),
        ) {
            val labelText = when (val s = backupState) {
                is BackupState.Idle       -> "Back up now"
                is BackupState.InProgress -> "Backing up\u2026"
                is BackupState.Success    -> {
                    val changed = s.filesWritten + s.filesCopied
                    // Only claim the hand-off when there is someone to hand to.
                    val carry = if (eusyncInstalled) " \u00b7 eusync called to carry" else ""
                    if (changed == 0) "Record written, nothing changed$carry"
                    else "Record written, $changed file${if (changed == 1) "" else "s"} updated$carry"
                }
                is BackupState.Error      -> "Not written: ${s.message}"
            }
            val labelColor = when (backupState) {
                is BackupState.Error   -> MaterialTheme.colorScheme.error
                is BackupState.Success -> MaterialTheme.colorScheme.primary
                else -> if (storageFolderUri != null)
                    MaterialTheme.colorScheme.onSurface
                else
                    MaterialTheme.colorScheme.onSurfaceVariant
            }
            Text(
                text     = labelText,
                style    = MaterialTheme.typography.bodyMedium,
                color    = labelColor,
                modifier = Modifier.weight(1f),
            )
            if (isBackupRunning) {
                CircularProgressIndicator(modifier = Modifier.padding(end = 4.dp))
            }
        }

        // eusync's own report of the last record carry — the honest second
        // half of "Back up now": eumeter writes, eusync carries, and THIS
        // line is eusync answering. Polled while the screen is open.
        run {
            // ok · note · at · running
            var carry by remember {
                mutableStateOf<CarryStatus?>(null)
            }
            LaunchedEffect(Unit) {
                while (true) {
                    val p = context.getSharedPreferences(
                        "eusync_status", android.content.Context.MODE_PRIVATE,
                    )
                    carry = if (p.contains("at")) {
                        CarryStatus(
                            ok = p.getBoolean("ok", true),
                            note = p.getString("note", "") ?: "",
                            at = p.getLong("at", 0L),
                            waiting = p.getBoolean("waiting", false),
                            // A "running" flag left behind by a process that
                            // died would say "carrying…" forever. Trust it
                            // only while it is fresh; after that fall back to
                            // the last completed outcome.
                            running = p.getBoolean("running", false) &&
                                System.currentTimeMillis() - p.getLong("at", 0L) < 60_000,
                        )
                    } else null
                    kotlinx.coroutines.delay(1_000)
                }
            }
            carry?.takeIf { it.running }?.let { status ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text  = "eusync is carrying it now: ${status.note}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            // VERIFY, don't just relay: if eumeter wrote the record after
            // eusync's last report, that report is about an OLDER record and
            // saying "carried it" would be a lie. Say what is actually true —
            // the carry is still owed.
            val lastWriteAt by viewModel.lastBackupAt.collectAsStateWithLifecycle()
            carry?.takeIf { !it.running && lastWriteAt > it.at + 5_000 }?.let {
                Text(
                    text  = "eumeter has written since eusync last carried, " +
                        "waiting for the next carry.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            carry?.takeIf { !it.running && lastWriteAt <= it.at + 5_000 }?.let { status ->
                val (ok, note, at) = status
                val mins = ((System.currentTimeMillis() - at) / 60_000L)
                val whenText = if (mins < 60 * 24 && com.eumeter.look.EuClock.hidden) "today" else when {
                    mins < 1 -> "just now"
                    mins < 60 -> "$mins min ago"
                    mins < 60 * 48 -> "${mins / 60} h ago"
                    else -> "${mins / (60 * 24)} d ago"
                }
                // A WAIT IS NOT A FAILURE. eusync standing by for the
                // network ran nothing and failed nothing; painting it red
                // as "couldn't carry it" contradicted eusync's own history,
                // which (rightly) listed no failed run (Jim).
                Text(
                    text  = when {
                        status.waiting -> "eusync is waiting to carry it: $note"
                        ok -> "eusync carried it $whenText: $note"
                        else -> "eusync couldn't carry it $whenText: $note"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        status.waiting -> MaterialTheme.colorScheme.onSurfaceVariant
                        ok -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.error
                    },
                )
            }
        }

        // What the most recent backup (manual OR nightly worker) actually
        // touched — the answer to "why did my cloud sync upload files".
        val lastBackupReport by viewModel.lastBackupReport.collectAsStateWithLifecycle()
        lastBackupReport?.let { report ->
            Text(
                text  = "Last backup: $report",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        }
        },
    )
    EuSettingsPages(
        groups, pages, onBack,
        modifier = Modifier.statusBarsPadding().navigationBarsPadding(),
        motion = motionPref != "classic",
        // ── What is recorded (docs/TRACKED.md; Jim, 2026-11-23): one step
        // from the top of Settings — every kind of data the family keeps or
        // sends, each with its real switch. It adds no setting of its own.
        lead = { EuNavRow(com.eumeter.ui.tracked.Tracked.TITLE, onClick = onTracked, about = com.eumeter.ui.tracked.Tracked.ABOUT) },
        leadWords = com.eumeter.ui.tracked.Tracked.TITLE + " " + com.eumeter.ui.tracked.Tracked.ABOUT + " tracked data privacy",
        foot = {
            Column(Modifier.fillMaxWidth()) {
            Spacer(Modifier.height(24.dp))
            Text(
                text     = "eumeter · know thyself",
                style    = MaterialTheme.typography.labelSmall,
                color    = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            }
        },
    )
}
