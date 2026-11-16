package com.eumeter.eumessages.desktop

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.NativeLongByReference
import com.sun.jna.ptr.PointerByReference
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.URLEncoder

/**
 * SENDING, FROM THE COMPUTER. A desktop notification carries no way to
 * answer (a phone's does), and eumessages speaks nobody's protocol and
 * touches nobody's page. So a message written here is HANDED to the program
 * it belongs to, by the doors that program itself offers:
 *
 *  - WhatsApp, with the person's number known: WhatsApp's own "click to
 *    chat" address opens that chat in the browser with the text already in
 *    the box. One press of Enter sends it.
 *  - Signal, with the number known: Signal's own link opens that chat; the
 *    text is on the clipboard. Paste, Enter.
 *  - otherwise: the program's window is brought forward and the text is on
 *    the clipboard.
 *
 * The person's own key press is what sends. eumessages never types into
 * another program.
 */
object Hand {
    /** What was done, in words for the line under the box. */
    fun send(store: Store, c: Conv, text: String): String {
        copy(text)
        val exe = store.exeOf(c.pkg)
        val name = Sources.label(c.pkg)
        val number = c.addr.filter { it.isDigit() }
        val done = when {
            c.pkg == Sources.WHATSAPP && number.length >= 7 && !c.group && exe.isNotBlank() &&
                launch(command(exe) + ("https://web.whatsapp.com/send/?phone=$number&text=" + URLEncoder.encode(text, "UTF-8").replace("+", "%20"))) ->
                "Opened in WhatsApp with your message in the box — press Enter there to send it."
            c.pkg == Sources.SIGNAL && number.length >= 7 && !c.group && launch(command(exe.ifBlank { "signal-desktop" }) + "sgnl://signal.me/#p/+$number") ->
                "Opened in Signal. Your message is copied — paste it there and press Enter."
            exe.isNotBlank() && (X11.raise(exe) || (!Sources.isBrowser(Note("", "", "", "", 0, exe = exe)) && launch(command(exe)))) ->
                "$name is in front. Your message is copied — open ${c.title} there, paste and press Enter."
            else -> "Your message is copied — paste it in $name."
        }
        store.addOutgoing(c.id, text, System.currentTimeMillis())
        return done
    }

    /** Brings the conversation's program forward (the chat itself, where the program offers a door to it). */
    fun open(store: Store, c: Conv): Boolean {
        val exe = store.exeOf(c.pkg)
        val number = c.addr.filter { it.isDigit() }
        if (c.pkg == Sources.SIGNAL && number.length >= 7 && !c.group && launch(command(exe.ifBlank { "signal-desktop" }) + "sgnl://signal.me/#p/+$number")) return true
        if (exe.isBlank()) return false
        return X11.raise(exe) || launch(command(exe))
    }

    fun copy(text: String) { runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) } }

    /** How a program is started so that it joins its running self: by its launcher, not its inner executable. */
    internal fun command(exe: String): List<String> {
        val home = System.getProperty("user.home")
        return when {
            "/eubrowser/" in exe && File("$home/.local/bin/eubrowser").canExecute() -> listOf("$home/.local/bin/eubrowser")
            exe.startsWith("/snap/") -> listOf(exe.removePrefix("/snap/").substringBefore('/'))
            else -> listOf(exe)
        }
    }

    private fun launch(cmd: List<String>): Boolean = runCatching {
        ProcessBuilder(cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start(); true
    }.getOrDefault(false)

    // ── running quietly ─────────────────────────────────────────────────────

    private val installed = File("/opt/eumessages/bin/eumessages")
    private val autostart = File(System.getProperty("user.home"), ".config/autostart/eumessages.desktop")
    /** Starting with the computer is only possible for the installed program. */
    val canAutostart get() = installed.canExecute()
    var startsAtLogin: Boolean
        get() = autostart.exists()
        set(on) {
            if (!on) { autostart.delete(); return }
            autostart.parentFile.mkdirs()
            autostart.writeText("[Desktop Entry]\nType=Application\nName=eumessages\nExec=${installed.path} --hidden\nX-GNOME-Autostart-enabled=true\n")
        }
}

