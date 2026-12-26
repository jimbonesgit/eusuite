package com.eumeter.eusync.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * NOBODY SHOULD NOTICE EUSYNC: its window comes forward in the ways [Forward] names and in no other. This reads the
 * program's own source, so a new way cannot come in by the side: it has to be put in the list, with why it is a
 * person's press or a question that needs an answer now.
 */
class ForwardTest {
    private val src = File("src/main/kotlin").also { assertTrue("run in the module's own folder", it.isDirectory) }
    private val files = src.walkTopDown().filter { it.extension == "kt" }.toList()

    /** Every line of code (no comment line) in which [what] stands, as "File.kt: line". */
    private fun lines(what: Regex) = files.flatMap { f ->
        f.readLines().map { it.trim() }.filter { !it.startsWith("*") && !it.startsWith("//") && !it.startsWith("/*") && what.containsMatchIn(it) }.map { "${f.name}: $it" }
    }

    @Test fun `each way forward stands in the program once, and there are six`() {
        val ways = lines(Regex("""Front\.come\(""")).flatMap { l -> Regex("""Front\.come\((?:Forward\.)?(\w+)""").findAll(l).map { it.groupValues[1] } }
        assertEquals(listOf("FAMILY_ASKED", "NO_ICON", "PAIRING", "SHARE", "STARTED_AGAIN", "TAB_HOME"), ways.sorted())
        assertEquals(Forward.entries.map { it.name }.sorted(), ways.sorted())
    }

    @Test fun `nothing shows or raises a window but the one place that hears the list`() {
        val shows = lines(Regex("""windowVisible = (?!windowVisible,)"""))   // (handed on by name to the plain tray's menu: not a change)
        assertEquals("the window is shown by Front's ask and by the tray's own Show / hide window, and hidden by closing:\n" + shows.joinToString("\n"), 3, shows.size)
        assertTrue(shows.any { "if (showRequest > 0)" in it }); assertTrue(shows.any { "val toggleWindow" in it }); assertTrue(shows.any { "windowClosing { windowVisible = false }" in it })
        val raises = lines(Regex("""toFront\(|SelfWindow\.(front|raise)\(|X11\.(activate|raise)|isAlwaysOnTop|alwaysOnTop|\.requestFocusInWindow\("""))
        assertEquals("a window raised past the list:\n" + raises.joinToString("\n"), listOf("Main.kt: com.eumeter.desk.SelfWindow.front(window)", "Main.kt: com.eumeter.desk.SelfWindow.front(window)"), raises)
    }

    @Test fun `a caller that never speaks, or says what nobody knows, brings nothing forward`() {
        ServerSocket(0, 5, InetAddress.getLoopbackAddress()).use { server ->
            fun heard(say: (Socket) -> Unit): InstanceCommand? {
                Socket(InetAddress.getLoopbackAddress(), server.localPort).use { caller ->
                    server.accept().use { say(caller); return heardFrom(it, waitMs = 300) }
                }
            }
            assertNull("silence", heard { })
            assertEquals(InstanceCommand.NOTHING, heard { it.getOutputStream().write("sync-everything\n".toByteArray()) })
            assertEquals("a second start", InstanceCommand.SHOW_WINDOW, heard { it.getOutputStream().write("show\n".toByteArray()) })
            assertEquals("eumeter's Open eusync: a bare knock, closed again", InstanceCommand.SHOW_WINDOW, heard { it.close() })
        }
    }
    private fun heardFrom(sock: Socket, waitMs: Int): InstanceCommand? = instanceLine(sock, waitMs)?.let { parseInstanceCommand(it.line) }
}
