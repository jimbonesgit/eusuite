package com.eumeter.euinstaller

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.eumeter.euinstaller.core.Kind
import com.eumeter.euinstaller.core.Picture
import com.eumeter.euinstaller.core.latelyLine
import com.eumeter.euinstaller.shared.Device
import com.eumeter.euinstaller.shared.Item
import com.eumeter.euinstaller.shared.StoreApp
import com.eumeter.euinstaller.shared.StoreHost
import com.eumeter.euinstaller.shared.StoreUi
import com.eumeter.euinstaller.shared.seen
import com.eumeter.look.EuFamily
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTheme
import com.eumeter.look.euDark
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Bumped when the page comes back (an install allowed in Android's settings, an app removed meanwhile). */
    private var back by mutableIntStateOf(0)
    /** The app whose page a family link asked for (eumeter's tile of an app that is not here), until the store shows it. */
    private var pageWanted by mutableStateOf<String?>(null)

    private fun asked(i: Intent?) { com.eumeter.euinstaller.shared.pageAsked(i?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString)?.let { pageWanted = it } }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); asked(intent) }

    override fun onCreate(savedInstanceState: Bundle?) {
        com.eumeter.look.euBarsAtStart(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) asked(intent)
        EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        setContent {
            val dark = euDark()
            com.eumeter.look.EuBars(this@MainActivity, dark)
            EuFamily(dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    com.eumeter.look.EuClockBar(window) { InstallerApp(back, pageWanted) { pageWanted = null } }
                }
            }
        }
    }

    override fun onResume() { super.onResume(); Updater.resumed(); back++ }
    override fun onPause() { Updater.paused(this); super.onPause() }

    /** One Back = one step (the family's fix, found in eufiles 2026-11-18). */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

