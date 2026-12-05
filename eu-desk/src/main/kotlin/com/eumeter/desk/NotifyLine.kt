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
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * THE DESKTOP'S NOTIFICATION SERVICE ON A CONNECTION THIS PROGRAM KEEPS (docs/SHARED_TABS.md §19).
 *
 * Two things a one-shot `gdbus call` cannot do:
 *  - **stay**: GNOME Shell takes an app's notifications down when the connection that posted them leaves the bus
 *    (notificationDaemon.js, `_onNameVanished`); `gdbus` leaves at once;
 *  - **hear the click**: `ActionInvoked` reaches connections that are still there.
 * So a host showing a lent app's notification (and every family notification posted through [FamilyNotify]) goes
 * through here: one connection a run, opened on first use, opened again after a failure. Plain D-Bus over the
 * session bus's socket, as [BusLine]; nothing to install.
 */
class NotifyLine(private val address: File? = BusLine.sessionBus()) {
    private var channel: SocketChannel? = null
    private var serial = 0
    private val waiting = ConcurrentHashMap<Int, CompletableFuture<Long?>>()
    private val clicks = ConcurrentHashMap<Long, () -> Unit>()
    private val closes = ConcurrentHashMap<Long, (Int) -> Unit>()

    /**
     * One notification named for [app] (its menu entry, so the desktop shows that app's name and mark). [replaces]: a
     * notification of this line's to replace (0: a new one). [click]: the person clicked it (the default action). The
     * desktop's id, or null when the service could not be reached (the caller may fall back to `gdbus`).
     */
    fun post(app: String, title: String, body: String, icon: String, urgent: Boolean = false, replaces: Long = 0L,
             click: (() -> Unit)? = null, closed: ((Int) -> Unit)? = null): Long? {
        val f = CompletableFuture<Long?>()
        val ok = synchronized(this) {
            runCatching {
                val c = channel?.takeIf { it.isOpen } ?: open() ?: return@runCatching false
                val mine = ++serial
                waiting[mine] = f
                send(c, notify(mine, app, replaces, icon, title, body, if (click != null) listOf("default", "Open") else emptyList(), urgent))
                true
            }.getOrElse { drop(); false }
        }
        if (!ok) return null
        val id = runCatching { f.get(3, TimeUnit.SECONDS) }.getOrNull() ?: return null
        if (click != null) clicks[id] = click else clicks.remove(id)
        if (closed != null) closes[id] = closed else closes.remove(id)
        return id
    }

