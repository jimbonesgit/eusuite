package com.eumeter.eutube.keep

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Restoring a SmartTube backup empties SmartTube's stores and leaves ours, which its backups never held. */
class OursStayTest {
    @get:Rule val folder = TemporaryFolder()

    private fun names(dir: File) = dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).path }.sorted().toList()

    @Test fun `the preferences folder loses SmartTube's files and keeps the layer's`() {
        val prefs = folder.newFolder("shared_prefs")
        for (n in listOf("com.eumeter.eutube_preferences.xml", "yt_service_prefs.xml", "MediaServiceCache.xml",
                "eutube_phone.xml", "eutube_carrier.xml", "eutube_films.xml", "eutube_subtitle_place.xml", "eutube_phone_asked.xml")) File(prefs, n).writeText("made up")
        File(prefs, "eutube_folder").mkdir(); File(prefs, "eutube_folder/inside.xml").writeText("made up")
        OursStay.clear(prefs)
        assertEquals(listOf("eutube_carrier.xml", "eutube_films.xml", "eutube_phone.xml", "eutube_phone_asked.xml", "eutube_subtitle_place.xml"), names(prefs))
    }

    @Test fun `any other folder is emptied whole, as SmartTube empties it`() {
        val files = folder.newFolder("files")
        File(files, "app_prefs").mkdir(); File(files, "app_prefs/eutube_tv_home_rows").writeText("made up"); File(files, "app_prefs/general_data").writeText("made up")
        File(files, "eutube_loose").writeText("made up")
        OursStay.clear(files)
        assertEquals(emptyList<String>(), names(files))
        assertEquals(true, files.isDirectory)
    }

    @Test fun `a folder that is not there is left alone`() {
        OursStay.clear(File(folder.root, "nothing"))
        OursStay.clear(null)
    }
}
