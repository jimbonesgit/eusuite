package com.eumeter.desk

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * ONE QUESTION TO ONE PROGRAM OVER THE SESSION BUS: text in, text out, on a
 * connection this program keeps open (the asked side watches it: when this
 * program ends, so does what it asked for). `gdbus` would do the asking as
 * another program, so nobody could tell whose question it is. Only what
 * eushell needs of D-Bus: a method taking a string and answering a string.
 * It never starts the other side. Null: not there, refused, or too slow.
 */
class BusLine(private val address: File? = sessionBus()) {
    private var channel: SocketChannel? = null
    private var serial = 0
    private val lane = Executors.newSingleThreadExecutor { r -> Thread(r, "eu-bus").apply { isDaemon = true } }

    fun ask(dest: String, path: String, iface: String, method: String, text: String, timeoutMs: Long = 1_500): String? {
        val job = lane.submit<String?> { runCatching { call(dest, path, iface, method, text) }.getOrElse { drop(); null } }
        return runCatching { job.get(timeoutMs, TimeUnit.MILLISECONDS) }.getOrElse { drop(); null }
    }

    /** The same, for a method that takes nothing and answers one number (t, x, u, i) or yes/no (b: 1, 0). Null: not there, refused, another kind of answer, or too slow. */
    fun number(dest: String, path: String, iface: String, method: String, timeoutMs: Long = 1_500): Long? {
        val job = lane.submit<Long?> { runCatching { answer(dest, path, iface, method, null)?.number }.getOrElse { drop(); null } }
        return runCatching { job.get(timeoutMs, TimeUnit.MILLISECONDS) }.getOrElse { drop(); null }
    }

    /** The connection ends, and with it everything asked over it. */
    fun close() = drop()

    private fun drop() { runCatching { channel?.close() }; channel = null }

    private fun call(dest: String, path: String, iface: String, method: String, text: String): String? = answer(dest, path, iface, method, text)?.text

    private fun answer(dest: String, path: String, iface: String, method: String, text: String?): Answer? {
        val c = channel?.takeIf { it.isOpen } ?: open() ?: return null
        val mine = ++serial
        send(c, message(mine, dest, path, iface, method, text))
        while (true) {
            val r = read(c)
            if (r.replyTo == mine) return if (r.type == RETURN) r else null
        }
    }

    private fun open(): SocketChannel? {
        val file = address?.takeIf { it.exists() } ?: return null
        val c = SocketChannel.open(StandardProtocolFamily.UNIX)
        runCatching {
            c.connect(UnixDomainSocketAddress.of(file.toPath()))
            val uid = Files.getAttribute(File("/proc/self").toPath(), "unix:uid").toString()
            send(c, ("\u0000AUTH EXTERNAL " + uid.toByteArray().joinToString("") { "%02x".format(it) } + "\r\n").toByteArray())
            require(line(c).startsWith("OK"))
            send(c, "BEGIN\r\n".toByteArray())
            channel = c
            serial = 1
            send(c, message(1, BUS, "/org/freedesktop/DBus", BUS, "Hello", null))
            while (read(c).replyTo != 1) Unit
        }.onFailure { runCatching { c.close() }; channel = null; return null }
        return c
    }

    private fun line(c: SocketChannel): String {
        val out = ByteArrayOutputStream()
        while (out.size() < 1_000) { val b = bytes(c, 1)[0]; if (b == '\n'.code.toByte()) break; out.write(b.toInt()) }
        return out.toString(Charsets.UTF_8)
    }

    class Answer(val type: Int, val replyTo: Int, val text: String?, val number: Long? = null)

