package com.eumeter.eubooks.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.eubooks.BooksApp
import com.eumeter.eubooks.FileFolder
import com.eumeter.eubooks.KindleIn
import com.eumeter.eubooks.LocalHost
import com.eumeter.eubooks.ReaderScreen
import com.eumeter.eubooks.Store
import com.eumeter.eubooks.TurnStyle
import com.eumeter.eubooks.core.BookKind
import com.eumeter.eubooks.core.Epub
import com.eumeter.eubooks.core.KindleTransfer
import com.eumeter.eubooks.core.Placement
import com.eumeter.look.EuFamily
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A Kindle's own folders through the real library and reader, off screen: the book Kindle for PC keeps in three
 * files goes in as one, a locked one is said to be locked, one eubooks can't read stays on the shelf saying so, and
 * a highlight from My Clippings goes where its location says. The Kindle files are made up (written by
 * eubooks-core's KfxTest, src/test/resources/kindle); no real KFX file is used. EUBOOKS_SHOTS=<folder> keeps the pictures.
 */
class KindleFilesSceneTest {
    private val shots = System.getenv("EUBOOKS_SHOTS")?.let { File(it).apply { mkdirs() } }
    private fun made(name: String, to: File) { to.parentFile.mkdirs(); to.writeBytes(javaClass.getResourceAsStream("/kindle/$name")!!.use { it.readBytes() }) }

    @Test fun aKindleFolderGoesInWholeAndItsHighlightsFindTheirPlace() {
        val root = Files.createTempDirectory("eubooks-kfx").toFile()
        try {
            val lib = File(root, "library"); val data = File(root, "data"); val from = File(root, "from")
            System.setProperty("eubooks.library", lib.path); System.setProperty("eubooks.data", data.path)
            val host = DeskHost(DeskBack()); val store = Store(host, "test"); store.chooseTurn(TurnStyle.NONE); store.chooseKindleWays(setOf("android"))
            for (n in listOf("azw", "azw.res", "azw.md")) made("B00MADEUP0_EBOK.$n", File(from, "My Kindle Content/B00MADEUP0_EBOK/B00MADEUP0_EBOK.$n"))
            File(from, "My Kindle Content/B00MADEUP0_EBOK/B00MADEUP0_EBOK.voucher").writeText("x")
            made("locked.azw", File(from, "My Kindle Content/B00LOCKED00_EBOK/B00LOCKED00_EBOK.azw"))
            made("strange.kfx", File(from, "documents/strange.kfx"))

            val said = store.addFolder(FileFolder(from))
            assertEquals(said.toString(), 3, said.size)
            assertTrue(said.toString(), "Added The Keeper's Book." in said)
            assertTrue(said.toString(), said.any { it.startsWith("B00LOCKED00_EBOK.azw: ") && it.contains("opens no locks") && it.contains("unplaced") })
            assertTrue(said.toString(), said.any { it.startsWith("strange.kfx: ") && it.contains("stays in your library") })
            assertEquals(listOf("B00MADEUP0_EBOK.kfx-zip", "strange.kfx"), lib.listFiles()!!.filter { it.isFile && !it.name.startsWith(".") }.map { it.name }.sorted())
            assertTrue("the folder again brings nothing twice", store.addFolder(FileFolder(from)).count { it.startsWith("Already in your library") } == 2)

            val shelf = store.shelf()
            val keeper = shelf.single { it.trouble == null }
            assertEquals("The Keeper's Book", keeper.title); assertEquals(listOf("Ada Example"), keeper.authors); assertNotNull(keeper.cover); assertEquals(BookKind.KFX, keeper.kind)
            val strange = shelf.single { it.trouble != null }
            assertTrue(strange.trouble, strange.trouble!!.contains("proven only on files made for its own tests"))
            assertEquals("a second start reads neither again", shelf.map { it.title to it.trouble }, Store(host, "test").shelf().map { it.title to it.trouble })

            // the words stand twice in the book; My Clippings says which by Kindle's location, and the book knows its locations
            val words = "The keeper waited by the window."
            val location = Epub.open(keeper.read!!).use { b -> val at = b.chapters[1].text.indexOf(words); assertTrue(at > 0 && b.chapters[0].text.contains(words)); b.locations.last { it.chapter == 1 && it.offset <= at }.label }
            val kindle = KindleIn(store, host)
            val clippings = "The Keeper's Book (Ada Example)\r\n- Your Highlight on Location $location | Added on Monday, 4 March 2019 22:21:12\r\n\r\n$words\r\n==========\r\n"
            runBlocking { kindle.receive(listOf("My Clippings.txt" to { clippings.byteInputStream() })) }
            val s = kindle.statuses.single()
            assertEquals(KindleTransfer.State.IN_BOOK, s.state)
            val row = store.notes(keeper.id).single()
            assertEquals(Placement.PLACED, row.placement); assertEquals(1, row.anchor!!.chapter)

            draw(host, "kfx-1-library") { BooksApp(store) }
            store.savePlace(keeper.id, 1, row.anchor!!.start, 60)
            draw(host, "kfx-2-reading") { ReaderScreen(store.shelf().single { it.trouble == null }, store) {} }
        } finally { root.deleteRecursively() }
    }

    private fun draw(host: DeskHost, name: String, page: @androidx.compose.runtime.Composable () -> Unit) {
        val scene = ImageComposeScene(720, 1000, Density(1.5f)) { CompositionLocalProvider(LocalHost provides host) { EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { page() } } } }
        var t = 0L; repeat(70) { scene.render(t * 1_000_000); Thread.sleep(25); t += 16 }
        shots?.let { File(it, "$name.png").writeBytes(scene.render(t * 1_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes) }
        scene.close()
    }
}
