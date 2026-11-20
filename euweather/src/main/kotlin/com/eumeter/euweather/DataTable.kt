package com.eumeter.euweather

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.common.Csv
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.TableCell
import com.eumeter.euweather.core.TableCol
import com.eumeter.euweather.core.TableView
import com.eumeter.euweather.core.arrangeRows
import com.eumeter.euweather.core.tableCsvRows
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSort
import com.eumeter.look.EuSortArrow
import com.eumeter.look.EuSortHead
import com.eumeter.look.EuSortKey
import java.io.File

/** How each table was left (sorted, columns put away, filtered), while the app is open — a table reopened is as it was. */
private val tableViews = HashMap<String, TableView>()

/** One row's look: its colour ([tint], e.g. a model's), [strong] for the row that matters (the forecast among the years). */
class RowLook(val tint: Color? = null, val strong: Boolean = false)

/**
 * EVERY TABLE OF FIGURES in euweather (Jim, 2026-11-20: "all data tables
 * should be able to like sort by x or y"): one component, the same
 * everywhere.
 *
 * Plain, it is the table: a header and the rows. A TAP ON A HEADER sorts by
 * that column (figures largest first, then smallest first, then the table's
 * own order again) — the arrow beside the name says which. The heading is
 * the family's EuSortHead, with its table cycle (EuSorts.cycle). The ⋯ at the
 * header's end opens the tools IN PLACE (never a dialog): which columns
 * show, a filter ("High > 25, 2003" — conditions by column, or words), and
 * the table as CSV — copied, shared, or saved as a file — exactly as shown,
 * with where it is from in its first lines ([about]).
 *
 * Long tables show [page] rows and a "Show more"; sorting and filtering act
 * on all of them, and so does the CSV. Wide ones scroll sideways. [key]
 * names the table for remembering how it was left.
 */
