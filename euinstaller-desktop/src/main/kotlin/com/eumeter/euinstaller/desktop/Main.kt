package com.eumeter.euinstaller.desktop

import com.eumeter.look.desk.euMouseBack
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.common.EuApps
import com.eumeter.desk.FamilyOpen
import com.eumeter.desk.FamilySocket
import com.eumeter.look.EuFamily
import com.eumeter.look.EuTheme
import com.eumeter.look.euDark
import java.io.File
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.eumeter.euinstaller.core.Picture
import com.eumeter.euinstaller.shared.Device
import com.eumeter.euinstaller.shared.StoreApp
import com.eumeter.euinstaller.shared.StoreHost
import com.eumeter.look.EuSwitchRow
import java.util.concurrent.Executors

/** Back on the computer: the family's own (eu-look/desktop DeskBack: Escape, Alt+Left, the mouse's back button). */
typealias DeskBack = com.eumeter.look.desk.DeskBack

/** Everything that reads, downloads or waits for the helper, one after another and off the window's thread. */
private val line = Executors.newSingleThreadExecutor { r -> Thread(r, "euinstaller-work").apply { isDaemon = true } }
/** The list is read beside it, so an install under way does not hold up a look. */
private fun off(work: () -> Unit) { Thread({ runCatching(work) }, "euinstaller-look").apply { isDaemon = true }.start() }

/** What only the computer does (shared/Host.kt). */
class DeskHost(private val computer: Computer, private val backs: DeskBack) : StoreHost {
    override val device = Device.COMPUTER
    override fun check() = off { computer.known(); computer.check() }
    override fun install(apps: List<String>) { line.execute { computer.install(apps) } }
    override fun stop(app: String) {}   // (one password, one run of the helper: it is let finish)
    override fun open(app: String) = off { computer.open(app) }
    override val about: ((String) -> Unit)? = null
    override val remove: (String) -> Unit = { app -> line.execute { computer.remove(app) } }
    override val close: (String) -> Unit = { app -> off { computer.close(app) } }
    override fun tryEarly(on: Boolean) { line.execute { computer.tryEarly(on) } }
    override fun allow(app: String) {}
    override fun allowInstalling() {}
    /** The person's default browser, whichever it is. */
    override fun link(url: String) = off { ProcessBuilder("xdg-open", url).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start() }
    override fun picture(p: Picture): ByteArray? = computer.picture(p)
    override fun decode(bytes: ByteArray): ImageBitmap? = runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

    @Composable override fun Settings() {
        var auto by remember { mutableStateOf(computer.auto()) }
        EuSwitchRow("Update by itself", auto, { on -> auto = on; line.execute { auto = computer.auto(on) } },
            about = "Once a day: newer builds of the apps you have are fetched, and each goes on when you next close that app. New apps only when you choose them. Changing this asks for your password.")
    }

    @Composable override fun Back(enabled: Boolean, onBack: () -> Unit) = backs.Register(enabled, onBack)
    override val self = "euinstaller for this computer. Putting an app on, or taking one off, asks for your password; updates by themselves do not."
}

/** Its one page as a tab other family apps can take, and their tabs over it (docs/SHARED_TABS.md §14). */
private val pageTabs = com.eumeter.look.desk.OnePageTabs("euinstaller", closedThere = { quitNow() })
@Volatile private var quitNow: () -> Unit = {}

/** The app whose page another family app asked for (eu://euinstaller/app/<name>), until the store shows it. */
private var pageWanted by mutableStateOf<String?>(null)

/** euinstaller's family socket (eu-desk): `show`, `status`, `open`, `tab` (shared tabs). It offers nothing else: no app can ask it to install. */
private val door = FamilySocket("euinstaller", offers = listOf("open", com.eumeter.desk.TabWire.OP)) { op, req ->
    when (op) {
        com.eumeter.desk.TabWire.OP -> pageTabs.answer(req)
        "show", "open" -> { com.eumeter.euinstaller.shared.pageAsked(req.optString("link"))?.let { pageWanted = it }; com.eumeter.desk.SelfWindow.raise(); FamilySocket.ok() }
        "status" -> FamilySocket.ok()
        else -> null
    }
}

