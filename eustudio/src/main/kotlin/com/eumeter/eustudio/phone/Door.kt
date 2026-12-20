package com.eumeter.eustudio.phone

import java.io.File

/**
 * WHAT ONLY THE ACTIVITY CAN DO FOR THE SCREENS: the system's choosers, the
 * microphone's permission, leaving a piece. The screens know this and no
 * Android, so a test can draw them as they are (eustudio-desktop's
 * PhoneSceneTest, at a phone's size).
 */
interface PhoneDoor {
    /** Where the pieces are kept. */
    val home: File
    fun importProject(then: (File?, String) -> Unit)
    fun exportProject(folder: File, say: (String) -> Unit)
    fun exportWav()
    fun shareWav()
    fun closeProject()
    val micAllowed: Boolean
    /** Android will not ask again: the way on is the app's page in the phone's settings. */
    val micRefusedForGood: Boolean
    fun askMic(then: (Boolean) -> Unit)
    fun openAppSettings()
}