@Composable
internal fun DataTable(
    key: String,
    title: String,
    cols: List<TableCol>,
    rows: List<List<TableCell>>,
    modifier: Modifier = Modifier,
    first: Dp = 96.dp,
    look: (Int) -> RowLook = { RowLook() },
    pinned: Set<Int> = emptySet(),
    about: List<String> = emptyList(),
    page: Int = 60,
    /** Columns put away until the person brings them out (⋯ › Columns): depth on demand. */
    hiddenAtFirst: Set<String> = emptySet(),
    onRow: ((Int) -> Unit)? = null,
    /** Shown under a row when it is the open one (a month opening into its years, say). */
    under: (@Composable (Int) -> Unit)? = null,
) {
    var view by remember(key) { mutableStateOf(tableViews[key] ?: TableView(hidden = hiddenAtFirst)) }
    fun use(v: TableView) { view = v; tableViews[key] = v }
    var tools by rememberSaveable(key) { mutableStateOf(false) }
    var limit by remember(key, rows.size) { mutableIntStateOf(page) }
    val order = remember(cols, rows, view, pinned) { arrangeRows(cols, rows, view, pinned) }
    // The label column always shows: a row of bare figures can't be read.
    val shown = cols.indices.filter { it == 0 || cols[it].id !in view.hidden }
    val scheme = MaterialTheme.colorScheme

    Column(modifier.fillMaxWidth()) {
        if (tools) TableTools(key, title, cols, rows, order, view, ::use, about, onClose = { tools = false })
        // What has been done to it, while anything has — with the way back.
        val sortedCol = cols.firstOrNull { it.id == view.sortBy }
        if (sortedCol != null || view.filter.isNotBlank() || view.hidden != hiddenAtFirst) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            // The direction is the family's arrow, never a typed "↓" (FAMILY_UI.md §12).
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                if (sortedCol != null) {
                    Text("By ${sortedCol.title}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1)
                    EuSortArrow(!view.descending, size = 14.dp)
                }
                Text(
                    listOfNotNull(
                        if (view.filter.isNotBlank()) "${order.size} of ${rows.size} rows" else null,
                        if (view.hidden != hiddenAtFirst) "${cols.size - shown.size} of ${cols.size} columns put away" else null,
                    ).joinToString(" · ").let { if (sortedCol != null && it.isNotEmpty()) " · $it" else it },
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { use(TableView(hidden = hiddenAtFirst)) }) { EuLabel("Reset") }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cellMin = 60.dp
            val fits = first + cellMin * (shown.size - 1) + 48.dp <= maxWidth
            val inner = if (fits) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState())
            Column(inner) {
                // ── The header: a tap sorts. ──
                Row(Modifier.then(if (fits) Modifier.fillMaxWidth() else Modifier).heightIn(min = 32.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // The family's column heading (eu-look EuSortHead, FAMILY_UI.md §12):
                    // the word, the arrow on the sorted one; its cycle (EuSorts.cycle)
                    // is this table's own — its way, the other way, the table's order.
                    val sort = view.sortBy?.let { EuSort(it, !view.descending) }
                    for (c in shown) {
                        val col = cols[c]
                        val w = if (c == 0) Modifier.width(first) else if (fits) Modifier.weight(1f) else Modifier.width(cellMin + 8.dp)
                        EuSortHead(
                            col.sortKey(), sort,
                            onSort = { use(view.copy(sortBy = it.key, descending = !it.ascending)) },
                            modifier = w,
                            alignEnd = c != 0,
                            onClear = { use(view.copy(sortBy = null, descending = false)) },
                        )
                    }
                    IconBtn(Glyph.MORE, if (tools) "Close the table's tools" else "Columns, filter, copy as CSV", onClick = { tools = !tools }, size = 40.dp, tint = if (tools) scheme.primary else scheme.onSurfaceVariant)
                }
                // ── The rows ──
                SelectionContainer {
                    Column {
                        for (r in order.take(limit)) {
                            val l = look(r)
                            val color = l.tint ?: scheme.onSurface
                            Row(
                                Modifier.then(if (fits) Modifier.fillMaxWidth() else Modifier).heightIn(min = 30.dp)
                                    .then(if (onRow != null) Modifier.clickable { onRow(r) } else Modifier).padding(start = 8.dp, end = 40.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                for (c in shown) {
                                    val w = if (c == 0) Modifier.width(first) else if (fits) Modifier.weight(1f) else Modifier.width(cellMin + 8.dp)
                                    Text(
                                        rows[r].getOrNull(c)?.text.orEmpty(), w, style = MaterialTheme.typography.bodyMedium, color = color,
                                        fontWeight = if (l.strong) FontWeight.SemiBold else null, textAlign = if (c == 0) TextAlign.Start else TextAlign.End, maxLines = 1,
                                    )
                                }
                            }
                            under?.invoke(r)
                        }
                    }
                }
            }
        }
        if (order.size > limit) TextButton(onClick = { limit += page * 3 }, modifier = Modifier.padding(start = 4.dp)) {
            EuLabel("Show ${minOf(page * 3, order.size - limit)} more of ${order.size - limit}")
        }
        if (order.isEmpty() && rows.isNotEmpty()) Text("No row meets the filter.", Modifier.padding(horizontal = 8.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
    }
}

/** A column as the family's sort key: figures start largest first, labels A first (as [TableView.tapped]). */
private fun TableCol.sortKey() = EuSortKey(id, title, startsAscending = !numeric)

/** The ⋯'s tools, in place above the table: columns, filter, CSV. */
@Composable
private fun TableTools(
    key: String, title: String, cols: List<TableCol>, rows: List<List<TableCell>>, order: List<Int>, view: TableView, use: (TableView) -> Unit,
    about: List<String>, onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var said by remember(key) { mutableStateOf<String?>(null) }
    fun csv(): String = Csv.write(tableCsvRows(cols, rows, order, view, about))
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        said = runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(csv().toByteArray()) }; "Saved." }.getOrElse { "Couldn't save: ${it.message}" }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        if (cols.size > 2) {
            Note("Columns shown (the first always is):")
            ChipRow {
                for (c in cols.drop(1)) FilterChip(
                    selected = c.id !in view.hidden,
                    onClick = { use(view.copy(hidden = if (c.id in view.hidden) view.hidden - c.id else view.hidden + c.id)) },
                    label = { Text(c.title, maxLines = 1, softWrap = false) },
                )
            }
        }
        OutlinedTextField(
            value = view.filter, onValueChange = { use(view.copy(filter = it)) }, singleLine = true,
            label = { Text("Filter rows") }, placeholder = { Text("e.g. ${filterExample(cols)}") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        )
        Note("Words match anywhere in a row; “column > number” compares (>, <, >=, <=, =), in the units shown. Commas: all of them.")
        ChipRow {
            Pill("Copy CSV", onClick = {
                val text = csv()
                // The clipboard is carried across processes like a share: a very long table goes as a file instead.
                if (text.length > 400_000) said = "Too long to copy (${order.size} rows) — share or save it as a file."
                else { clip.setText(AnnotatedString(text)); said = "Copied ${order.size} rows." }
            })
            Pill("Share", onClick = { said = shareCsv(ctx, title, csv()) })
            Pill("Save as file", onClick = { save.launch(fileName(title) + ".csv") })
            Pill("Done", onClick = onClose)
        }
        said?.let { Note(it) }
    }
}

private fun filterExample(cols: List<TableCol>): String =
    cols.drop(1).firstOrNull { it.numeric }?.let { "${it.title} > 20" } ?: "2003"

private fun fileName(title: String): String = "euweather " + title.replace(Regex("[^A-Za-z0-9 _.-]+"), "-").trim().take(60)

/**
 * The CSV out through the system's share sheet, as a FILE (a long table
 * would break a share sent as text: Android carries both through one
 * ~1 MB channel). Written to the app's cache, handed out by its own
 * FileProvider for that one share; nothing else of the app is reachable.
 */
private fun shareCsv(ctx: Context, title: String, csv: String): String? = runCatching {
    val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }
    dir.listFiles()?.forEach { it.delete() }
    val f = File(dir, fileName(title) + ".csv")
    f.writeText(csv)
    val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, title)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    null
}.getOrElse { "Couldn't share: ${it.message}" }

// ── Cells in the person's units: the text as read, the number behind it as shown (so "High > 25" means 25 of THEIR degrees). ──
internal fun com.eumeter.euweather.core.Units.tempCell(c: Float) = TableCell.num(tempOne(c), tempValue(c))
internal fun com.eumeter.euweather.core.Units.tempWholeCell(c: Float) = TableCell.num(temp(c), tempValue(c))
internal fun com.eumeter.euweather.core.Units.diffCell(c: Float, text: String = tempDiff(c)) = TableCell.num(text, if (temp == com.eumeter.euweather.core.TempUnit.F) c * 9f / 5f else c)
internal fun com.eumeter.euweather.core.Units.rainCell(mm: Float) = TableCell.num(rain(mm), rainValue(mm))
internal fun com.eumeter.euweather.core.Units.rainTotalCell(mm: Float) = TableCell.num(rainTotal(mm), rainValue(mm))
internal fun com.eumeter.euweather.core.Units.windCell(kmh: Float) = TableCell.num(if (kmh.isNaN()) "–" else "${windValue(kmh).roundToIntSafe()}", windValue(kmh))
private fun Float.roundToIntSafe(): Int = if (isNaN()) 0 else kotlin.math.round(this).toInt()
