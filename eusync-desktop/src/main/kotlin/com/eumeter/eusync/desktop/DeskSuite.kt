package com.eumeter.eusync.desktop

import com.eumeter.common.CarryLent
import com.eumeter.common.EuApps
import com.eumeter.eusync.core.CarryFolderTree
import com.eumeter.eusync.core.FileTree
import com.eumeter.eusync.core.LocalTree
import com.eumeter.eusync.core.SuiteTree
import java.io.File

/**
 * THE CARRIER'S COMPUTER HALF (docs/EUSUITE.md): each family app's carry
 * folder is a plain folder, `<data>/<app>/carry` (`~/.local/share/<app>/carry`),
 * picked up when it exists — no app needs to be running, and an app gains a
 * part the first time it makes its folder. Every other app's files wait in
 * eusync's own `<data>/eusync/eusuite-elsewhere` and are handed over when
 * the app's folder appears (SuiteTree.adopt). What is carried sits under
 * `eusuite/<app's carryName>`: the name it was first carried under, which a
 * renamed app keeps (eusafe's is still `eusuite/eulock`), so devices on
 * different versions and the files already on the remote stay one set.
 */
object DeskSuite {
    const val ELSEWHERE_DIR = "eusuite-elsewhere"

    /** The apps whose carry folders eusync looks for: the family, less eusync and eumeter (whose record has its own pass). */
    val APPS: List<EuApps.App> = EuApps.WITH_DOOR.filter { it != EuApps.EUSYNC && it != EuApps.EUMETER }

    fun carryDir(data: File, app: EuApps.App): File = File(File(data, app.name), "carry")

    /** [app]'s carry folder, read with what is known of [app]: where the files it lends in pieces can be (eu-common CarryLent.From). */
    private fun folder(dir: File, app: EuApps.App): CarryFolderTree = CarryFolderTree(dir, CarryLent.From.onComputer(app, File(System.getProperty("user.home"))))
        .also { if (it.mended > 0 && app != EuApps.EUREFERENCES) onMended(app, it.mended) }

    /** Lines of a list that is not the app's own word were taken out of its folder ([CarryFolderTree.mended]): the window says so in the history. (Not of eureferences: a file called .pdf that is none is an honest line there; it goes without a word.) */
    @Volatile var onMended: (EuApps.App, Int) -> Unit = { _, _ -> }

    /**
     * eusafe's carry folder, once the person has told eusafe that eusync may carry what they share with people
     * (eusafe then keeps `with/.on` there; it takes it away on a no). Without it nothing under `with/` is read
     * or written by eusync: no room is named there and no pass runs.
     */
    fun eusafe(data: File): LocalTree? = carryDir(data, EuApps.EUSAFE).takeIf { File(it, "with/.on").isFile }?.let { folder(it, EuApps.EUSAFE) }

    /** eusafe's carry folder for its vault (eusync-core VaultPass), or null while eusafe has made none here. */
    fun vault(data: File): LocalTree? = carryDir(data, EuApps.EUSAFE).takeIf { it.isDirectory }?.let { folder(it, EuApps.EUSAFE) }

    /** eubooks' carry folder, or null while eubooks has made none here (its switch is off, or it was never opened). */
    fun books(data: File): LocalTree? = carryDir(data, EuApps.EUBOOKS).takeIf { it.isDirectory }?.let { folder(it, EuApps.EUBOOKS) }

    /** eureferences' carry folder (eusync-core RefsPass), or null while eureferences has made none here (it lends nothing). */
    fun references(data: File): LocalTree? = carryDir(data, EuApps.EUREFERENCES).takeIf { it.isDirectory }?.let { folder(it, EuApps.EUREFERENCES) }

    /**
     * What this computer wants of the PDFs kept with the record: `<carry>/.want`, lines `files/<hash>⇥<size>`, beside
     * `.lent` and like it never carried. Absent (as today: a computer lends, it does not fetch): no piece is ever
     * written into this computer's folder.
     */
    fun referencesWant(data: File): Map<String, Long> =
        com.eumeter.eusync.core.RefsPass.parseWant(runCatching { File(carryDir(data, EuApps.EUREFERENCES), com.eumeter.eusync.core.RefsPass.WANT_FILE).takeIf { it.isFile }?.readText() }.getOrNull())

    /** What arrived for a room's people pass while eusafe was not here: kept in eusync's own folder, apart from the record's. */
    fun peopleElsewhere(data: File): FileTree = FileTree(File(File(data, EuApps.EUSYNC.name), "people-elsewhere").apply { mkdirs() })

    fun elsewhereDir(data: File): File = File(File(data, EuApps.EUSYNC.name), ELSEWHERE_DIR)

    /** The suite as this computer has it now, under [data] (XDG data home). */
    fun tree(data: File): SuiteTree {
        val parts = APPS.mapNotNull { app ->
            carryDir(data, app).takeIf { it.isDirectory }?.let { dir ->
                // what eusafe keeps for single shared rooms is carried to those rooms, never with the record (PeoplePass)
                val tree: LocalTree = folder(dir, app)
                app.carryName to (if (app == EuApps.EUSAFE) com.eumeter.eusync.core.PeoplePass.own(tree) else tree)
            }
        }.toMap()
        return SuiteTree(parts, FileTree(elsewhereDir(data).apply { mkdirs() }))
    }
}
