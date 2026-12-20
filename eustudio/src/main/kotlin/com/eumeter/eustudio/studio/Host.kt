package com.eumeter.eustudio.studio

import com.eumeter.eustudio.Engine
import java.io.File

/**
 * WHAT THE COMPUTER AND THE PHONE DO DIFFERENTLY for one [Studio]: the way
 * out to the speakers, the microphone, MIDI, where the last project and new
 * ones are kept, and the system's own choosers. Everything else of the studio
 * (the project, its edits, the files, the takes) is the same code on both.
 */
interface StudioHost {
    fun out(engine: Engine): SoundOut
    fun mic(sampleRate: Int): MicIn
    fun midi(onNote: (pitch: Int, velocity: Float, down: Boolean) -> Unit): MidiDoor
    /** The folder open last time, as it was kept; null when none was. */
    fun lastFolder(): File?
    fun keepLast(dir: File)
    /** Where new projects go unless the person chooses elsewhere. */
    val home: File
    /** The system's chooser for a sound file; [onChosen] gets a file that can be read. */
    fun chooseSound(onChosen: (File) -> Unit)
    /** The system's chooser for where to save; [onChosen] gets the file to write. */
    fun chooseSave(suggested: File, onChosen: (File) -> Unit)
    /** How a written file is named to the person (a path on the computer; on the phone the name they chose). */
    fun said(file: File): String = file.path
}

/** The way out to the speakers: pulls the engine for as long as it runs. */
interface SoundOut {
    /** Why there is no sound, when there is none. */
    val trouble: String?
    fun start()
    fun stop()
    /** Why what is played would not be heard though the way out is open (the phone's volume is at zero); null when nothing is known to be in the way. */
    val hushed: String? get() = null
    /** Something is about to sound: other apps' music is asked to stop. [onTaken]: another app, or a call, took the sound since. */
    fun claim(onTaken: () -> Unit) {}
    /** Nothing sounds any more: other apps may have the sound back. */
    fun release() {}
}

/** The microphone: one take at a time, as mono samples at the engine's rate. */
interface MicIn {
    val level: Float
    val seconds: Double
    val recording: Boolean
    val trouble: String?
    fun start()
    fun stop(): FloatArray
}

interface MidiDoor {
    /** Opens what is plugged in; the names of the devices now listened to. */
    fun look(): List<String>
    fun close()
}
