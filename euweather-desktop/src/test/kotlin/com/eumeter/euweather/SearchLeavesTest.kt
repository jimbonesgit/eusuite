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
 * (Back: Escape, Alt+Left and the mouse's back button are one door on the computer; the arrow in its bar; the keys
 * that turn the page; a link to another place) and the field must be empty and the list as it was. The geocoder and
 * the forecast are stand-ins answering made-up data; nothing is fetched.
 */
@OptIn(ExperimentalComposeUiApi::class)
class SearchLeavesTest {
    private val a = Place("Aachen", "", 50.8, 6.1); private val b = Place("Berlin", "", 52.5, 13.4)
    @After fun back() { OpenMeteo.standIn = null }

    private class Ran(val find: FindState, val store: Store, val whileOpen: String, val picked: Boolean)

    private fun found(name: String, lat: Double, lon: Double) = """{"results":[{"name":"$name","latitude":$lat,"longitude":$lon,"admin1":"Made-up shire","country":"Nowhere"}]}"""

    /** Types [query] on the Find page, takes the first answer, then [leave]s. */
    private fun run(query: String, leave: (scene: ImageComposeScene, back: DeskBack, wanted: (String) -> Unit, turn: (PageTurn) -> Unit, tick: () -> Unit) -> Unit): Ran {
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
        val host = DeskHost(back, store)
        val find = FindState(answers = HashMap())
        val wanted = mutableStateOf<String?>("find")
        val turn = mutableStateOf<PageTurn?>(null)
        val scene = ImageComposeScene(600, 800, Density(1f)) {
            CompositionLocalProvider(LocalDark provides true, LocalHost provides host) {
                com.eumeter.look.EuFamily(true) { androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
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

    @Test fun back_theComputersEscapeAltLeftAndMouseBack() = assertEmptied("Back", run("Lyonesse") { _, back, _, _, _ -> assertTrue("Back was the look's to answer", back.back()) })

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
