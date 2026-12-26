package com.eumeter.common

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * THE LIST IS WHOLE, BOTH WAYS: every page of the store, every phone app and every computer package this repo makes is in
 * [EuApps], and nothing is there that is not made. eutube was missing for three weeks and nothing noticed (Jim, 2026-12-25).
 */
class EuAppsWholeTest {
    private val repo: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "store/apps").isDirectory }
    private fun text(path: String) = File(repo, path).readText()
    /** The words of a shell list: NAME=(a b c). */
    private fun list(path: String, name: String): Set<String> =
        Regex("(?m)^$name=\\(([^)]*)\\)").find(text(path))!!.groupValues[1].split(Regex("\\s+")).filter { it.isNotBlank() }.toSet()

    @Test fun everyPageOfTheStoreIsAnAppHereAndTheOtherWay() {
        val pages = File(repo, "store/apps").listFiles { f -> f.name.endsWith(".json") }!!.map { JSONObject(it.readText()) }
        assertEquals(EuApps.ALL.map { it.name }.toSet(), pages.map { it.getString("app") }.toSet())
        for (p in pages) {
            val on = p.getJSONArray("platforms").let { a -> (0 until a.length()).map { a.getString(it) } }
            val app = EuApps.byName(p.getString("app"))!!
            assertEquals("${app.name} on a phone", "phone" in on, app.onPhone)
            assertEquals("${app.name} on a computer", "computer" in on, app.onComputer)
        }
    }

    @Test fun everyPhoneAppMadeHere() {
        assertEquals(EuApps.ALL.filter { it.onPhone }.map { it.name }.toSet(), list("install-phone.sh", "ALL_APPS"))
        val ids = repo.walkTopDown().maxDepth(3).onEnter { it.name !in setOf("build", ".git", ".gradle", "src", ".claude") }
            .filter { it.name == "build.gradle.kts" }.flatMap { Regex("applicationId = \"([^\"]+)\"").findAll(it.readText()).map { m -> m.groupValues[1] } }.toSet()
        assertTrue("found the build files: $ids", ids.size > 10)
        for (id in ids) assertTrue("$id is no app of EuApps", EuApps.byPackage(id) != null)
        // no two apps under one package
        assertEquals(EuApps.ALL.count { it.onPhone }, EuApps.ALL.mapNotNull { it.androidPackage }.toSet().size)
    }

    @Test fun everyComputerPackageMadeHere() {
        assertEquals(EuApps.ALL.filter { it.onComputer }.map { it.name }.toSet(), list("install-desktop.sh", "ALL_APPS"))
        val debs = Regex("(?m)^for app in ([a-z ]+); do").find(text("scripts/desktop-updates/make-layer-debs.sh"))!!.groupValues[1].split(' ').toSet() +
            Regex("(?m)^Package: ([a-z]+)$").findAll(text("scripts/desktop-updates/make-layer-debs.sh")).map { it.groupValues[1] } +
            repo.listFiles()!!.map { File(it, "build.gradle.kts") }.filter { it.isFile }
                .flatMap { Regex("packageName = \"([a-z]+)\"").findAll(it.readText()).map { m -> m.groupValues[1] } }
        for (d in debs - EuApps.NO_APP) assertTrue("the package $d is no app of EuApps", EuApps.byProgram(d)?.onComputer == true || EuApps.byName(d)?.onComputer == true)
        assertTrue(debs.containsAll(EuApps.NO_APP))
        assertTrue(EuApps.NO_APP.none { EuApps.byName(it) != null })
    }

    /** eutube has no door: nothing is asked of it, offered for it or carried for it. */
    @Test fun anAppWithoutADoorIsNeverAsked() {
        assertEquals(listOf(EuApps.EUTUBE), EuApps.ALL.filter { !it.door })
        assertFalse(EuApps.EUTUBE in EuApps.WITH_DOOR)
        assertFalse(EuApps.EUTUBE in TonesFamily.phoneTargets() + TonesFamily.desktopTargets())
    }
}
