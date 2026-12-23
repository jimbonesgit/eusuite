package com.eumeter.keys.core

import com.eumeter.common.SafeFile
import java.io.File

/**
 * A SMALL FILE WRITTEN WHOLE FOR EUSYNC TO CARRY, such as the hand-over's two messages ([Handover.NEW],
 * [Handover.HAVE]).
 *
 * eusync knows a file it has agreed on by its size and its time, and does not open one whose size and time are the
 * agreed ones. The hand-over's messages of one kind are all the same length, so one written in the same
 * millisecond as the file it replaces (the ask of another device that eusync had just brought, say) had the size
 * and time eusync agreed on a moment before: it was never sent, and the hand-over waited for an answer until it
 * gave up (docs/EUSAFE.md §14.33).
 *
 * So what is written here is always LATER, by the file's own time, than the file it replaces, whatever the clock
 * said: no two writes in a row can look alike from outside.
 */
object CarriedFile {
    fun write(f: File, text: String) {
        val was = if (f.isFile) f.lastModified() else 0L
        f.parentFile?.mkdirs()
        SafeFile.writeText(f, text)
        if (was > 0L && f.lastModified() <= was) f.setLastModified(was + 1)
    }
}
