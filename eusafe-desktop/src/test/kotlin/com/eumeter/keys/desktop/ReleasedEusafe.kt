package com.eumeter.keys.desktop

import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/**
 * A RELEASED EUSAFE, DRIVEN: a Java of its own, with the jars of an installed package and this one class of the tests
 * beside them, sets up a made-up vault in the folders it is given, as its window would, and switches everything on. So
 * the files an update meets are the released program's own, and not ours made to look like them. What differs between
 * the releases is called by name.
 */
object ReleasedEusafe {
    fun run(jars: String, config: File, data: File, sync: File, home: File): String {
        val mine = File(ReleasedEusafe::class.java.protectionDomain.codeSource.location.toURI()).path
        // (copied first: a program started with "/opt/eusafe/…" on its line would be taken for the installed eusafe by the computer's updater)
        val own = File(home, "released").apply { mkdirs() }
        val cp = File(jars).listFiles()!!.filter { it.name.endsWith(".jar") }.joinToString(File.pathSeparator) { it.copyTo(File(own, it.name)).path } + File.pathSeparator + mine
        val p = ProcessBuilder(File(System.getProperty("java.home"), "bin/java").path, "-Djava.awt.headless=true", "-Duser.home=${home.path}", "--add-opens=java.base/sun.nio.ch=ALL-UNNAMED",
            "-cp", cp, "com.eumeter.keys.desktop.ReleasedEusafe", config.path, data.path, sync.path).redirectErrorStream(true)
        p.environment().let { e -> e.keys.filter { it.startsWith("XDG_") || it.startsWith("DBUS") || it == "DISPLAY" || it == "WAYLAND_DISPLAY" }.forEach(e::remove); e["HOME"] = home.path }
        return p.start().let { r -> val s = r.inputStream.bufferedReader().readText(); r.waitFor(); s }
    }

    private fun call(o: Any, name: String, vararg a: Any?): Any? = o.javaClass.methods.first { it.name == name && it.parameterCount == a.size }.invoke(o, *a)
    private fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 30_000; while (!ok()) { check(System.currentTimeMillis() < end) { "never: $what" }; Thread.sleep(20) } }

    @JvmStatic fun main(a: Array<String>) {
        val config = File(a[0]); val data = File(a[1])
        println("from " + LockModel::class.java.protectionDomain.codeSource.location)
        val m = LockModel(DesktopPlatform(config, data), CoroutineScope(SupervisorJob() + Dispatchers.Default)); m.start()
        until("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null); val p = (m.screen as LockModel.Screen.Start).phrase
        m.establish(p, a[2], "Sync"); until("quick") { m.screen is LockModel.Screen.Quick && !m.busy }
        m.enrolQuick(p, "computer pass".toCharArray()); until("open") { m.screen == LockModel.Screen.Open && !m.busy }
        fun f(name: String, value: String, hidden: Boolean = false) = EntryVersion.Field(name, value, hidden)
        val drafts = listOf(EntryDraft(title = "Test site", user = "me", password = "pw-123", urls = listOf("http://127.0.0.1")),
            EntryDraft(title = "Elsewhere", user = "x", password = "never-here", urls = listOf("https://other.example")),
            EntryDraft(kind = "identity", title = "Anna at home", fields = listOf(f("First names", "Anna"), f("Last name", "Dyke"), f("Birthday", "1988-04-07"),
                f("Address line 1", "12 Long Lane"), f("Address line 2", "Preset by the page"), f("City", "Exampleton"), f("State or region", "Leinster"), f("Postcode", "EX1 2MP"),
                f("Country", "Ireland"), f("Phone", "+353 1 555 0100"), f("Email", "anna@example.org"), f("Company", "Dyke & Co"))),
            EntryDraft(kind = "card", title = "Everyday card", fields = listOf(f("Cardholder", "Anna Dyke"), f("Card number", "4111 1111 1111 1111", true), f("Expires", "04/31"), f("Security code", "737", true), f("PIN", "9999", true))))
        val done: (String) -> Unit = {}
        for (d in drafts) { val n = m.vault.live.size; val s = m.javaClass.methods.first { it.name == "save" && it.parameterTypes.first() == String::class.java }
            if (s.parameterCount == 3) s.invoke(m, null, d, done) else s.invoke(m, null, d, null, done)
            until(d.title) { m.vault.live.size > n && !m.busy } }
        m.setLockMinutes(15); until("the lock time") { !m.busy && m.record!!.lockMinutes == 15 }
        m.setBreachOn(true); until("the check") { !m.busy && m.record!!.breachOn }
        val b = Bridge::class.java.constructors.first { c -> c.parameterTypes.none { it.name.endsWith("DefaultConstructorMarker") } }.let { c ->
            val nothing: () -> Unit = {}
            val args = ArrayList<Any?>(listOf(m, config, File(data, "run/agent.sock").toPath())); while (args.size < c.parameterCount) args += nothing
            c.newInstance(*args.toTypedArray()) }
        // the browser allowed with the token its profile holds, and every switch on: written by the released program itself
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest("test-token".toByteArray()).joinToString("") { "%02x".format(it) }
        val on: (BridgeSettings) -> BridgeSettings = { BridgeSettings.parse("""{"enabled":true,"sshAgent":true,"terminal":true,"clients":[{"name":"eubrowser","tokenHash":"$hash","added":1797700000000}]}""") }
        call(b, "update", on)
        m.closeNow(); println("DONE"); System.out.flush(); Runtime.getRuntime().halt(0)
    }
}
