package com.eumeter.keys.desktop

import com.eumeter.keys.core.LocalSeals
import com.eumeter.keys.core.Shown
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File

/**
 * THE FIRST UNLOCK AFTER THE UPDATE THAT BROUGHT THE SEAL: ONE QUESTION, AND ALL IS AS IT WAS (2026-12-26, the eighth
 * read, tried on the released package's own files; docs/EUSAFE.md §14.53).
 *
 * The files an eusafe from before the seal left (which browsers may fill, the switches, the known-breach check) carry
 * nothing that vouches for them, and none of it is believed ([Bridge.trusted], [DeviceSeal]). That is meant. What was
 * not: the person was told that eubrowser would ask again by itself, which it did not; connected by hand, it filled
 * nothing by itself, since everything under the filling stood off; and of two notices the first was never seen.
 *
 * Now what such a file says is set aside here, OFF, and SHOWN: eusafe asks once, in its own window, with the vault
 * open, whether to switch these on again, each by name, with the program that would be let fill ([LockModel.BeforeAsk]).
 * Whoever wrote that file can at worst propose, in plain sight. The browser that had a permission keeps it by the same
 * yes, bound to eubrowser's own program file: its old token counts from that file only, so a token some other program
 * put in the file gives that program nothing.
 *
 * ASKED ONCE FOR A DEVICE, AND THE VAULT SAYS WHETHER ([ASKED], a count like the seals' own): the file set aside is as
 * open to other programs as the one it came from, and must not be a way to put up a question whenever one likes. Only
 * a device whose seals the vault never counted sets anything aside, and an answered question is over for good. Not
 * answered (locked, the window closed), it stands at the next unlock.
 */
internal class BeforeUpdate(private val dir: File) {
    class Old(val settings: BridgeSettings, val breach: Boolean, val atLogin: Boolean)

