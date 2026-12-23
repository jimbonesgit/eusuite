package com.eumeter.euweather

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.desktop.DeskBack
import com.eumeter.euweather.desktop.DeskEnv
import com.eumeter.euweather.desktop.DeskHost
import com.eumeter.look.desk.euMouseBack
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * THE SEARCH FIELD EMPTIES WHEN THE PLACE FOUND IS LEFT (Jim, 2026-12-23: "after leaving a searched place the name
 * remains in search bar area not cleared, should clear when done"). The whole app, off-screen: a made-up town is
 * found on the Find page and opened; while it is open the field keeps its name; then it is left each way there is
 * and the field must be empty and the list as it was: Back as the host hands it; on the computer the Escape key and
 * Alt+Left through the window's own key door (DeskBack.key) and the mouse's back button through the modifier the
 * window wears (euMouseBack); a phone's Back (the gesture and the key arrive as one call of the host's Back: the
 * swipe itself is seen on the emulator, not here); the arrow in its bar; the keys that turn the page; a link to
 * another place. The geocoder and the forecast are stand-ins answering made-up data; nothing is fetched.
 *
 * It bites (2026-12-23): with the emptying taken out of App's leavePeek, all nine cases here failed, each on its
 * own "the field is empty" line (the name still stood in it).
 */
@OptIn(ExperimentalComposeUiApi::class)
class SearchLeavesTest {
    private val a = Place("Aachen", "", 50.8, 6.1); private val b = Place("Berlin", "", 52.5, 13.4)
    @After fun back() { OpenMeteo.standIn = null }

    private class Ran(val find: FindState, val store: Store, val whileOpen: String, val picked: Boolean)

    private fun found(name: String, lat: Double, lon: Double) = """{"results":[{"name":"$name","latitude":$lat,"longitude":$lon,"admin1":"Made-up shire","country":"Nowhere"}]}"""

    /** Types [query] on the Find page, takes the first answer, then [leave]s. */
    private fun run(query: String, phone: Boolean = false, leave: (scene: ImageComposeScene, back: DeskBack, wanted: (String) -> Unit, turn: (PageTurn) -> Unit, tick: () -> Unit) -> Unit): Ran {
        val home = kotlin.io.path.createTempDirectory("euweather-search").toFile()
        val store = Store(DeskEnv(home), java.util.Locale.GERMANY)
        for (p in listOf(a, b)) store.add(p)
        store.select(b)
        val one = javaClass.getResource("/live/one.json")?.readText() ?: java.io.File("../euweather/src/test/resources/live/one.json").readText()
        OpenMeteo.standIn = { url ->
            when {
                "geocoding-api.open-meteo.com" in url && "name=Lyonesse" in url -> found("Lyonesse", 49.95, -6.35).toByteArray()
                "geocoding-api.open-meteo.com" in url && "name=Aachen" in url -> found("Aachen", a.lat, a.lon).toByteArray()
                "api.open-meteo.com/v1/forecast" in url && "models=" !in url && "past_days" !in url -> one.toByteArray()
                else -> throw java.net.UnknownHostException("stood in")
            }
        }
        val back = DeskBack()
        val desk = DeskHost(back, store)
        // a phone, as far as the screens can tell: no pointer, and Back handed to the newest enabled handler (as Android's dispatcher does)
        val host: WeatherHost = if (!phone) desk else object : WeatherHost by desk {
            override val device get() = "phone"
            override val pointer get() = false
            @androidx.compose.runtime.Composable override fun Back(enabled: Boolean, onBack: () -> Unit) = back.Register(enabled, onBack)
        }
        val find = FindState(answers = HashMap())
        val wanted = mutableStateOf<String?>("find")
        val turn = mutableStateOf<PageTurn?>(null)
        val scene = ImageComposeScene(600, 800, Density(1f)) {
            CompositionLocalProvider(LocalDark provides true, LocalHost provides host) {
                com.eumeter.look.EuFamily(true) { androidx.compose.material3.Surface(Modifier.fillMaxSize().euMouseBack { back.back() }, color = MaterialTheme.colorScheme.background) {
                    App(store, 0, wanted.value, onWantedTaken = { wanted.value = null }, turn = turn.value, find = find)
                } }
            }
        }
        var t = 0L
        val tick = { scene.render(t); t += 16_000_000L; Thread.sleep(3) }
        repeat(90) { tick() }
        // typed, and Search: the stand-in answers one made-up town
        runBlocking { find.typed(query, this); find.search(this) }
        repeat(20) { tick() }
        assertEquals("the stand-in answered", 1, find.results?.size)
        // a tap on the answer, wherever the page put it: down the page until a place has been taken
        var y = 90f
        while (store.recentFinds.isEmpty() && y < 420f) {
            scene.sendPointerEvent(PointerEventType.Move, Offset(200f, y)); scene.sendPointerEvent(PointerEventType.Press, Offset(200f, y)); tick()
            scene.sendPointerEvent(PointerEventType.Release, Offset(200f, y)); repeat(4) { tick() }
            y += 10f
        }
        val picked = store.recentFinds.isNotEmpty()
        repeat(40) { tick() }
        val whileOpen = find.query
        leave(scene, back, { wanted.value = it }, { turn.value = it }, tick)
        repeat(90) { tick() }
        scene.close(); home.deleteRecursively()
        return Ran(find, store, whileOpen, picked)
    }