fun main(args: Array<String>) {
    // one euinstaller: a second start brings the open window forward
    if (!door.start() && !com.eumeter.desk.SelfWindow.secondCopyAllowed) { FamilyOpen.handOver(EuApps.EUINSTALLER.name, args); return }
    pageWanted = com.eumeter.euinstaller.shared.pageAsked(FamilyOpen.linkArg(args))
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("euinstaller") { com.eumeter.look.EuTide.enabled = it }
    EuTheme.keptIn(com.eumeter.desk.ThemePref.get("euinstaller")) { com.eumeter.desk.ThemePref.set("euinstaller", it) }
    val backs = DeskBack()
    val computer = Computer()
    val host = DeskHost(computer, backs)
    host.check()
    application {
        // WM_CLASS "euinstaller", so the dock matches the program (the family's fix)
        remember {
            runCatching {
                val tk = java.awt.Toolkit.getDefaultToolkit()
                tk.javaClass.getDeclaredField("awtAppClassName").apply { isAccessible = true }.set(tk, "euinstaller")
            }
        }
        val quit = { pageTabs.quit { exitApplication() } }
        quitNow = { javax.swing.SwingUtilities.invokeLater { quit() } }
        // asked to quit on the family socket (euinstaller, for an update that waits): its own Quit (eu-desk FamilyQuit)
        com.eumeter.desk.FamilyQuit.way = quitNow
        val page: @Composable () -> Unit = {
            run {
                EuFamily(euDark()) {
                    Surface(Modifier.fillMaxSize().euMouseBack { backs.back() }, color = MaterialTheme.colorScheme.background) {
                        val ui by computer.ui.collectAsState()
                        StoreApp(ui, host, pageWanted) { pageWanted = null }
                    }
                }
            }
        }
        // its page lent to another family app: drawn there, in a window of its own (eu-look/desktop OnePageTabs)
        com.eumeter.look.desk.OnePageLent(pageTabs, androidx.compose.ui.res.painterResource("euinstaller-icon.png")) { page() }
        Window(
            onCloseRequest = { quit() },
            visible = !pageTabs.away || pageTabs.extras.guests.isNotEmpty(),
            title = "euinstaller",
            icon = androidx.compose.ui.res.painterResource("euinstaller-icon.png"),
            // made where it was left, so its first frame is there (eu-desk WindowMemory.opening)
            state = run {
                val o = remember { com.eumeter.desk.WindowMemory.opening("euinstaller", 1040, 760, decorated = true) }
                rememberWindowState(
                    placement = if (o.maximized) androidx.compose.ui.window.WindowPlacement.Maximized else androidx.compose.ui.window.WindowPlacement.Floating,
                    position = if (o.x != null && o.y != null) androidx.compose.ui.window.WindowPosition((o.x ?: 0).dp, (o.y ?: 0).dp) else androidx.compose.ui.window.WindowPosition.PlatformDefault,
                    size = DpSize(o.width.dp, o.height.dp),
                )
            },
            onPreviewKeyEvent = { backs.key(it) },
        ) {
            DisposableEffect(window) { val m = com.eumeter.desk.WindowMemory.follow(window, "euinstaller"); onDispose { m.close() } }
            // the window came back to the front: an app may have been closed, and its new version be on, meanwhile
            DisposableEffect(window) {
                val l = object : java.awt.event.WindowAdapter() { override fun windowActivated(e: java.awt.event.WindowEvent?) { off { computer.look() } } }
                window.addWindowListener(l)
                onDispose { window.removeWindowListener(l) }
            }
            com.eumeter.look.desk.OnePageStrip(pageTabs, window, close = { quit() }) { page() }
        }
    }
}