    private fun read(c: SocketChannel): Answer {
        val head = ByteBuffer.wrap(bytes(c, 16))
        head.order(if (head.get(0) == 'l'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        val bodyLen = head.getInt(4)
        val fieldsLen = head.getInt(12)
        require(bodyLen in 0..MAX && fieldsLen in 0..MAX)
        val fields = ByteBuffer.wrap(bytes(c, pad(fieldsLen, 8))).order(head.order())
        val body = ByteBuffer.wrap(bytes(c, bodyLen)).order(head.order())
        var replyTo = 0
        var sig = ""
        while (fields.position() < fieldsLen) {
            fields.position(pad(fields.position(), 8))
            val code = fields.get().toInt()
            when (str(fields, short = true)) {
                "s", "o" -> { fields.position(pad(fields.position(), 4)); str(fields, short = false) }
                "g" -> str(fields, short = true).let { if (code == 8) sig = it }
                "u" -> { fields.position(pad(fields.position(), 4)); fields.int.let { if (code == 5) replyTo = it } }
                else -> break   // nothing this reads
            }
        }
        val text = if (sig.startsWith("s") && bodyLen > 4) str(body, short = false) else null
        val number = when {
            (sig == "t" || sig == "x") && bodyLen >= 8 -> body.getLong(0)
            (sig == "u" || sig == "b") && bodyLen >= 4 -> body.getInt(0).toLong() and 0xffffffffL
            sig == "i" && bodyLen >= 4 -> body.getInt(0).toLong()
            else -> null
        }
        return Answer(head.get(1).toInt(), replyTo, text, number)
    }

    private fun str(b: ByteBuffer, short: Boolean): String {
        val n = if (short) b.get().toInt() and 0xff else b.int
        require(n in 0..b.remaining())
        val a = ByteArray(n); b.get(a); b.get()
        return a.toString(Charsets.UTF_8)
    }

    private fun bytes(c: SocketChannel, n: Int): ByteArray {
        val b = ByteBuffer.allocate(n)
        while (b.hasRemaining()) if (c.read(b) < 0) throw EOFException()
        return b.array()
    }

    private fun send(c: SocketChannel, a: ByteArray) { val b = ByteBuffer.wrap(a); while (b.hasRemaining()) c.write(b) }

    companion object {
        private const val BUS = "org.freedesktop.DBus"
        private const val RETURN = 2
        private const val MAX = 1 shl 20
        private fun pad(n: Int, to: Int) = (n + to - 1) / to * to

        /** The session bus's socket, where it is an ordinary path. */
        fun sessionBus(): File? {
            System.getenv("DBUS_SESSION_BUS_ADDRESS")?.takeIf { it.isNotBlank() }?.let { all ->
                return all.split(';').firstNotNullOfOrNull { a -> a.takeIf { it.startsWith("unix:") }?.removePrefix("unix:")?.split(',')?.firstOrNull { it.startsWith("path=") }?.removePrefix("path=") }?.let(::File)
            }
            return System.getenv("XDG_RUNTIME_DIR")?.let { File(it, "bus") }
        }

        /** A method call (text: its one string argument, or none), little end first; never starts the other side. */
        internal fun message(serial: Int, dest: String, path: String, iface: String, member: String, text: String?): ByteArray {
            val body = if (text == null) ByteArray(0) else text.toByteArray(Charsets.UTF_8).let { t ->
                ByteBuffer.allocate(4 + t.size + 1).order(ByteOrder.LITTLE_ENDIAN).putInt(t.size).put(t).put(0).array()
            }
            val f = ByteArrayOutputStream()
            fun align(n: Int) { while (f.size() % n != 0) f.write(0) }
            fun field(code: Int, sig: Char, v: String) {
                align(8)
                f.write(code); f.write(1); f.write(sig.code); f.write(0)
                val t = v.toByteArray(Charsets.UTF_8)
                if (sig == 'g') f.write(t.size) else f.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(t.size).array())
                f.write(t); f.write(0)
            }
            field(1, 'o', path); field(2, 's', iface); field(3, 's', member); field(6, 's', dest)
            if (text != null) field(8, 'g', "s")
            val n = f.size()
            align(8)
            return ByteBuffer.allocate(16 + f.size() + body.size).order(ByteOrder.LITTLE_ENDIAN)
                .put('l'.code.toByte()).put(1).put(2).put(1).putInt(body.size).putInt(serial).putInt(n).put(f.toByteArray()).put(body).array()
        }
    }
}
