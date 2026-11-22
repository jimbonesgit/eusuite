package com.eumeter.euclock.desktop

import com.eumeter.common.FamilyClock
import com.eumeter.common.SafeFile
import com.eumeter.common.UseRows
import com.eumeter.desk.FamilySocket
import com.eumeter.euclock.EditorPlace
import com.eumeter.euclock.core.Book
import com.eumeter.euclock.core.BookFiles
import com.eumeter.euclock.core.ClockRows
import org.json.JSONObject
import java.io.File

/**
 * EUCLOCK'S `use` ON THE DESKTOP — the phone's FamilyOffers `use`, over
 * euclock's family socket: the clock-use rows (eu-common ClockUse, one per
 * stopwatch run and per lap, each named) whose start falls in `arg` = "<fromMs>..<toMs>",
 * for eumeter desktop to seal as its own data (its DesktopFamilyUse), the
 * very rows the Data page reads. Only while "Let eumeter record these" is on
 * (off by default); otherwise `{ok:false, error:"off"}`, which eumeter reads
 * as nothing offered. The socket is the person's own (0600), so — as every
 * desktop door — the caller is one of their programs; eumeter is the only
 * one that asks.
 *
 * The desktop's own engine only notifies (no ring is answered or missed), so
 * there are no own-engine rows here: runs and laps only.
 */
object DeskUse {
    const val OP = "use"

    fun answer(req: JSONObject): JSONObject {
        if (!DeskPrefs().shareWithEumeter) return FamilySocket.err("off")
        val (from, to) = FamilyClock.parseWindow(req.optString("arg").ifBlank { null }) ?: return FamilySocket.err("bad-window")
        val rows = ClockRows.inWindow(ClockRows.all(book(), emptyList(), com.eumeter.euclock.core.WatchBook.parse(DeskFiles.read("watches.json"))), from, to)
        return FamilySocket.ok()
            .put("rows", UseRows.file(rows))
            .put("through", minOf(to, System.currentTimeMillis()))
    }

    /** The kept runs as written (every change is written at once: DeskStore); each stopwatch's last run comes from watches.json. */
    private fun book() = Book(
        runs = BookFiles.readRuns(DeskFiles.read("runs.csv")),
        laps = BookFiles.readLaps(DeskFiles.read("laps.csv")),
        assigned = BookFiles.readAssigned(DeskFiles.read("assigned.csv")),
    )

    /** The Data page's export: the system's own save dialog (native chrome), then a safe write. */
    fun saveCsv(csv: String, say: (String) -> Unit = {}) {
        val d = java.awt.FileDialog(null as java.awt.Frame?, "Export the rows", java.awt.FileDialog.SAVE)
        d.file = "euclock-clock-use.csv"
        d.isVisible = true
        val name = d.file ?: return
        val f = File(d.directory ?: return, if (name.endsWith(".csv")) name else "$name.csv")
        // said either way: where it went, or why it didn't (a folder that can't be written used to fail without a word)
        runCatching { SafeFile.writeText(f, csv) }
            .onSuccess { say("Saved as ${f.path}") }
            .onFailure { say("The rows weren't saved to ${f.path}: ${it.message ?: it.javaClass.simpleName}") }
    }

    /** The one editor's desktop words and way into eumeter (shared/Editor.kt). */
    fun editorPlace(clocks: DeskClocks, say: (String) -> Unit = {}) = EditorPlace.desktop { item, view ->
        if (!clocks.openInEumeter(item.uid, item.name, view)) say("eumeter didn't open it. Is it still running?")
    }
}
