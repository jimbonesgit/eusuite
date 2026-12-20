package com.eumeter.eufiles.desktop

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * eufiles' pictures for its store page (store/README.md): the real screens over a made-up home. STORE_FILES names a
 * folder of made-up files to fill it with (Documents, Pictures, DCIM, Download). Does nothing unless EUFILES_SHOTS and STORE_FILES are set.
 */
class StoreShotsTest {
    @Test fun pictures() {
        val from = System.getenv("STORE_FILES"); assumeTrue(from != null && System.getenv("EUFILES_SHOTS") != null)
        fun set(home: File) {
            File(from!!).copyRecursively(home, overwrite = true)
            File(home, "Download").renameTo(File(home, "Downloads")); File(home, "DCIM/Camera").renameTo(File(home, "Pictures/Camera")); File(home, "DCIM").deleteRecursively()
            // days of their own, as files have
            var d = 0L; home.walkTopDown().filter { it.isFile }.sortedBy { it.path.hashCode() }.forEach { it.setLastModified(System.currentTimeMillis() - (d++) * 19 * 3_600_000L) }
        }
        val w = 1680; val h = 1080
        Stage.play("Documents/House", w, h, density = 1.5f, set = ::set) { settle(1500); shot("eufiles-columns") }
        Stage.play("Pictures/Camera", w, h, mapOf("browse.view" to "grid"), density = 1.5f, set = ::set) { settle(3000); shot("eufiles-pictures") }
        Stage.play(null, w, h, density = 1.5f, set = ::set) { settle(3000); shot("eufiles-computer") }
    }
}
