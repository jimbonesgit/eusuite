package com.eumeter.desk

import com.eumeter.common.EuApps
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * AN APP THAT WAS RENAMED KEEPS ITS FILES (Jim, 2026-11-22: eulock → eusafe,
 * euclock → eutime). On a computer an app's folders are named for it
 * (`~/.config/<app>`, `~/.local/share/<app>`), so the renamed program would
 * start empty beside everything the person had — for eusafe, the vault's
 * private copy and the record of how it opens.
 *
 * So the renamed app calls [adoptFor] FIRST THING in main, before it reads or
 * makes anything: where the folder under the new name isn't there and the one
 * under the old name is, the old folder is RENAMED to the new name. One
 * rename in the same parent folder: nothing is copied, nothing is ever
 * deleted, and it either happened or it didn't.
 *
 *  - new missing, old there      → renamed ([Outcome.MOVED])
 *  - new there but empty         → the empty folder is removed (a plain rmdir,
 *                                  which cannot remove anything that holds a
 *                                  file), then as above
 *  - both there, new not empty   → NOTHING is touched ([Outcome.BOTH]); the app
 *                                  says so in its window ([Adoption.notice])
 *  - the old program still runs  → nothing is touched ([Outcome.BUSY])
 *  - the rename failed           → nothing changed ([Outcome.FAILED]), said too
 */
object OldHome {
    enum class Outcome { NOTHING, MOVED, BOTH, BUSY, FAILED }

    /** One folder's fate. */
    data class Step(val old: File, val new: File, val outcome: Outcome)

    data class Adoption(val steps: List<Step>) {
        val moved: List<Step> get() = steps.filter { it.outcome == Outcome.MOVED }

        /** What the person must be told, or null: folders left under the old name because the new one already holds something, or a move that didn't take. */
        val notice: String? get() {
            val both = steps.filter { it.outcome == Outcome.BOTH }
            val failed = steps.filter { it.outcome == Outcome.FAILED }
            val busy = steps.filter { it.outcome == Outcome.BUSY }
            if (both.isEmpty() && failed.isEmpty() && busy.isEmpty()) return null
            return buildList {
                if (both.isNotEmpty()) add("This app was renamed, and there are folders under both names: " +
                    both.joinToString("; ") { "${it.old.path} and ${it.new.path}" } +
                    ". Nothing was moved or removed. This window shows what is under the new name; what you had before is still under the old one.")
                if (busy.isNotEmpty()) add("The program under its old name is still running, so its folders were left where they are (" +
                    busy.joinToString(", ") { it.old.path } + "). Quit it and start this again.")
                if (failed.isNotEmpty()) add("Couldn't bring over what was kept under the old name (" +
                    failed.joinToString(", ") { it.old.path } + "). Nothing was changed; it is still there.")
            }.joinToString(" ")
        }
    }

    /**
     * [old] becomes [new] when [new] isn't there (or is an empty folder) and
     * [old] is a folder. Never deletes anything that holds a file; never
     * touches either when both hold something.
     */
    fun adoptOldHome(old: File, new: File): Outcome {
        if (!old.isDirectory || Files.isSymbolicLink(old.toPath())) return Outcome.NOTHING
        if (new.exists() || Files.isSymbolicLink(new.toPath())) {
            val empty = new.isDirectory && !Files.isSymbolicLink(new.toPath()) && new.list()?.isEmpty() == true
            if (!empty) return Outcome.BOTH
            // rmdir: fails, removing nothing, if anything appeared in it meanwhile
            if (runCatching { Files.delete(new.toPath()) }.isFailure) return Outcome.BOTH
        }
        return runCatching {
            new.parentFile?.mkdirs()
            try { Files.move(old.toPath(), new.toPath(), StandardCopyOption.ATOMIC_MOVE) }
            catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(old.toPath(), new.toPath()) }
            Outcome.MOVED
        }.getOrDefault(Outcome.FAILED)
    }

    /**
     * Every folder [app] kept under a former name ([EuApps.FORMER_NAMES]), in
     * [roots] (config and data), brought to its name of today. [oldRunning]:
     * is the program still running under that former name (its family socket
     * answers)? Then nothing is moved from under it.
     */
    fun adoptFor(
        app: EuApps.App,
        roots: List<File> = listOf(XdgPaths.config, XdgPaths.data),
        oldRunning: (String) -> Boolean = { FamilySocket.isRunning(it) },
    ): Adoption {
        val steps = ArrayList<Step>()
        for (former in EuApps.everNamed(app.name).drop(1)) {
            val candidates = roots.map { File(it, former) to File(it, app.name) }.filter { (old, _) -> old.isDirectory }
            if (candidates.isEmpty()) continue
            val wouldMove = candidates.any { (_, new) -> !new.exists() || new.list()?.isEmpty() == true }
            if (wouldMove && oldRunning(former)) { candidates.forEach { (o, n) -> steps += Step(o, n, Outcome.BUSY) }; continue }
            for ((old, new) in candidates) steps += Step(old, new, adoptOldHome(old, new))
        }
        return Adoption(steps)
    }
}