/** Bringing another program's window to the front: plain Xlib, the way eumeter's app tiles do it (desktop/…/X11Windows.kt). */
internal object X11 {
    @Suppress("FunctionName")
    private interface Xlib : Library {
        fun XOpenDisplay(name: String?): Pointer?
        fun XCloseDisplay(display: Pointer): Int
        fun XDefaultRootWindow(display: Pointer): NativeLong
        fun XInternAtom(display: Pointer, name: String, onlyIfExists: Int): NativeLong
        fun XGetWindowProperty(
            display: Pointer, window: NativeLong, property: NativeLong, offset: NativeLong, length: NativeLong,
            delete: Int, requestedType: NativeLong, actualType: NativeLongByReference, actualFormat: IntByReference,
            itemCount: NativeLongByReference, bytesAfter: NativeLongByReference, data: PointerByReference,
        ): Int
        fun XFree(data: Pointer): Int
        fun XSendEvent(display: Pointer, window: NativeLong, propagate: Int, mask: NativeLong, event: Pointer): Int
        fun XFlush(display: Pointer): Int
    }

    private val xlib: Xlib? by lazy { runCatching { Native.load("X11", Xlib::class.java) }.getOrNull() }

    /** The topmost window whose process is [exe] comes forward. False when there is none (or no X display). */
    fun raise(exe: String): Boolean {
        if (System.getenv("DISPLAY").isNullOrBlank()) return false
        val x = xlib ?: return false
        val display = runCatching { x.XOpenDisplay(null) }.getOrNull() ?: return false
        try {
            val root = x.XDefaultRootWindow(display)
            val ids = longs(x, display, root, "_NET_CLIENT_LIST_STACKING").ifEmpty { longs(x, display, root, "_NET_CLIENT_LIST") }
            val dir = File(exe).parent ?: return false
            val win = ids.asReversed().firstOrNull { id ->
                val pid = longs(x, display, NativeLong(id), "_NET_WM_PID").firstOrNull() ?: return@firstOrNull false
                val its = runCatching { File("/proc/$pid/exe").canonicalPath }.getOrDefault("")
                its == exe || (its.isNotBlank() && File(its).parent == dir)
            } ?: return false
            val atom = x.XInternAtom(display, "_NET_ACTIVE_WINDOW", 0)
            if (atom.toLong() == 0L) return false
            // an XEvent ClientMessage at its 64-bit offsets (see eumeter's X11Windows.activate)
            val ev = Memory(24L * 8).also { it.clear() }
            ev.setInt(0, 33); ev.setInt(16, 1); ev.setPointer(24, display); ev.setLong(32, win); ev.setLong(40, atom.toLong()); ev.setInt(48, 32); ev.setLong(56, 2L)
            val sent = x.XSendEvent(display, root, 0, NativeLong((1L shl 20) or (1L shl 19)), ev)
            x.XFlush(display)
            return sent != 0
        } finally { runCatching { x.XCloseDisplay(display) } }
    }

    private fun longs(x: Xlib, display: Pointer, window: NativeLong, property: String): List<Long> {
        val atom = x.XInternAtom(display, property, 1)
        if (atom.toLong() == 0L) return emptyList()
        val type = NativeLongByReference(); val format = IntByReference(); val count = NativeLongByReference(); val after = NativeLongByReference(); val data = PointerByReference()
        val ok = runCatching { x.XGetWindowProperty(display, window, atom, NativeLong(0), NativeLong(1L shl 20), 0, NativeLong(0), type, format, count, after, data) }.getOrDefault(1)
        val ptr = data.value
        if (ok != 0 || ptr == null) return emptyList()
        try {
            val n = count.value.toLong().toInt()
            if (format.value != 32 || n <= 0) return emptyList()
            return if (NativeLong.SIZE == 8) ptr.getLongArray(0, n).toList() else ptr.getIntArray(0, n).map { it.toLong() and 0xffffffffL }
        } finally { x.XFree(ptr) }
    }
}
