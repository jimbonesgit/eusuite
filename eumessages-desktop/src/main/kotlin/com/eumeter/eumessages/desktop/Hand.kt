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
 *
 * A HAND-OFF IS NOT "SENT" (docs/USABILITY_2026-11-21.md U8): eumessages
 * cannot know whether the person pressed Enter over there. So the message is
 * written down as HANDED ([SendState.HANDED], drawn as "Handed to WhatsApp",
 * never as a sent bubble) — and only when the other program really came up.
 * When nothing could be opened the message stays in the box, and the line
 * under it says so.
 */
object Hand {
    /**
     * What a hand-off did. [opened] = the other program (or its chat) really came up; [note] = the short
     * words kept on the message ("Handed to WhatsApp", "Copied — paste in Signal"); [words] = the whole of
     * it, for the line under the box.
     */
    class Handed(val opened: Boolean, val note: String, val words: String)

    private fun whatsappChat(c: Conv, exe: String, number: String) = c.pkg == Sources.WHATSAPP && number.length >= 7 && !c.group && exe.isNotBlank()
    private fun signalChat(c: Conv, number: String) = c.pkg == Sources.SIGNAL && number.length >= 7 && !c.group

    /** Said by the box BEFORE anything is written: what Enter will do for this conversation when it can only be handed over. */
    fun says(store: Store, c: Conv): String {
        val exe = store.exeOf(c.pkg)
        val name = Sources.label(c.pkg)
        val number = c.addr.filter { it.isDigit() }
        return when {
            whatsappChat(c, exe, number) || signalChat(c, number) || exe.isNotBlank() -> "This opens in $name to send."
            else -> "eumessages can't open $name from here: Enter copies your message for you to paste there."
        }
    }

    fun send(store: Store, c: Conv, text: String): Handed {
        val copied = copy(text)
        val exe = store.exeOf(c.pkg)
        val name = Sources.label(c.pkg)
        val number = c.addr.filter { it.isDigit() }
        // the clipboard refused: the words are still here (the box, or the bubble), to be copied by hand
        val paste = if (copied) "Your message is copied: " else "Your message could not be copied (copy it from here): "
        val done = when {
            whatsappChat(c, exe, number) &&
                launch(command(exe) + ("https://web.whatsapp.com/send/?phone=$number&text=" + URLEncoder.encode(text, "UTF-8").replace("+", "%20"))) ->
                Handed(true, "Handed to WhatsApp", "Opened in WhatsApp with your message in the box. Press Enter there to send it.")
            signalChat(c, number) && launch(command(exe.ifBlank { "signal-desktop" }) + "sgnl://signal.me/#p/+$number") ->
                Handed(true, if (copied) "Copied. Paste in Signal" else "Handed to Signal", "Opened in Signal. ${paste}paste it there and press Enter.")
            exe.isNotBlank() && (com.eumeter.desk.X11.raiseExe(exe) || (!Sources.isBrowser(Note("", "", "", "", 0, exe = exe)) && launch(command(exe)))) ->
                Handed(true, if (copied) "Copied. Paste in $name" else "Handed to $name", "$name is in front. ${paste}open ${c.title} there, paste and press Enter.")
            copied -> Handed(false, "", "Not sent. eumessages could not open $name from here. Your message is copied, and stays in the box. Paste it in $name yourself.")
            else -> Handed(false, "", "Not sent. eumessages could not open $name from here, and the clipboard did not take your message. It stays in the box.")
        }
        if (done.opened) store.addOutgoing(c.id, text, System.currentTimeMillis(), SendState.HANDED, done.note)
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

    /** False = the clipboard did not take it (the caller says so). */
    fun copy(text: String): Boolean = runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null); true }.getOrDefault(false)

    /** How a program is started so that it joins its running self: by its launcher, not its inner executable. */
    internal fun command(exe: String): List<String> {
        val home = System.getProperty("user.home")
        return when {
            "/eubrowser/" in exe && File("$home/.local/bin/eubrowser").canExecute() -> listOf("$home/.local/bin/eubrowser")
            exe.startsWith("/snap/") -> listOf(exe.removePrefix("/snap/").substringBefore('/'))
            else -> listOf(exe)
        }
    }

    internal fun launch(cmd: List<String>): Boolean = runCatching {
        ProcessBuilder(cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start(); true
    }.getOrDefault(false)

    // ── running quietly ─────────────────────────────────────────────────────

    private val installed = File("/opt/eumessages/bin/eumessages")
    /** Starting with the computer is only possible for the installed program. `--hidden` is without a window only into the tray (Stay.kt). */
    val canAutostart get() = installed.canExecute()
    var startsAtLogin: Boolean
        get() = com.eumeter.desk.Autostart.isOn("eumessages")
        set(on) = com.eumeter.desk.Autostart.set("eumessages", "${installed.path} --hidden", on)
}