    private val file get() = File(dir, "before-update.json")
    // ONLY WHAT EUSAFE ITSELF SET ASIDE IS ASKED ABOUT (2026-12-26, the ninth read's finding 5): the file carries the open
    // vault's mark over the very words in it, and one without it counts for nothing. Until then what already stood in the file was
    // kept beside what eusafe added, so a program could put a switch of its own into the honest question, under "again".
    private fun mark(s: com.eumeter.keys.core.VaultSession, words: String) = s.localMac("eusafe-desktop/before-update", "${s.deviceId}|$words".toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    private fun json(s: com.eumeter.keys.core.VaultSession): JSONObject? = runCatching {
        val o = JSONObject(file.takeIf { it.isFile && it.length() < 256 * 1024 }?.readText() ?: return null)
        val words = o.getString("said")
        JSONObject(words).takeIf { java.security.MessageDigest.isEqual(o.getString("seal").toByteArray(), mark(s, words).toByteArray()) }
    }.getOrNull()
    private fun put(s: com.eumeter.keys.core.VaultSession, f: (JSONObject) -> Unit) = runCatching {
        val words = (json(s) ?: JSONObject()).also(f).toString()
        dir.mkdirs(); com.eumeter.common.SafeFile.writeText(file, JSONObject().put("said", words).put("seal", mark(s, words)).toString(2) + "\n", ownerOnly = true)
    }.isSuccess

    /** What a bridge.json that is not believed said, set aside. False: it could not be. */
    fun keep(v: com.eumeter.keys.core.VaultSession, s: BridgeSettings, atLogin: Boolean): Boolean = put(v) { it.put("bridge", JSONObject(s.toJson())).put("atLogin", atLogin) }
    /** The record had the known-breach check on. */
    fun keepBreach(v: com.eumeter.keys.core.VaultSession): Boolean = put(v) { it.put("breach", true) }

    fun read(v: com.eumeter.keys.core.VaultSession): Old? = json(v)?.let { o -> Old(chosen(BridgeSettings.parse(o.optJSONObject("bridge")?.toString())), o.opt("breach") == true, o.opt("atLogin") == true).takeIf { lines(it).isNotEmpty() } }
    fun drop() { runCatching { file.delete() } }

    /** The question stands, or will in a moment: whoever wants something of the switches waits for it ([Bridge.pair]). */
    @Volatile var standing = false

    /**
     * With the vault open, after both files were looked at: asks where something was set aside and nobody answered yet.
     * [restore]: switches on what the answer says yes to, true when it could be kept. Blocking; never on the window's thread.
     */
    fun ask(model: LockModel, program: String?, raise: () -> Unit, restore: (Old) -> Boolean, leave: () -> Unit) {
        // (nothing can be noted while the vault is only read: it waits, unasked)
        if (model.readOnly) { standing = false; return }
        val old = runCatching { runBlocking { model.changeNow { s ->
            val o = if (LocalSeals.last(s.state, s.deviceId, ASKED) > 0) null else read(s)
            if (o == null) LocalSeals.reached(s, ASKED, 1)
            listOf(o)
        } } }.getOrNull() ?: return                      // locked again: at the next unlock
        val o = old[0] ?: run { drop(); standing = false; return }
        if (model.beforeAsk != null) return
        standing = true
        val ask = LockModel.BeforeAsk(lines(o), program.takeIf { o.settings.enabled && o.settings.clients.isNotEmpty() }?.let { Shown.name(it, 200) }, CompletableDeferred())
        model.beforeAsk = ask
        // (the vault locked between the look and this: nobody would close it)
        if (model.openState() == null) { if (model.beforeAsk === ask) model.beforeAsk = null; return }
        raise()
        val yes = runBlocking { ask.answer.await() }
        if (yes == null) return                         // not answered: asked again at the next unlock
        if (yes && !restore(o)) { standing = false; return }        // (said by whoever could not keep it)
        if (!yes) leave()
        runCatching { runBlocking { model.changeNow { s -> LocalSeals.reached(s, ASKED, 1) } } }
        drop(); standing = false
    }

    companion object {
        /** The vault's note that this device's question was answered, or that there was none ([LocalSeals]). */
        const val ASKED = "before-update"

        /** What [o] would switch on, each in the words Settings has for it. Empty: nothing worth a question. */
        fun lines(o: Old): List<String> = buildList {
            val s = o.settings
            if (s.enabled) {
                val under = listOfNotNull("suggestions under login boxes".takeIf { s.inline }, "the offer to save new logins".takeIf { s.offerSave },
                    "made passwords".takeIf { s.suggest }, "identities and cards".takeIf { s.forms }, "passkeys".takeIf { s.passkeys })
                add("Filling in eubrowser" + if (under.isEmpty()) "" else ", with " + under.joinToString(", "))
            }
            if (s.sshAgent) add("ssh and git use the SSH keys kept in eusafe" + if (o.atLogin) ", and eusafe starts when you log in" else "")
            if (s.terminal) add("A command in the terminal may ask eusafe for a secret, with a question each time")
            if (o.breach) add("The known-breach check, which eubrowser carries")
            if (s.closeLocks == true) add("Closing eusafe's window locks it")
        }

        /** (the eusafe before the seal always wrote "closing locks it: false", chosen or not: that is no choice) */
        fun chosen(s: BridgeSettings): BridgeSettings = if (s.closeLocks == false) s.copy(closeLocks = null) else s

        /**
         * eubrowser's own program on this computer, AS IT RUNS; null: not here. Its launcher (eubrowser/desktop/eubrowser)
         * starts the engine's `firefox`, which is a few kilobytes and turns into `firefox-bin` beside it at once: that is
         * the file the kernel names for a running eubrowser, and the one a permission must be bound to (2026-12-26: bound
         * to the starter, the yes gave eubrowser nothing; seen with the real engine). An engine without the two is its `firefox`.
         * [named]: the launcher's EUBROWSER_HOME, for the tests. NOT READ FROM EUSAFE'S OWN ENVIRONMENT (2026-12-27, the tenth read): whoever
         * started eusafe wrote that, and so chose the program that the person's one yes would let fill. An eubrowser kept
         * elsewhere is then not found here, gets no permission by this yes, and asks for itself, in a question that names it as it runs.
         */
        fun eubrowser(home: String = System.getProperty("user.home"), named: String? = null): String? = runCatching {
            val engine = File(named?.takeIf { it.isNotBlank() } ?: "$home/.local/share/eubrowser", "firefox")
            listOf("firefox-bin", "firefox").map { File(engine, it) }.firstOrNull { it.canExecute() }?.toPath()?.toRealPath()?.toString()
        }.getOrNull()
    }
}
