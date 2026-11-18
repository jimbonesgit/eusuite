package com.eumeter.eumessages.desktop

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
            exe.isNotBlank() && (com.eumeter.desk.X11.raiseExe(exe) || (!Sources.isBrowser(Note("", "", "", "", 0, exe = exe)) && launch(command(exe)))) ->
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
        // the family's window plumbing (eu-desk): the topmost window of that program, or start it
        return com.eumeter.desk.X11.raiseExe(exe) || launch(command(exe))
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
    /** Starting with the computer is only possible for the installed program. */
    val canAutostart get() = installed.canExecute()
    var startsAtLogin: Boolean
        get() = com.eumeter.desk.Autostart.isOn("eumessages")
        set(on) = com.eumeter.desk.Autostart.set("eumessages", "${installed.path} --hidden", on)
}
