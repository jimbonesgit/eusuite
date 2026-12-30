package com.eumeter.euinstaller.core

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import kotlin.concurrent.thread

/** A download cut on the way (a screen lock, a change of network), against a server of the test's own on 127.0.0.1. */
class DownloadTest {
    private val whole = ByteArray(300_000) { (it * 31).toByte() }
    private val asked = java.util.Collections.synchronizedList(mutableListOf<String?>())
    /** How many bytes each answer sends before it cuts the connection; null: to the end. */
    private var cuts = ArrayDeque<Int?>()
    private var ranges = true
    private var code: Int? = null
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val file = File.createTempFile("eu-download", ".apk")

    @Before fun up() {
        thread(isDaemon = true) {
            while (true) {
                val x = runCatching { server.accept() }.getOrNull() ?: break
                runCatching { x.use(::answer) }
            }
        }
    }
    private fun answer(x: Socket) {
        val lines = generateSequence(x.getInputStream().bufferedReader()::readLine).takeWhile { it.isNotEmpty() }.toList()
        val range = lines.firstOrNull { it.startsWith("Range:", ignoreCase = true) }?.substringAfter(':')?.trim()
        asked += range
        val from = if (ranges) range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0 else 0
        val out = x.getOutputStream()
        fun head(code: Int, size: Int) = out.write("HTTP/1.1 $code Said\r\nContent-Length: $size\r\nConnection: close\r\n\r\n".toByteArray())
        code?.let { head(it, 0); out.flush(); return }
        head(if (from > 0) 206 else 200, whole.size - from)
        out.write(whole, from, cuts.removeFirstOrNull() ?: (whole.size - from)); out.flush()
    }
    @After fun down() { server.close(); file.delete() }

    private fun get(size: Long = whole.size.toLong(), progress: (Float) -> Unit = {}) = Download.whole(file, size,
        { URL("http://127.0.0.1:${server.localPort}/a.apk").openConnection() as HttpURLConnection }, pause = {}, progress = progress)

    @Test fun `a cut download goes on from where it was`() {
        cuts = ArrayDeque(listOf(100_000, 50_000, null))
        get()
        assertArrayEquals(whole, file.readBytes())
        assertEquals(3, asked.size)
        assertEquals(null, asked[0])
        assertEquals("bytes=", asked[1]!!.take(6))
    }

    @Test fun `a server that only sends whole files starts again and still ends right`() {
        ranges = false; cuts = ArrayDeque(listOf(100_000, null))
        get()
        assertArrayEquals(whole, file.readBytes())
    }

    @Test fun `nothing coming at all is given up`() {
        cuts = ArrayDeque(List(20) { 0 })
        assertThrows(IOException::class.java) { get() }
        assertEquals(2, asked.size)
    }

    @Test fun `a file begun is tried longer`() {
        cuts = ArrayDeque(listOf<Int?>(100_000) + List(20) { 0 })
        assertThrows(IOException::class.java) { get() }
        assertEquals(1 + Download.TRIES - 1, asked.size)
    }

    @Test fun `no such file, or one too large, is not asked again`() {
        code = 404
        assertThrows(Download.Refused::class.java) { get() }
        assertEquals(1, asked.size)
        code = null
        assertThrows(Download.Refused::class.java) { get(size = 1_000) }
        assertEquals(2, asked.size)
    }

    @Test fun `Stop ends it`() {
        class Stopped : IOException()
        assertThrows(Stopped::class.java) {
            Download.whole(file, whole.size.toLong(), { URL("http://127.0.0.1:${server.localPort}/a.apk").openConnection() as HttpURLConnection },
                ends = { it is Stopped }, pause = {}) { throw Stopped() }
        }
        assertEquals(1, asked.size)
    }
}
