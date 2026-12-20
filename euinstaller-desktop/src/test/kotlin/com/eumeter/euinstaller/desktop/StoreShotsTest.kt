package com.eumeter.euinstaller.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import com.eumeter.euinstaller.shared.Device
import com.eumeter.euinstaller.shared.StoreApp
import com.eumeter.euinstaller.shared.StoreHost
import com.eumeter.look.EuFamily
import org.jetbrains.skia.EncodedImageFormat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * euinstaller's pictures for its store page (store/README.md): the real pages (STORE_REL: a folder store/build.py and make-index.py
 * have filled) over a made-up computer, the list signed with the test's own key. Nothing is fetched, nothing installed.
 * Does nothing unless STORE_SHOTS names a folder.
 */
class StoreShotsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun pictures() {
        val out = System.getenv("STORE_SHOTS")?.let { File(it).apply { mkdirs() } }; val rel = System.getenv("STORE_REL")?.let(::File); assumeTrue(out != null && rel != null)
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val pem = "-----BEGIN PUBLIC KEY-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.public.encoded) + "\n-----END PUBLIC KEY-----"
        val real = JSONObject(File(rel, "eu-index.json").readText())
        val apps = "eumeter eusync euhome eusafe eumessages eumail eubrowser eufiles euview euoffice eubooks eureferences eucalendar eutime euweather eustudio eutube euinstaller".split(" ")
        val list = JSONObject().put("format", 1).put("published", "2026-12-20T00:00:00Z").put("release", "2026-12-20").put("base", "https://example.invalid/").put("commit", "abc1234").put("phone", JSONArray()).put("store", real.getJSONObject("store"))
            .put("computer", JSONArray(apps.mapIndexed { n, a -> JSONObject(mapOf("app" to a, "package" to a, "file" to "${a}_1_amd64.deb", "size" to 21_000_000 + n * 3_700_000, "sha256" to com.eumeter.euinstaller.core.Family.sha256(a.toByteArray()), "built" to "2026-12-20T09:00:00Z", "version" to "0.3.0", "arch" to "amd64")) })).toString().toByteArray()
        val built = 1_797_757_200_000   // 2026-12-20 09:00 UTC
        val late = setOf("eubrowser", "eustudio", "euview"); val none = setOf("eureferences", "eubooks", "euoffice")
        val c = Computer(Places(state = File(tmp.root, "state"), config = File(tmp.root, "config"), cache = File(tmp.root, "cache"), key = pem, asRoot = listOf("false"), home = tmp.root,
            packages = { (apps - none).joinToString("\n") { "$it installed ${if (it in late) "0.2.9" else "0.3.0"}" } }, since = { if (it in late) built - 86_400_000L * 3 else built + 3_600_000 }, arch = "amd64",
            get = { url, _ -> val name = url.substringAfterLast('/')
                if (name.endsWith(".sig")) Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(list); sign() } else if (name == "eu-index.json") list else File(rel, name).readBytes() }))
        // what came from the list says so, so nothing here reads as a build of one's own
        for (a in apps - none) File(tmp.root, "state/current/$a.deb").apply { parentFile.mkdirs(); writeText(if (a in late) "older" else a) }
        c.check(); assertNull(c.ui.value.trouble)
        val backs = DeskBack(); val host = DeskHost(c, backs); val k = 1.5f
        val scene = ImageComposeScene((1120 * k).toInt(), (720 * k).toInt(), Density(k)) { EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { val ui by c.ui.collectAsState(); StoreApp(ui, host) } } }
        var t = 0L
        fun pump(n: Int = 90) = repeat(n) { scene.render(t * 1_000_000); Thread.sleep(8); t += 16 }
        fun shot(name: String) { pump(); File(out, "$name.png").writeBytes(scene.render(t * 1_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes) }
        fun click(x: Float, y: Float) { for (e in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) scene.sendPointerEvent(e, Offset(x * k, y * k), type = PointerType.Mouse); pump() }
        try {
            shot("euinstaller-computer"); click(40f, 110f); shot("euinstaller-computer-updates"); click(40f, 40f); click(400f, 215f); shot("euinstaller-computer-page")
        } finally { scene.close() }
        // a TV's, from the same screens: a TV is offered eutube and euinstaller
        val tvHost = object : StoreHost by host {
            override val device = Device.TV
            override val remove: ((String) -> Unit)? = null
            @Composable override fun Settings() = host.Settings()
            @Composable override fun Back(enabled: Boolean, onBack: () -> Unit) = host.Back(enabled, onBack)
        }
        val onTv = c.ui.value.run { copy(items = listOf("eutube", "euinstaller").mapNotNull { item(it) }.map { it.copy(canExchange = false, canOpen = it.app == "eutube") }) }
        val tv = ImageComposeScene(1920, 1080, Density(2f)) { EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { StoreApp(onTv, tvHost, "eutube") } } }
        try {
            repeat(90) { tv.render(t * 1_000_000); Thread.sleep(8); t += 16 }
            File(out, "euinstaller-tv.png").writeBytes(tv.render(t * 1_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        } finally { tv.close() }
    }
}