    /** Takes one of this line's notifications down. */
    fun close(id: Long) {
        synchronized(this) {
            runCatching { val c = channel?.takeIf { it.isOpen } ?: return; send(c, call(++serial, NAME, PATH, NAME, "CloseNotification", "u", u32(id))) }
        }
        clicks.remove(id); closes.remove(id)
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
            send(c, call(1, BUS, "/org/freedesktop/DBus", BUS, "Hello", null, null))
            while (read(c).replyTo != 1) Unit
            // the service's signals: a click (ActionInvoked) and a notification gone (NotificationClosed)
            send(c, call(2, BUS, "/org/freedesktop/DBus", BUS, "AddMatch", "s",
                str("type='signal',interface='$NAME',path='$PATH'")))
            serial = 2
            channel = c
        }.onFailure { runCatching { c.close() }; channel = null; return null }
        Thread({ listen(c) }, "eu-notify-line").apply { isDaemon = true }.start()
        return c
    }

    private fun listen(c: SocketChannel) {
        try {
            while (c.isOpen) {
                val m = read(c)
                when {
                    m.type == RETURN && m.replyTo != 0 -> waiting.remove(m.replyTo)?.complete(m.u32)
                    m.type == ERROR && m.replyTo != 0 -> waiting.remove(m.replyTo)?.complete(null)
                    m.type == SIGNAL && m.member == "ActionInvoked" && m.u32 != null ->
                        clicks[m.u32]?.let { f -> Thread({ runCatching { f() } }, "eu-notify-click").apply { isDaemon = true }.start() }
                    m.type == SIGNAL && m.member == "NotificationClosed" && m.u32 != null -> {
                        val id = m.u32
                        clicks.remove(id)
                        closes.remove(id)?.let { f -> runCatching { f(m.second) } }
                    }
                }
            }
        } catch (_: Throwable) {
        } finally {
            synchronized(this) { if (channel === c) drop() }
            waiting.values.forEach { it.complete(null) }
            waiting.clear()
        }
    }

    private fun drop() { runCatching { channel?.close() }; channel = null }

    private fun line(c: SocketChannel): String {
        val out = ByteArrayOutputStream()
        while (out.size() < 1_000) { val b = bytes(c, 1)[0]; if (b == '\n'.code.toByte()) break; out.write(b.toInt()) }
        return out.toString(Charsets.UTF_8)
    }

    /** What this line reads of a message: its type, what it answers, its member, and a first `u` (and second) of its body. */
    class Msg(val type: Int, val replyTo: Int, val member: String, val u32: Long?, val second: Int)

    private fun read(c: SocketChannel): Msg {
        val head = ByteBuffer.wrap(bytes(c, 16))
        head.order(if (head.get(0) == 'l'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        val bodyLen = head.getInt(4)
        val fieldsLen = head.getInt(12)
        require(bodyLen in 0..MAX && fieldsLen in 0..MAX)
        val fields = ByteBuffer.wrap(bytes(c, pad(fieldsLen, 8))).order(head.order())
        val body = ByteBuffer.wrap(bytes(c, bodyLen)).order(head.order())
        return parse(head.get(1).toInt(), fields, fieldsLen, body)
    }

    private fun bytes(c: SocketChannel, n: Int): ByteArray {
        val b = ByteBuffer.allocate(n)
        while (b.hasRemaining()) if (c.read(b) < 0) throw EOFException()
        return b.array()
    }

    private fun send(c: SocketChannel, a: ByteArray) { val b = ByteBuffer.wrap(a); while (b.hasRemaining()) c.write(b) }

    companion object {
        const val NAME = "org.freedesktop.Notifications"
        const val PATH = "/org/freedesktop/Notifications"
        private const val BUS = "org.freedesktop.DBus"
        private const val RETURN = 2
        private const val ERROR = 3
        private const val SIGNAL = 4
        private const val MAX = 1 shl 20
        private fun pad(n: Int, to: Int) = (n + to - 1) / to * to

        /** The one line of this run. */
        val shared: NotifyLine by lazy { NotifyLine() }

        internal fun parse(type: Int, fields: ByteBuffer, fieldsLen: Int, body: ByteBuffer): Msg {
            var replyTo = 0
            var sig = ""
            var member = ""
            while (fields.position() < fieldsLen) {
                fields.position(pad(fields.position(), 8))
                if (fields.position() >= fieldsLen) break
                val code = fields.get().toInt()
                val n = fields.get().toInt() and 0xff
                val vs = String(ByteArray(n).also { fields.get(it) }); fields.get()
                when (vs) {
                    "s", "o" -> { fields.position(pad(fields.position(), 4)); val v = text(fields, false); if (code == 3) member = v }
                    "g" -> text(fields, true).let { if (code == 8) sig = it }
                    "u" -> { fields.position(pad(fields.position(), 4)); fields.int.let { if (code == 5) replyTo = it } }
                    else -> break
                }
            }
            var u: Long? = null
            var second = 0
            if (sig.startsWith("u") && body.remaining() >= 4) {
                u = body.int.toLong() and 0xffffffffL
                if (sig.length >= 2 && sig[1] == 'u' && body.remaining() >= 4) second = body.int
            }
            return Msg(type, replyTo, member, u, second)
        }

        private fun text(b: ByteBuffer, short: Boolean): String {
            val n = if (short) b.get().toInt() and 0xff else b.int
            require(n in 0..b.remaining())
            val a = ByteArray(n); b.get(a); b.get()
            return a.toString(Charsets.UTF_8)
        }

        /** Writes a D-Bus body, little end first, keeping the alignment rules (offsets count from the body's start). */
        internal class Body {
            val out = ByteArrayOutputStream()
            fun align(n: Int) { while (out.size() % n != 0) out.write(0) }
            fun u32(v: Long) { align(4); out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.toInt()).array()) }
            fun i32(v: Int) = u32(v.toLong())
            fun str(v: String) { val t = v.toByteArray(Charsets.UTF_8); u32(t.size.toLong()); out.write(t); out.write(0) }
            fun sig(v: String) { out.write(v.length); out.write(v.toByteArray()); out.write(0) }
            fun byte(v: Int) = out.write(v)
            /** An array whose elements align to [elem]: its length is counted from after the padding to the first. */
            fun array(elem: Int, fill: Body.() -> Unit) {
                align(4)
                val at = out.size()
                out.write(ByteArray(4))
                align(elem)
                val start = out.size()
                fill()
                val len = out.size() - start
                val all = out.toByteArray()
                ByteBuffer.wrap(all, at, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(len)
                out.reset(); out.write(all)
            }
            fun bytes(): ByteArray = out.toByteArray()
        }

        internal fun str(s: String): ByteArray = Body().apply { str(s) }.bytes()
        internal fun u32(v: Long): ByteArray = Body().apply { u32(v) }.bytes()

        /** org.freedesktop.Notifications.Notify (susssasa{sv}i). */
        internal fun notify(serial: Int, app: String, replaces: Long, icon: String, title: String, body: String, actions: List<String>, urgent: Boolean): ByteArray {
            val b = Body()
            b.str(app); b.u32(replaces); b.str(icon); b.str(title); b.str(body)
            b.array(4) { actions.forEach { str(it) } }
            b.array(8) {
                align(8); str("desktop-entry"); sig("s"); str(app)
                if (urgent) { align(8); str("urgency"); sig("y"); byte(2) }
            }
            b.i32(-1)
            return call(serial, NAME, PATH, NAME, "Notify", "susssasa{sv}i", b.bytes())
        }

        /** A method call whose body is already written ([signature] null: none). Never starts the other side. */
        internal fun call(serial: Int, dest: String, path: String, iface: String, member: String, signature: String?, body: ByteArray?): ByteArray {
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
            if (signature != null) field(8, 'g', signature)
            val n = f.size()
            align(8)
            val b = body ?: ByteArray(0)
            // flags 2 (no auto start): an answer is wanted (the id); the service is never started by this
            return ByteBuffer.allocate(16 + f.size() + b.size).order(ByteOrder.LITTLE_ENDIAN)
                .put('l'.code.toByte()).put(1).put(2).put(1).putInt(b.size).putInt(serial).putInt(n).put(f.toByteArray()).put(b).array()
        }
    }
}