    private fun assertEmptied(how: String, r: Ran) {
        assertTrue("$how: the town was opened from its answer", r.picked)
        assertEquals("$how: while the place is open the field keeps its name", "Lyonesse", r.whileOpen)
        assertEquals("$how: the field is empty once the place is left", "", r.find.query)
        assertNull("$how: and the list is as it was, no answers left standing", r.find.results)
        assertNull(r.find.note)
        assertEquals("$how: looking is not saving", listOf("Aachen", "Berlin"), r.store.places.map { it.name })
    }

    @Test fun back_asTheHostHandsIt() = assertEmptied("Back", run("Lyonesse") { _, back, _, _, _ -> assertTrue("Back was the look's to answer", back.back()) })

    /** A key as the window gets it from AWT. */
    private fun key(code: Int, modifiers: Int = 0): androidx.compose.ui.input.key.KeyEvent {
        val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt").getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
        val awt = java.awt.event.KeyEvent(java.awt.Canvas(), java.awt.event.KeyEvent.KEY_PRESSED, 0L, modifiers, code, java.awt.event.KeyEvent.CHAR_UNDEFINED)
        return androidx.compose.ui.input.key.KeyEvent(toCompose.invoke(null, awt)!!)
    }

    @Test fun theEscapeKey() = assertEmptied("Escape", run("Lyonesse") { _, back, _, _, _ -> assertTrue("Escape went back", back.key(key(java.awt.event.KeyEvent.VK_ESCAPE))) })

    @Test fun altAndLeft() = assertEmptied("Alt+Left", run("Lyonesse") { _, back, _, _, _ ->
        assertTrue("a bare Left is not Back", !back.key(key(java.awt.event.KeyEvent.VK_LEFT)))
        assertTrue("Alt+Left went back", back.key(key(java.awt.event.KeyEvent.VK_LEFT, java.awt.event.InputEvent.ALT_DOWN_MASK)))
    })

    /** The mouse's back button as AWT reports it (its constructor refuses a button the test machine's mouse has not). */
    private class BackButton(x: Int, y: Int) : java.awt.event.MouseEvent(javax.swing.JPanel(), MOUSE_PRESSED, 0L, 0, x, y, 1, false, NOBUTTON) {
        override fun getButton(): Int = com.eumeter.look.desk.MOUSE_BACK
    }

    @Test fun theMousesBackButton() = assertEmptied("the mouse's back button", run("Lyonesse") { s, _, _, _, tick ->
        s.sendPointerEvent(PointerEventType.Move, Offset(300f, 400f)); tick()
        s.sendPointerEvent(PointerEventType.Press, Offset(300f, 400f), nativeEvent = BackButton(300, 400)); tick()
        s.sendPointerEvent(PointerEventType.Release, Offset(300f, 400f))
    })

    @Test fun aPhonesBack_theGestureAndTheKeyAreOneCallOfTheHosts() = assertEmptied("a phone's Back", run("Lyonesse", phone = true) { _, back, _, _, _ -> assertTrue(back.back()) })

    @Test fun theArrowInItsBar() = assertEmptied("the bar's Back", run("Lyonesse") { s, _, _, _, tick ->
        s.sendPointerEvent(PointerEventType.Move, Offset(28f, 30f)); s.sendPointerEvent(PointerEventType.Press, Offset(28f, 30f)); tick(); s.sendPointerEvent(PointerEventType.Release, Offset(28f, 30f))
    })

    @Test fun theKeysThatTurnThePage() = assertEmptied("Ctrl+PageDown", run("Lyonesse") { _, _, _, turn, _ -> turn(PageTurn(1, 1)) })

    @Test fun aLinkToAnotherPlace() {
        val r = run("Lyonesse") { _, _, wanted, _, _ -> wanted(a.page) }
        assertEmptied("a link", r)
        assertEquals("and the place the link named is shown", "Aachen", r.store.selected!!.name)
    }

    @Test fun aSavedPlaceFromTheAnswersIsNoLook_theFieldEmptiesAtOnce() {
        val r = run("Aachen") { _, _, _, _, _ -> }
        assertTrue(r.picked)
        assertEquals("the search is done the moment its place is one of yours", "", r.whileOpen)
        assertNull(r.find.results)
        assertEquals("Aachen", r.store.selected!!.name)
    }
}
