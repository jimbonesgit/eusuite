package com.eumeter.keys.desktop

import java.io.File

/**
 * THE EUBROWSER ENGINE the end-to-end tests work on a copy of, NAMED BY THE BUILD (2026-12-23; docs/TESTS.md). The
 * harnesses looked for it under the home folder, and since a test's home is one of its own (2026-12-22) there is
 * none there: the three tests that are run only when asked (EULOCK_E2E=1) could no longer run at all. It is given by
 * name, `-Peubrowser.engine=<the folder of the installed engine>`; without it they are skipped with this sentence.
 * The engine is a program, copied and never changed; nobody's profile is in it.
 */
internal fun engineArgs(): List<String> {
    val e = System.getProperty("eubrowser.engine")
    org.junit.Assume.assumeTrue("the eubrowser engine was not named: -Peubrowser.engine=<folder>", e != null && File(e).isDirectory)
    return listOf("--engine", e!!)
}

/**
 * As if the person had said yes to this engine once: its token counts, from the program file the engine's copy runs.
 * The copy's place is made up by the harness as it starts, so the file is taken from the first engine that connects,
 * as the kernel names it (2026-12-25: a token counts only from the file it was given to, §14.49, and these runs, made
 * only when asked for, still allowed a browser with no file: they could give nothing since).
 */
internal fun allowTheEngine(bridge: Bridge, tokenHash: String) {
    check(bridge.trusted())
    bridge.update { it.copy(enabled = true, clients = listOf(BridgeSettings.Client("eubrowser", tokenHash, 0))) }
    val look = Who.look
    Who.look = { pid -> look(pid).also { w ->
        val e = w.exe
        if (e != null && w.named && File(e).name.startsWith("firefox") && bridge.settings.clients.any { it.exe.isEmpty() })
            bridge.update { it.copy(clients = it.clients.map { c -> c.copy(exe = e) }) }
    } }
}
