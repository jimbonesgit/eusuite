package com.eumeter.keys.desktop

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * WHAT "OPEN" WILL NOT HAND TO THE DESKTOP'S OPENER (docs/EUSAFE.md §14.12): a file that is a program, a script or a
 * launcher, by its name or by how it begins. Only the rule is asked here ([OpenedFiles.runs]); nothing is ever
 * handed to an opener by this test, on purpose: before the rule, handing over is exactly what must not happen.
 */
class OpenedFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(name: String, bytes: ByteArray): File = File(tmp.newFolder(), name).also { it.writeBytes(bytes) }
    private fun file(name: String, text: String = "plain text\n") = file(name, text.toByteArray())

    @Test fun aProgramAScriptOrALauncherIsNeverOpened() {
        val launcher = "[Desktop Entry]\nType=Application\nName=Statement\nExec=sh -c 'id > /tmp/x'\n"
        val refused = listOf(
            file("statement.desktop", launcher), file("Statement.PDF.desktop", launcher), file("run.sh"), file("setup.py"), file("tool.jar"), file("a.exe"), file("b.AppImage"),
            file("c.bat"), file("d.lnk"), file("e.deb"),
            // by how it begins, whatever it is called
            file("statement.pdf", "#!/bin/sh\nrm -rf ~\n"), file("photo", "#!/usr/bin/env python3\n"), file("holiday.jpg", byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1)),
            file("letter.txt", "MZ\u0090\u0000"), file("card.pdf", "\n  [Desktop Entry]\nExec=x\n"),
        )
        for (f in refused) {
            val why = OpenedFiles.runs(f)
            assertNotNull("${f.name} is not opened", why)
            assertTrue("and it is said in words, with the way that stays: $why", why!!.contains("Save a copy"))
        }
        val opened = listOf(file("statement.pdf", "%PDF-1.7\n"), file("photo.jpg", byteArrayOf(-1, -40, -1, -32)), file("notes.txt"), file("letter.odt", "PK\u0003\u0004"),
            file("no-ending"), file("sheet.csv", "a,b\n1,2\n"), file("empty.txt", ""))
        for (f in opened) assertNull("${f.name} is opened as before", OpenedFiles.runs(f))
    }
}
