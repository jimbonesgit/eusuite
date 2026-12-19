package com.eumeter.euinstaller

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.eumeter.euinstaller.core.Kind
import com.eumeter.look.EuFamily
import com.eumeter.look.EuLabel
import com.eumeter.look.EuNavRow
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTheme
import com.eumeter.look.EuTopBar
import com.eumeter.look.euDark
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Bumped when the page comes back (an install allowed in Android's settings, an app removed meanwhile). */
    private var back by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        com.eumeter.look.euBarsAtStart(this)
        super.onCreate(savedInstanceState)
        EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        setContent {
            val dark = euDark()
            com.eumeter.look.EuBars(this@MainActivity, dark)
            EuFamily(dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    com.eumeter.look.EuClockBar(window) { InstallerApp(back) }
                }
            }
        }
    }

    override fun onResume() { super.onResume(); Updater.foreground = true; back++ }
    override fun onPause() { Updater.foreground = false; super.onPause() }

    /** One Back = one step (the family's fix, found in eufiles 2026-11-18). */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

@Composable
fun InstallerApp(back: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { Store(ctx) }
    val ui by Updater.ui.collectAsState()
    var auto by remember { mutableStateOf(store.auto) }
    var tell by remember { mutableStateOf(store.tell) }
    var mayInstall by remember { mutableStateOf(ctx.packageManager.canRequestPackageInstalls()) }
    val askTell = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { given -> tell = given; store.tell = given }

    LaunchedEffect(back) {
        mayInstall = ctx.packageManager.canRequestPackageInstalls()
        if (ui.index == null || System.currentTimeMillis() - store.lastCheck > 10 * 60_000L) Updater.check(ctx) else Updater.refresh(ctx)
    }
    val busy = ui.doing != null
    val tv = remember { Updater.isTv(ctx) }
    val first = remember { FocusRequester() }
    // on a TV the remote starts somewhere: at the first thing that can be pressed
    LaunchedEffect(tv, ui.rows.isEmpty(), mayInstall) { if (tv) runCatching { first.requestFocus() } }
    fun install(r: Updater.Row) { val ix = ui.index ?: return; scope.launch { Updater.install(ctx, r.build, ix) } }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        EuTopBar("euinstaller", onBack = null)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            // (a TV may cut off its edges, so its page keeps further in)
            .padding(horizontal = if (tv) 48.dp else 16.dp, vertical = if (tv) 24.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {

            if (!mayInstall) {
                EuNavRow("Allow euinstaller to install apps", modifier = Modifier.focusRequester(first).seen(tv), onClick = {
                    // (some TVs have only the list of apps, or only the settings' front, not euinstaller's own line)
                    listOf(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")),
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES), Intent(Settings.ACTION_SECURITY_SETTINGS), Intent(Settings.ACTION_SETTINGS))
                        .firstOrNull { i -> runCatching { ctx.startActivity(i) }.isSuccess }
                }, about = "Android asks this once. Until then nothing can be installed or updated.")
                HorizontalDivider()
            }

            ui.doing?.let { doing ->
                Text(doing, style = MaterialTheme.typography.bodyMedium)
                val p = ui.progress
                if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            ui.trouble?.let { Copyable(tv) { Text(it, style = MaterialTheme.typography.bodyMedium, color = if (it == NOT_PUBLISHED) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error) } }

            val have = ui.rows.filter { it.kind != Kind.GET && !(it.kind == Kind.NEEDS_ANDROID && it.installedVersion == null) }
            val more = ui.rows - have.toSet()
            val due = have.filter { it.kind == Kind.UPDATE }

            if (have.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EuSection(if (tv) "On this TV" else "On this phone", modifier = Modifier.weight(1f))
                    if (due.size > 1) FilledTonalButton(modifier = Modifier.seen(tv), enabled = !busy && mayInstall, onClick = {
                        val ix = ui.index ?: return@FilledTonalButton
                        scope.launch { for (r in due.sortedBy { it.build.pkg == ctx.packageName }) Updater.install(ctx, r.build, ix) }
                    }) { EuLabel("Update all") }
                }
                have.forEach { r -> AppRow(r, tv, r.build.pkg in ui.waiting, busy || !mayInstall, { install(r) }) { Updater.confirm(ctx, r.build.pkg) } }
            }
            if (more.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                if (tv) EuSection("For this TV", about = "The rest of the family is for phones and computers.")
                else EuSection("More of the family", about = "Each works alone; together they share what you allow.")
                more.forEach { r -> AppRow(r, tv, r.build.pkg in ui.waiting, busy || !mayInstall, { install(r) }) { Updater.confirm(ctx, r.build.pkg) } }
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
            EuSwitchRow("Update by itself", auto, { on -> auto = on; store.auto = on; Updater.schedule(ctx) }, modifier = Modifier.seen(tv),
                about = "Once a day on Wi-Fi: newer builds of the apps you have. New apps only when you choose them.")
            EuSwitchRow("Tell me when an update needs me", tell, { on ->
                if (on && Build.VERSION.SDK_INT >= 33) askTell.launch(Manifest.permission.POST_NOTIFICATIONS)
                else { tell = on; store.tell = on }
            }, modifier = Modifier.seen(tv), about = "Android asks before some updates. Off: they wait here for you.")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Copyable(tv, Modifier.weight(1f)) {
                    Column {
                        val when_ = if (store.lastCheck == 0L) "Not looked yet" else "Looked " + DateUtils.getRelativeTimeSpanString(store.lastCheck)
                        Text(when_, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        store.lastResult?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text("From github.com/jimbonesgit/eusuite, each file checked against the family's signed list.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(modifier = (if (mayInstall) Modifier.focusRequester(first) else Modifier).seen(tv), enabled = !busy, onClick = { scope.launch { Updater.check(ctx) } }) { EuLabel("Look now") }
            }
        }
    }
}

@Composable
private fun AppRow(r: Updater.Row, tv: Boolean, waiting: Boolean, disabled: Boolean, onInstall: () -> Unit, onConfirm: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Copyable(tv, Modifier.weight(1f)) {
            Column {
                Text(r.name, style = MaterialTheme.typography.bodyLarge)
                val line = when (r.kind) {
                    Kind.UP_TO_DATE -> "Up to date"
                    Kind.UPDATE -> "A newer build, of ${shortDate(r.build.built)}"
                    Kind.NEWER_HERE -> if (tv) "This TV's build is newer than the public one" else "This phone's build is newer than the public one"
                    Kind.NEEDS_ANDROID -> "Needs a newer Android"
                    Kind.GET -> r.what
                }
                if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(8.dp))
        when {
            waiting -> FilledTonalButton(modifier = Modifier.seen(tv), onClick = onConfirm) { EuLabel("Allow") }
            r.kind == Kind.UPDATE -> FilledTonalButton(modifier = Modifier.seen(tv), enabled = !disabled, onClick = onInstall) { EuLabel("Update") }
            r.kind == Kind.GET -> FilledTonalButton(modifier = Modifier.seen(tv), enabled = !disabled, onClick = onInstall) { EuLabel("Get") }
        }
    }
}

/** On a TV, where the remote is: a line round what OK would press (a phone needs none, and gets none). */
@Composable
private fun Modifier.seen(tv: Boolean): Modifier {
    if (!tv) return this
    var on by remember { mutableStateOf(false) }
    return onFocusChanged { on = it.hasFocus }
        .border(2.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(20.dp)).padding(4.dp)
}

/** Text that can be copied; on a TV plain text, or the remote would stop at every line of it with nothing to press. */
@Composable
private fun Copyable(tv: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (tv) Box(modifier) { content() } else SelectionContainer(modifier) { content() }
}

private fun shortDate(ms: Long): String = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(ms))