/** What this phone, or TV, does its own way; the screens are shared/ (the computer's window draws the same). */
private class PhoneHost(private val ctx: Context, override val device: Device) : StoreHost {
    private fun row(app: String) = Updater.ui.value.rows.firstOrNull { it.name == app }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun check() { scope.launch { Updater.check(ctx) } }
    override fun install(apps: List<String>) = Updater.enqueue(ctx, apps.mapNotNull { row(it)?.build?.pkg })
    override fun stop(app: String) { row(app)?.let { Updater.stop(ctx, it.build.pkg) } }
    override fun open(app: String) { row(app)?.let { r -> Updater.front(ctx, r.build.pkg)?.let { go(it) } } }
    override val about: (String) -> Unit = { app -> row(app)?.let { go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${it.build.pkg}"))) } }
    override val remove: ((String) -> Unit)? = null   // (Android's own page does it: asking Android from here takes one more permission)
    override fun allow(app: String) { row(app)?.let { Updater.confirm(ctx, it.build.pkg) } }
    override fun allowInstalling() {
        // (some TVs have only the list of apps, or only the settings' front, not euinstaller's own line)
        listOf(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")),
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES), Intent(Settings.ACTION_SECURITY_SETTINGS), Intent(Settings.ACTION_SETTINGS))
            .firstOrNull { go(it) }
    }
    override fun link(url: String) { go(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    private fun go(i: Intent) = runCatching { ctx.startActivity(i) }.isSuccess

    override fun tryEarly(on: Boolean) = Updater.tryEarly(ctx, on)
    override fun picture(p: Picture): ByteArray? = Updater.ui.value.index?.let { Updater.shelf(ctx).picture(it.base, p) }
    override fun decode(bytes: ByteArray): ImageBitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

    @Composable override fun Settings() {
        val store = remember { Store(ctx) }
        var auto by remember { mutableStateOf(store.auto) }
        var tell by remember { mutableStateOf(store.tell) }
        val askTell = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { given -> tell = given; store.tell = given }
        val tv = device == Device.TV
        EuSwitchRow("Update by itself", auto, { on -> auto = on; store.auto = on; Updater.schedule(ctx) }, modifier = Modifier.seen(tv),
            about = "Once a day on Wi-Fi: newer builds of the apps you have. New apps only when you choose them.")
        EuSwitchRow("Tell me when an update needs me", tell, { on ->
            if (on && Build.VERSION.SDK_INT >= 33) askTell.launch(Manifest.permission.POST_NOTIFICATIONS)
            else { tell = on; store.tell = on }
        }, modifier = Modifier.seen(tv), about = "Android asks before some updates. Off: they wait here for you.")
        // what is still asked, and by whom, in one place (Jim, 2026-12-21)
        com.eumeter.euinstaller.shared.AsksWords(tv, Build.VERSION.SDK_INT >= 31)
    }

    @Composable override fun Back(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)

    override val self: String by lazy {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        "euinstaller ${info.versionName}, put on ${com.eumeter.euinstaller.shared.day(info.lastUpdateTime)}."
    }
}

@Composable
fun InstallerApp(back: Int, page: String? = null, onPage: () -> Unit = {}) {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }
    val up by Updater.ui.collectAsState()
    val host = remember { PhoneHost(ctx, if (Updater.isTv(ctx)) Device.TV else Device.PHONE) }
    var mayInstall by remember { mutableStateOf(ctx.packageManager.canRequestPackageInstalls()) }
    LaunchedEffect(back) {
        mayInstall = ctx.packageManager.canRequestPackageInstalls()
        val first = up.index == null
        Updater.known(ctx)   // what is known already, at once; then the check
        if (first || System.currentTimeMillis() - store.lastCheck > 10 * 60_000L) Updater.check(ctx) else Updater.refresh(ctx)
    }
    // the screen does not go dark by itself while something is being put on and this page is looked at
    val view = androidx.compose.ui.platform.LocalView.current
    val busy = up.now != null
    androidx.compose.runtime.DisposableEffect(busy) { view.keepScreenOn = busy; onDispose { view.keepScreenOn = false } }
    val ui = remember(up, mayInstall) { storeUi(up, mayInstall, store.lastCheck, host.device) }
    Box(Modifier.fillMaxSize().statusBarsPadding()) { StoreApp(ui, host, page, onPage) }
}

/** The phone's rows, and the pages of the apps made only for a computer, as the shared screens take them. */
private fun storeUi(up: Updater.Ui, mayInstall: Boolean, lastCheck: Long, device: Device): StoreUi {
    fun nameOf(pkg: String) = up.rows.firstOrNull { it.build.pkg == pkg }?.name ?: pkg
    val here = up.rows.map { r ->
        val b = r.build; val kind = r.kind
        Item(app = r.name, pkg = b.pkg, name = r.name, line = up.book?.pages?.get(r.name)?.line ?: r.what, kind = kind,
            built = b.built, size = b.size, version = b.versionName,
            installed = r.have != null, installedVersion = r.have?.versionName, installedAt = r.have?.lastUpdate ?: 0, canOpen = r.canOpen && r.have != null && r.name != "euinstaller",
            waiting = b.pkg in up.waiting, note = r.asksNote, early = b.early != null, onEarly = r.onEarly)
    }
    val known = here.map { it.app }.toSet()
    val elsewhere = if (device == Device.TV) emptyList() else up.book?.let { k -> k.order.mapNotNull { k.pages[it] } }.orEmpty()
        .filter { it.app !in known && "phone" !in it.platforms }.map { Item(it.app, null, it.app, it.line, kind = null) }
    return StoreUi(here + elsewhere, up.book, up.index?.release.orEmpty(), up.checking, up.now?.let(::nameOf), up.doing, up.progress, up.queued.map(::nameOf), up.canStop,
        trouble = up.trouble, quiet = up.trouble == NOT_PUBLISHED, lastCheck = lastCheck, mayInstall = mayInstall,
        said = up.said, lately = up.lately.map(::latelyLine),
        early = up.early, earlyRelease = up.index?.early?.release.orEmpty(), earlySaid = up.earlySaid)
}
