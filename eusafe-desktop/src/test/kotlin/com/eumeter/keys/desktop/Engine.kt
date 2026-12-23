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
