package com.eumeter.eustudio.desktop

import com.eumeter.common.SafeFile
import com.eumeter.desk.XdgPaths
import com.eumeter.eustudio.Engine
import com.eumeter.eustudio.ProjectFiles
import com.eumeter.eustudio.studio.MicIn
import com.eumeter.eustudio.studio.MidiDoor
import com.eumeter.eustudio.studio.SoundOut
import com.eumeter.eustudio.studio.StudioHost
import kotlinx.coroutines.CoroutineScope
import java.io.File

/**
 * THE STUDIO ITSELF IS SHARED WITH THE PHONE (2026-12-09): the open project
 * and everything done to it is `eustudio/src/main/…/studio/Studio.kt`,
 * compiled here as source. This file is the computer's side of it
 * ([DeskHost]): the sound card, the microphone and MIDI through javax.sound,
 * the settings file, the system's dialogs.
 */
typealias Studio = com.eumeter.eustudio.studio.Studio

/** The studio on this computer. [quiet] is for the tests: no sound card, no MIDI, nothing kept in the person's settings. */
fun deskStudio(scope: CoroutineScope, quiet: Boolean = false): Studio = Studio(scope, DeskHost, quiet)

object DeskHost : StudioHost {
    private val prefsFile = File(XdgPaths.config, "eustudio/eustudio.properties")

    override fun out(engine: Engine): SoundOut = AudioOut(engine)
    override fun mic(sampleRate: Int): MicIn = Mic(sampleRate)
    override fun midi(onNote: (pitch: Int, velocity: Float, down: Boolean) -> Unit): MidiDoor = MidiIn(onNote)

    override fun lastFolder(): File? = SafeFile.readProperties(prefsFile).getProperty("last")?.let(::File)
    override fun keepLast(dir: File) = SafeFile.writeProperties(prefsFile, SafeFile.readProperties(prefsFile).apply { setProperty("last", dir.absolutePath) })

    /** A visible folder of the person's own. */
    override val home: File get() = File(System.getProperty("user.home"), "Music").let { if (it.isDirectory) File(it, "eustudio") else File(System.getProperty("user.home"), "eustudio") }

    override fun chooseSound(onChosen: (File) -> Unit) = chooseSoundFile(home, onChosen)
    override fun chooseSave(suggested: File, onChosen: (File) -> Unit) = chooseSaveFile(suggested, onChosen)
}
