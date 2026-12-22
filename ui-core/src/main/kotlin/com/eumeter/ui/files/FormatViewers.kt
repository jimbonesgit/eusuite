package com.eumeter.ui.files

import com.eumeter.look.*

import com.eumeter.common.Csv

import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.eumeter.look.EuShapes
import com.eumeter.ui.files.core.Archives
import com.eumeter.ui.files.formats.ArchiveBytes
import com.eumeter.ui.files.formats.Block
import com.eumeter.ui.files.formats.Card
import com.eumeter.ui.files.formats.Cards
import com.eumeter.ui.files.formats.DocFormat
import com.eumeter.ui.files.formats.DocLegacy
import com.eumeter.ui.files.formats.Docx
import com.eumeter.ui.files.formats.Eml
import com.eumeter.ui.files.formats.Epub
import com.eumeter.ui.files.formats.FormatException
import com.eumeter.ui.files.formats.Formats
import com.eumeter.ui.files.formats.HtmlDoc
import com.eumeter.ui.files.formats.Odf
import com.eumeter.ui.files.formats.Pptx
import com.eumeter.ui.files.formats.RichDoc
import com.eumeter.ui.files.formats.Rtf
import com.eumeter.ui.files.formats.Sheet
import com.eumeter.ui.files.formats.Sniff
import com.eumeter.ui.files.formats.Span
import com.eumeter.ui.files.formats.Xlsx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * THE VIEWERS FOR EVERYTHING THAT ISN'T PLAIN TEXT OR A PICTURE (2026-11-17,
 * Jim: "euview should be built out for more file types, such as doc, and
 * as much else as can be … all editing and viewing is shared in euview"):
 *
 *   V10 web pages (drawn offline with scripts off, or their source) and SVG
 *   V11 documents, decks and books (docx, odt, rtf, doc, pptx, odp, epub)
 *   V12 workbooks (xlsx, ods) — sheets as tabs over the table viewer
 *   V13 saved e-mails            V14 calendar files and contact cards
 *   V15 archives (zip, tar, tar.gz, gz): listed, an entry opened in place
 *   V9  anything else: text when it reads as text, else its kind by its
 *       first bytes, a hex view and the strings inside
 *
 * The parsing is pure and tested (files/formats); this file only draws.
 * Nothing here reaches the network; nothing writes a file except the text
 * editor's own Save and the docx paragraph edit, which proves its result
 * before it is written.
 */

/** A file read whole (or found too large to be). */
internal class Whole(val bytes: ByteArray, val tooLarge: Boolean, val failed: Boolean)

@Composable
internal fun rememberWhole(source: FileSource, limit: Int): Whole? {
    val state by produceState<Whole?>(null, source) {
        value = withContext(Dispatchers.IO) {
            val read = runCatching { source.read(limit + 1) }
            val bytes = read.getOrDefault(ByteArray(0))
            if (bytes.size > limit) Whole(ByteArray(0), tooLarge = true, failed = false) else Whole(bytes, false, read.isFailure)
        }
    }
    return state
}

private fun baseName(name: String): String = name.substringAfterLast('/').let { n -> n.lastIndexOf('.').let { if (it > 0) n.substring(0, it) else n } }

// ── V11 / V12 / V15: files that are containers ──────────────────────────────

private sealed interface Opened {
    class Doc(val doc: RichDoc, val format: DocFormat) : Opened
    class Sheets(val sheets: List<Sheet>) : Opened
    class Archive(val entries: List<Archives.Entry>) : Opened
    class Failed(val reason: String) : Opened
}

private fun open(name: String, mime: String?, kind: FileKind, bytes: ByteArray): Opened = try {
    when (val f = Formats.of(name, mime, bytes)) {
        DocFormat.DOCX -> Opened.Doc(Docx.read(bytes), f)
        DocFormat.ODT -> Opened.Doc(Odf.readText(bytes), f)
        DocFormat.RTF -> Opened.Doc(Rtf.read(bytes), f)
        DocFormat.DOC -> Opened.Doc(DocLegacy.read(bytes), f)
        DocFormat.EPUB -> Opened.Doc(Epub.read(bytes), f)
        DocFormat.PPTX -> Opened.Doc(Pptx.read(bytes), f)
        DocFormat.ODP -> Opened.Doc(Odf.readSlides(bytes), f)
        DocFormat.XLSX -> Opened.Sheets(Xlsx.read(bytes))
        DocFormat.ODS -> Opened.Sheets(Odf.readSheets(bytes))
        DocFormat.XLS -> Opened.Failed("Old Excel workbooks (.xls) can't be opened here yet.")
        DocFormat.PPT -> Opened.Failed("Old PowerPoint decks (.ppt) can't be opened here yet.")
        DocFormat.UNKNOWN ->
            if (ArchiveBytes.kind(name, bytes) != null) Opened.Archive(ArchiveBytes.list(name, bytes))
            else Opened.Failed(when (kind) {
                FileKind.ARCHIVE -> "This kind of archive can't be opened here yet (zip, tar, tar.gz and gz can)."
                FileKind.OTHER -> ""
                else -> "This kind of ${kind.label.lowercase()} can't be opened here yet."
            })
    }
} catch (e: FormatException) {
    Opened.Failed(e.message ?: "This file can't be read.")
} catch (e: OutOfMemoryError) {
    Opened.Failed("This file is too large to open here.")
} catch (e: Exception) {
    Opened.Failed("This file can't be read. It may be damaged.")
}

@Composable
internal fun ContainerBody(source: FileSource, kind: FileKind, onSaved: (Long) -> Unit) {
    val whole = rememberWhole(source, FileLimits.DOC_BYTES) ?: return Loading()
    if (whole.tooLarge) return InfoBody(source, kind, reason = "Too large to open here (over ${humanSize(FileLimits.DOC_BYTES.toLong())}).")
    if (whole.failed) return InfoBody(source, kind, reason = "Couldn't read this file.")
    // a docx edit that was saved becomes what is shown (and what the next edit starts from)
    var bytes by remember(whole) { mutableStateOf(whole.bytes) }
    val opened by produceState<Opened?>(null, bytes) {
        value = withContext(Dispatchers.Default) { open(source.name, source.mime, kind, bytes) }
    }
    when (val o = opened) {
        null -> Loading()
        is Opened.Doc -> RichDocView(o.doc, source, docx = bytes.takeIf { o.format == DocFormat.DOCX }) { bytes = it; onSaved(it.size.toLong()) }
        is Opened.Sheets -> SheetsView(o.sheets, source)
        is Opened.Archive -> ArchiveView(source, bytes, o.entries)
        is Opened.Failed -> HexView(source, bytes, o.reason.ifEmpty { null })
    }
}

// ── the document view ───────────────────────────────────────────────────────

private fun annotate(spans: List<Span>, accent: Color, muted: Color): AnnotatedString {
    val b = AnnotatedString.Builder()
    for (s in spans) {
        val start = b.length
        b.append(s.text)
        val deco = listOfNotNull(TextDecoration.Underline.takeIf { s.underline || s.link != null }, TextDecoration.LineThrough.takeIf { s.strike })
        b.addStyle(SpanStyle(
            fontWeight = if (s.bold) FontWeight.SemiBold else null,
            fontStyle = if (s.italic) FontStyle.Italic else null,
            fontFamily = if (s.code) FontFamily.Monospace else null,
            color = if (s.link != null) accent else Color.Unspecified,
            textDecoration = if (deco.isEmpty()) null else TextDecoration.combine(deco),
        ), start, b.length)
        // where a link leads is part of what the page says: shown (and so copyable), never followed
        val link = s.link
        if (link != null && link != s.text.trim() && (link.startsWith("http") || link.startsWith("mailto:"))) {
            val at = b.length
            b.append(" ($link)")
            b.addStyle(SpanStyle(color = muted, fontSize = 0.85.em), at, b.length)
        }
    }
    return b.toAnnotatedString()
}

@Composable
private fun headingStyle(level: Int): TextStyle = when (level) {
    1 -> MaterialTheme.typography.headlineSmall
    2 -> MaterialTheme.typography.titleLarge
    3 -> MaterialTheme.typography.titleMedium
    4, 5, 6 -> MaterialTheme.typography.titleSmall
    else -> MaterialTheme.typography.bodyLarge
}

/** One block of a document. [hits]: the find's matches inside this block's text (its own offsets), [current] the one in focus. */
@Composable
private fun BlockView(b: Block, hits: List<IntRange> = emptyList(), current: IntRange? = null, dim: Boolean = false) {
    val prefs = LocalFileViewerPrefs.current
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (b) {
        is Block.Para -> {
            val style = headingStyle(b.heading).scaled(prefs.textScale)
            val base = remember(b, accent, muted) { annotate(b.spans, accent, muted) }
            val text = if (hits.isEmpty()) base else highlightMatches(base, hits, current, accent.copy(alpha = 0.22f), accent.copy(alpha = 0.55f))
            val color = if (dim) muted else if (b.quote) muted else MaterialTheme.colorScheme.onSurface
            val bar = MaterialTheme.colorScheme.outline
            Row(Modifier.fillMaxWidth().padding(start = (b.indent * 20).dp, top = if (b.heading > 0) 10.dp else 0.dp, bottom = if (b.heading > 0) 2.dp else 0.dp)
                .then(if (b.quote) Modifier.drawBehind { drawLine(bar, Offset(2.dp.toPx(), 0f), Offset(2.dp.toPx(), size.height), 3.dp.toPx()) }.padding(start = 14.dp) else Modifier)) {
                b.marker?.let { Text(it, style = style, color = muted, modifier = Modifier.widthIn(min = 22.dp).padding(end = 6.dp)) }
                if (b.pre) Box(Modifier.weight(1f).background(MaterialTheme.colorScheme.surfaceVariant, EuShapes.Small).horizontalScroll(rememberScrollState()).padding(10.dp)) {
                    Text(text, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp).scaled(prefs.textScale), fontFamily = FontFamily.Monospace, softWrap = false)
                } else Text(text, style = style, color = color, modifier = Modifier.weight(1f))
            }
        }
        is Block.Table -> MiniTable(b.rows)
        is Block.Image -> {
            val decode = LocalFilePlatform.current.decodeImage
            val bmp by produceState<ImageBitmap?>(null, b) {
                value = b.bytes?.let { bytes -> withContext(Dispatchers.IO) { runCatching { decode(bytes) }.getOrNull() } }
            }
            val img = bmp
            if (img != null) {
                val natural = with(LocalDensity.current) { img.width.toDp() }
                Image(img, contentDescription = b.name, contentScale = ContentScale.Fit,
                    modifier = Modifier.widthIn(max = natural).fillMaxWidth().aspectRatio(img.width.toFloat() / img.height.coerceAtLeast(1)))
            } else Text("[picture: ${b.name}]", style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Block.Rule -> HorizontalDivider(Modifier.padding(vertical = 8.dp))
    }
}

/** A table inside a document: columns that line up, the page scrolls sideways under it when it is wide. */
@Composable
private fun MiniTable(rows: List<List<String>>) {
    if (rows.isEmpty()) return
    val widths = remember(rows) {
        (0 until (rows.maxOfOrNull { it.size } ?: 0)).map { c ->
            val longest = rows.take(200).maxOf { r -> r.getOrElse(c) { "" }.lineSequence().maxOfOrNull { it.length } ?: 0 }.coerceIn(4, 32)
            (longest * 8 + 20).dp
        }
    }
    val style = MaterialTheme.typography.bodyMedium.scaled(LocalFileViewerPrefs.current.textScale)
    val line = MaterialTheme.colorScheme.outline
    Column(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
        rows.forEachIndexed { i, r ->
            Row(Modifier.background(if (i == 0) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                .drawBehind { drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1f) }) {
                widths.forEachIndexed { c, w ->
                    Text(r.getOrElse(c) { "" }, style = style, fontWeight = if (i == 0) FontWeight.SemiBold else null, maxLines = 12, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(w).padding(horizontal = 8.dp, vertical = 6.dp))
                }
            }
        }
    }
}

/** What a block gives the find to search (a table: its cells, so the find can at least scroll to it). */
private fun findText(item: Any): String = when (item) {
    is Block.Para -> item.spans.joinToString("") { s -> s.text + (s.link?.takeIf { it != s.text.trim() && (it.startsWith("http") || it.startsWith("mailto:")) }?.let { " ($it)" } ?: "") }
    else -> ""
}

/**
 * A document, deck or book: its blocks down the page at a reading width,
 * Find, a chooser between a book's parts, "Save a copy" as text or
 * markdown — and, for a .docx the host can write, editing the text of the
 * paragraphs that can take it without loss ([docx] = the file's bytes).
 */
@Composable
private fun RichDocView(doc: RichDoc, source: FileSource, docx: ByteArray?, onDocxSaved: (ByteArray) -> Unit) {
    val platform = LocalFilePlatform.current
    val prefs = LocalFileViewerPrefs.current
    var part by remember(doc) { mutableIntStateOf(0) }
    // the items down the page: a book shows one part at a time; a deck shows every slide under its own heading
    val items by produceState<List<Any>?>(null, doc, part) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                if (doc.paged) doc.sections.getOrNull(part)?.blocks.orEmpty()
                else doc.sections.flatMap { s -> (if (doc.sections.size > 1 && s.title.isNotBlank()) listOf<Any>(s.title) else emptyList()) + s.blocks }
            }.getOrElse { listOf(Block.Para(listOf(Span((it as? FormatException)?.message ?: "This part can't be read.")))) }
        }
    }
    val shown = items ?: return Loading()
    val canEdit = docx != null && platform.save != null && platform.canSave(source) && shown.any { it is Block.Para && it.editKey >= 0 }
    var editing by remember(doc) { mutableStateOf(false) }
    // WHAT WAS TYPED AND NOT SAVED LAST TIME (parked by the host as the editor was left): put back, and said
    var parked by remember(doc) { mutableStateOf<Map<Int, String>?>(null) }
    if (canEdit && docx != null) LaunchedEffect(doc, docx) {
        val drafts = platform.drafts ?: return@LaunchedEffect
        val got = withContext(Dispatchers.IO) { runCatching { drafts.load(source, DRAFT_DOCX)?.let { DocxDraft.read(it) } }.getOrNull() } ?: return@LaunchedEffect
        if (got.first == TextEdit.mark(docx) && got.second.isNotEmpty()) { parked = got.second; editing = true }
        else {
            // the paragraphs are found by their place in the file: in a file that has changed they would land elsewhere
            runCatching { drafts.park(source, DRAFT_DOCX, null) }
            platform.say?.invoke("What you had typed into ${source.name} can't be put back: the file has changed since.")
        }
    }
    if (editing && docx != null) return DocxEditor(shown, source, docx, onDone = { editing = false; parked = null }, onSaved = onDocxSaved, parked = parked)

    val find = remember { FindState() }
    val chunks = remember(shown) { shown.map(::findText) }
    val matches = rememberMatches(chunks, find.query)
    val byItem = remember(matches) { matches.withIndex().groupBy { it.value.chunk } }
    val list = rememberLazyListState()
    platform.backHandler?.invoke(find.open) { find.close() }
    OnFileCommand(FileCommands.FIND) { find.open = true }
    FileScrollKeys(list)
    LaunchedEffect(matches, find.current) { matches.getOrNull(find.current)?.let { m -> if (list.layoutInfo.visibleItemsInfo.none { it.index == m.chunk }) list.animateScrollToItem(m.chunk) } }
    LaunchedEffect(part) { list.scrollToItem(0) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            ToolIcon(EuIcons.Search, "Find", on = find.open) { if (find.open) find.close() else find.open = true }
            // in words: the pencil alone means three things across the viewers
            // asked once a file, not at every redraw: the host looks whether euoffice is installed
            val inOffice by remember(source, platform) { derivedStateOf { platform.editInOffice?.invoke(source) } }
            val toOffice = inOffice
            if (toOffice != null) TextButton(onClick = toOffice) { EuLabel("Edit in euoffice") }
            else if (canEdit) TextButton(onClick = { find.close(); editing = true }) { EuLabel("Edit text") }
            Spacer(Modifier.weight(1f))
            platform.saveCopy?.let { copy ->
                var menu by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()
                fun save(markdown: Boolean) {
                    menu = false
                    scope.launch {
                        val text = withContext(Dispatchers.Default) { runCatching { if (markdown) doc.toMarkdown() else doc.toText() }.getOrNull() }
                            ?: run { platform.say?.invoke("Couldn't turn ${source.name} into ${if (markdown) "markdown" else "text"}: nothing was saved."); return@launch }
                        copy(baseName(source.name) + if (markdown) ".md" else ".txt", if (markdown) "text/markdown" else "text/plain", text.toByteArray(Charsets.UTF_8))
                    }
                }
                Box {
                    TextButton(onClick = { menu = true }) { EuLabel("Save a copy") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        com.eumeter.look.EuMenuItem(text = { EuLabel("As text") }, onClick = { save(false) })
                        com.eumeter.look.EuMenuItem(text = { EuLabel("As markdown") }, onClick = { save(true) })
                    }
                }
            }
        }
        if (doc.paged && doc.sections.size > 1) PartChooser(doc.sections.map { it.title }, part) { part = it }
        if (find.open) FindBar(find, matches.size)
        androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { SelectionContainer {
            LazyColumn(Modifier.fillMaxSize(), state = list, horizontalAlignment = Alignment.CenterHorizontally) {
                doc.title?.takeIf { part == 0 || !doc.paged }?.let { t ->
                    item(key = "title") { Text(t, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.widthIn(max = prefs.readingWidth).fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) }
                }
                itemsIndexed(shown) { i, item ->
                    Box(Modifier.widthIn(max = prefs.readingWidth).fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                        if (item is String) Column {
                            HorizontalDivider(Modifier.padding(top = 10.dp, bottom = 6.dp))
                            Text(item, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        } else {
                            val hits = byItem[i]
                            BlockView(item as Block, hits?.map { it.value.start until it.value.end }.orEmpty(),
                                hits?.firstOrNull { it.index == find.current }?.value?.let { it.start until it.end })
                        }
                    }
                }
                if (doc.notes.isNotEmpty() && (!doc.paged || part == doc.sections.lastIndex)) item(key = "notes") {
                    Text(doc.notes.joinToString(" "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.widthIn(max = prefs.readingWidth).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp))
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        } }
    }
}

/** Between a book's parts: previous, "3 of 12 · title" (a tap lists them all, in the book's order), next. */
@Composable
private fun PartChooser(titles: List<String>, current: Int, onPick: (Int) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(enabled = current > 0, onClick = { onPick(current - 1) }) { Icon(EuIcons.Previous, contentDescription = "Previous part") }
        Box(Modifier.weight(1f)) {
            TextButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                EuLabel("${current + 1} of ${titles.size} · ${titles[current]}")
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                titles.forEachIndexed { i, t ->
                    com.eumeter.look.EuMenuItem(text = { EuLabel(t, color = if (i == current) MaterialTheme.colorScheme.primary else Color.Unspecified) }, onClick = { menu = false; onPick(i) })
                }
            }
        }
        IconButton(enabled = current < titles.lastIndex, onClick = { onPick(current + 1) }) { Icon(EuIcons.Next, contentDescription = "Next part") }
    }
}

/**
 * EDITING A .DOCX: the paragraphs whose text can change without anything
 * else changing are fields; the rest (mixed formatting, links, fields,
 * tables, pictures) are shown as they are, dimmed, and stay exactly as they
 * are in the file. Save builds the new file, proves it (Docx.withEdits),
 * checks the file on disk is still the one that was opened, and only then
 * writes. A failed save keeps everything typed.
 */
@Composable
private fun DocxEditor(items: List<Any>, source: FileSource, original: ByteArray, onDone: () -> Unit, onSaved: (ByteArray) -> Unit, parked: Map<Int, String>? = null) {
    val platform = LocalFilePlatform.current
    val save = platform.save ?: return
    val prefs = LocalFileViewerPrefs.current
    val scope = rememberCoroutineScope()
    val edits = remember { mutableStateMapOf<Int, String>().apply { parked?.let { putAll(it) } } }
    val base = remember(items) { items.filterIsInstance<Block.Para>().filter { it.editKey >= 0 }.associate { it.editKey to it.text } }
    /** What a copy already holds: a saved copy counts as saved. */
    var kept by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    val changedNow = { edits.filter { (k, v) -> base[k] != v } }
    val dirty = changedNow().let { it.isNotEmpty() && it != kept }
    var saving by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf(false) }
    val writable = remember(source) { platform.writable(source) }
    val drafts = platform.drafts
    val dropDraft: () -> Unit = { drafts?.let { d -> runCatching { d.park(source, DRAFT_DOCX, null) } } }
    val leave: () -> Unit = { if (!saving) { if (dirty) asking = true else { dropDraft(); onDone() } } }
    // PARKED AS IT IS TYPED and as the window stops showing (FilePlatform.drafts): never lost to another app or a restart
    if (drafts != null) {
        val park = { runCatching { drafts.park(source, DRAFT_DOCX, changedNow().takeIf { it.isNotEmpty() && it != kept }?.let { DocxDraft.bytes(TextEdit.mark(original), it) }) } }
        LaunchedEffect(Unit) {
            androidx.compose.runtime.snapshotFlow { edits.toMap() }.collectLatest { delay(700); withContext(Dispatchers.IO) { park() } }
        }
        DisposableEffect(Unit) { val off = drafts.onFlush { park() }; onDispose { off() } }
    }
    LaunchedEffect(Unit) {
        if (parked != null) {
            val back = "What you hadn't saved is back. Save to keep it."
            platform.offer?.invoke(back, "Discard") { dropDraft(); edits.clear(); onDone() } ?: platform.say?.invoke(back)
        }
    }
    platform.backHandler?.invoke(true, leave)
    val tell = rememberUpdatedState(platform.onUnsavedChange)
    LaunchedEffect(dirty) { tell.value?.invoke(dirty) }
    DisposableEffect(Unit) { onDispose { tell.value?.invoke(false) } }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(note ?: if (writable) "Text only: formatting, tables and pictures stay as they are." else "Lent to read: your changes save as a copy.", style = MaterialTheme.typography.bodySmall,
                color = if (note != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f).padding(start = 4.dp))
            TextButton(onClick = leave, enabled = !saving) { EuLabel(if (dirty) "Cancel" else "Done") }
            // A FILE LENT TO READ keeps its edits as a new file (the host's save-as): offered from the start, and
            // after any Save that failed. A copy that was written counts as saved.
            val copy = platform.saveCopy
            val copyThen = platform.saveCopyThen
            if ((copy != null || copyThen != null) && dirty && (!writable || note != null) && !saving) TextButton(onClick = {
                val changed = changedNow()
                scope.launch {
                    val out = withContext(Dispatchers.Default) { runCatching { Docx.withEdits(original, changed) }.getOrNull() }
                    val mime = source.mime ?: "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                    if (out == null) note = "Couldn't build the copy."
                    else if (copyThen != null) copyThen(source.name, mime, out) { ok -> if (ok) { kept = changed; note = null; dropDraft() } }
                    else copy?.invoke(source.name, mime, out)
                }
            }) { EuLabel("Save a copy…") }
            if (writable) FilledTonalButton(enabled = dirty && !saving, onClick = {
                val changed = edits.filter { (k, v) -> base[k] != v }
                saving = true; note = null
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching {
                            // never over a file that changed underneath: what is on disk must still be what was opened
                            val now = source.read(original.size + 1)
                            if (!now.contentEquals(original)) throw java.io.IOException("The file changed since it was opened. Close it and open it again before editing.")
                            val out = Docx.withEdits(original, changed)
                            save(source, out)
                            out
                        }
                    }
                    saving = false
                    r.onSuccess { dropDraft(); edits.clear(); onSaved(it); onDone() }
                        .onFailure { note = it.message?.takeIf { m -> m.isNotBlank() } ?: "Couldn't save." }
                }
            }) { EuLabel(if (saving) "Saving…" else "Save") }
        }
        HorizontalDivider()
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            itemsIndexed(items) { _, item ->
                Box(Modifier.widthIn(max = prefs.readingWidth).fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                    if (item is Block.Para && item.editKey >= 0) {
                        val style = headingStyle(item.heading).scaled(prefs.textScale)
                        val first = item.spans.firstOrNull()
                        Row(Modifier.padding(start = (item.indent * 20).dp)) {
                            item.marker?.let { Text(it, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(min = 22.dp).padding(end = 6.dp)) }
                            BasicTextField(
                                value = edits[item.editKey] ?: item.text,
                                onValueChange = { edits[item.editKey] = it },
                                textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (first?.bold == true) FontWeight.SemiBold else style.fontWeight,
                                    fontStyle = if (first?.italic == true) FontStyle.Italic else style.fontStyle),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier.weight(1f).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), EuShapes.Small).padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                    } else if (item is String) Text(item, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    else BlockView(item as Block, dim = true)
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Discard changes?") },
        confirmButton = { TextButton(onClick = { asking = false; dropDraft(); onDone() }) { EuLabel("Discard", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { asking = false }) { EuLabel("Keep editing") } },
    )
}

// ── V12: workbooks ──────────────────────────────────────────────────────────

@Composable
private fun SheetsView(sheets: List<Sheet>, source: FileSource) {
    var at by remember(sheets) { mutableIntStateOf(0) }
    val sheet = sheets[at.coerceIn(0, sheets.lastIndex)]
    val copy = LocalFilePlatform.current.saveCopy
    // a workbook has no editing of euview's own; where the family's editor is at hand it is one press away, as for a document
    val platform = LocalFilePlatform.current
    val inOffice by remember(source, platform) { derivedStateOf { platform.editInOffice?.invoke(source) } }
    Column(Modifier.fillMaxSize()) {
        // the sheets as tabs, in the workbook's own order
        if (sheets.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            sheets.forEachIndexed { i, s -> FilterChip(selected = i == at, onClick = { at = i }, label = { EuLabel(s.name) }) }
        }
        if (sheet.rows.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("This sheet is empty.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // an empty sheet is the one a person most wants to fill: the way to the editor stays
                inOffice?.let { go -> TextButton(onClick = go) { EuLabel("Edit in euoffice") } }
            }
        } else TableGrid(
            sheet.rows,
            tools = {
                inOffice?.let { go -> TextButton(onClick = go) { EuLabel("Edit in euoffice") } }
                if (copy != null) TextButton(onClick = {
                    copy(baseName(source.name) + (if (sheets.size > 1) " - ${sheet.name}" else "") + ".csv", "text/csv", Csv.write(sheet.rows).toByteArray(Charsets.UTF_8))
                }) { EuLabel("Save as CSV") }
            },
            note = {
                Text((if (sheet.truncated) "Showing the first ${counted(sheet.rows.size, "row")}. " else "") + "Formulas show their last calculated value.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
            },
        )
    }
}

// ── V15: archives ───────────────────────────────────────────────────────────

@Composable
private fun ArchiveView(source: FileSource, bytes: ByteArray, entries: List<Archives.Entry>) {
    val platform = LocalFilePlatform.current
    val openInner = LocalOpenInner.current
    val scope = rememberCoroutineScope()
    var dir by remember(entries) { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val here = remember(entries, dir) { Archives.children(entries, dir) }
    platform.backHandler?.invoke(dir.isNotEmpty()) { dir = dir.substringBeforeLast('/', "") }
    val files = entries.count { !it.isDir }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (dir.isNotEmpty()) IconButton(onClick = { dir = dir.substringBeforeLast('/', "") }) { Icon(EuIcons.Back, contentDescription = "Up a folder") }
            androidx.compose.foundation.layout.Box(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp), propagateMinConstraints = true) { SelectionContainer {
                Text(if (dir.isEmpty()) counted(files, "file") + entries.filter { !it.isDir && it.size > 0 }.sumOf { it.size }.takeIf { it > 0 }?.let { " · ${humanSize(it)} unpacked" }.orEmpty()
                     else dir.replace("/", " › "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            } }
        }
        problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxSize()) {
            if (here.isEmpty()) item { Text("Nothing in here.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
            items(here, key = { it.path }) { e ->
                // A TAP OPENS the entry over the listing (read-only, from memory); taking it
                // out is the row's menu: "Save a copy…", where the host can save one.
                fun take(then: (ByteArray) -> Unit) {
                    problem = null
                    busy = e.path
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { ArchiveBytes.read(source.name, bytes, e.path, FileLimits.INNER_BYTES) } }
                        busy = null
                        r.onSuccess(then)
                            .onFailure { problem = (it as? FormatException)?.message ?: "Couldn't open ${e.name}: the archive may be damaged." }
                    }
                }
                val open = { if (e.isDir) { problem = null; dir = e.path } else take { openInner(BytesSource(e.name, it)) } }
                Row(Modifier.fillMaxWidth().clickable(enabled = busy == null, onClick = open)
                    .padding(start = 16.dp, end = if (e.isDir) 16.dp else 4.dp, top = if (e.isDir) 10.dp else 4.dp, bottom = if (e.isDir) 10.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.name + if (e.isDir) "/" else "", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (e.isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        if (!e.isDir) Text(listOfNotNull(FileKinds.of(e.name).label, e.size.takeIf { it >= 0 }?.let { humanSize(it) }).joinToString(" · ") + if (busy == e.path) " · opening…" else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (e.isDir) Icon(EuIcons.Into, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    else Box {
                        var menu by remember(e.path) { mutableStateOf(false) }
                        IconButton(onClick = { menu = true }, enabled = busy == null) { Icon(EuIcons.More, contentDescription = "More", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            com.eumeter.look.EuMenuItem(text = { EuLabel("Open") }, onClick = { menu = false; open() })
                            platform.saveCopy?.let { copy ->
                                com.eumeter.look.EuMenuItem(text = { EuLabel("Save a copy…") }, onClick = { menu = false; take { copy(e.name, "application/octet-stream", it) } })
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

// ── V13: mail ───────────────────────────────────────────────────────────────

@Composable
internal fun MailBody(source: FileSource) {
    val whole = rememberWhole(source, FileLimits.DOC_BYTES) ?: return Loading()
    if (whole.tooLarge || whole.failed) return InfoBody(source, FileKind.MAIL, reason = if (whole.tooLarge) "Too large to open here." else "Couldn't read this file.")
    val mail by produceState<Result<Eml.Mail>?>(null, whole) { value = withContext(Dispatchers.Default) { runCatching { Eml.read(whole.bytes) } } }
    val r = mail ?: return Loading()
    // not a mail after all: it is still text
    val m = r.getOrNull() ?: return TextBody(source, FileKind.TEXT, false) {}
    val openInner = LocalOpenInner.current
    val prefs = LocalFileViewerPrefs.current
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                Column(Modifier.widthIn(max = prefs.readingWidth).fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                    m.subject?.let { Text(it, style = MaterialTheme.typography.titleLarge) }
                    m.headers.filter { it.first != "Subject" }.forEach { (label, value) -> LabelledLine(label, value) }
                    HorizontalDivider(Modifier.padding(top = 10.dp))
                }
            }
            if (m.body.isEmpty()) item { Text("This message has no text.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp)) }
            items(m.body) { b -> Box(Modifier.widthIn(max = prefs.readingWidth).fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp)) { BlockView(b) } }
            if (m.attachments.isNotEmpty()) {
                item {
                    Column(Modifier.widthIn(max = prefs.readingWidth).fillMaxWidth().padding(horizontal = 20.dp)) {
                        HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 8.dp))
                        Text(counted(m.attachments.size, "attachment"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(m.attachments) { a ->
                    Row(Modifier.widthIn(max = prefs.readingWidth).fillMaxWidth().clickable { openInner(BytesSource(a.name, a.bytes, a.mime)) }.padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(FileKinds.of(a.name, a.mime).label + " · " + humanSize(a.bytes.size.toLong()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(EuIcons.Into, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun LabelledLine(label: String, value: String) {
    Row(Modifier.padding(top = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(92.dp).padding(top = 2.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

// ── V14: calendar files and contact cards ───────────────────────────────────

/** "Cards | Source" (and the like): the readable view, or the text underneath — which is where editing lives. */
@Composable
private fun TwoViews(first: String, second: String, source: FileSource, sourceKind: FileKind, startInSource: Boolean, onSaved: (Long) -> Unit, readable: @Composable () -> Unit) {
    var showSource by remember(source) { mutableStateOf(startInSource) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !showSource, onClick = { showSource = false }, label = { EuLabel(first) })
            FilterChip(selected = showSource, onClick = { showSource = true }, label = { EuLabel(second) })
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (showSource) TextBody(source, sourceKind, startInSource, onSaved) else readable()
        }
    }
}

@Composable
internal fun CardsBody(source: FileSource, kind: FileKind, edit: Boolean, onSaved: (Long) -> Unit) {
    TwoViews("Cards", "Source", source, FileKind.TEXT, startInSource = edit, onSaved = onSaved) {
        val loaded = rememberLoaded(source, FileLimits.TEXT_BYTES) ?: return@TwoViews Loading()
        val text = loaded.text ?: return@TwoViews InfoBody(source, kind, reason = "This file isn't text.")
        val cards = remember(text) { runCatching { if (kind == FileKind.CONTACT) Cards.readVcf(text) else Cards.readIcs(text) } }
        val list = cards.getOrNull()
        if (list == null) return@TwoViews InfoBody(source, kind, reason = (cards.exceptionOrNull() as? FormatException)?.message ?: "This file can't be read as cards. See Source.")
        if (list.isEmpty()) return@TwoViews InfoBody(source, kind, reason = if (kind == FileKind.CONTACT) "No contacts in this file." else "No events in this file.")
        val prefs = LocalFileViewerPrefs.current
        SelectionContainer {
            LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (loaded.truncated) item { TruncatedNote(FileLimits.TEXT_BYTES) }
                items(list) { c -> CardView(c, Modifier.widthIn(max = prefs.readingWidth).fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun CardView(c: Card, modifier: Modifier) {
    Column(modifier.background(MaterialTheme.colorScheme.surfaceVariant, EuShapes.Card).padding(14.dp)) {
        Text(c.title, style = MaterialTheme.typography.titleMedium)
        Text(c.kind, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        c.fields.forEach { (label, value) -> LabelledLine(label, value) }
    }
}

// ── V10: web pages and SVG ──────────────────────────────────────────────────

@Composable
internal fun WebBody(source: FileSource, edit: Boolean, onSaved: (Long) -> Unit) {
    TwoViews("Page", "Source", source, FileKind.CODE, startInSource = edit, onSaved = onSaved) {
        val whole = rememberWhole(source, FileLimits.TABLE_BYTES) ?: return@TwoViews Loading()
        if (whole.tooLarge || whole.failed) return@TwoViews InfoBody(source, FileKind.WEB, reason = if (whole.tooLarge) "Too large to show as a page. See Source." else "Couldn't read this file.")
        val html = remember(whole) { HtmlDoc.decode(whole.bytes) }
        val web = LocalFilePlatform.current.web
        if (web != null) Column(Modifier.fillMaxSize()) {
            Text("Shown offline: scripts are off and nothing is loaded from the network.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            web(html, "text/html", Modifier.weight(1f).fillMaxWidth())
        } else {
            val doc = remember(html) { runCatching { HtmlDoc.read(html).let { RichDoc(it.blocks, it.title, listOf("Read as a document: scripts, styles and pictures from the network aren't used.")) } }.getOrNull() }
            if (doc == null) InfoBody(source, FileKind.WEB, reason = "This page can't be read. See Source.") else RichDocView(doc, source, docx = null) {}
        }
    }
}

@Composable
internal fun SvgBody(source: FileSource, edit: Boolean, onSaved: (Long) -> Unit) {
    TwoViews("Picture", "Source", source, FileKind.CODE, startInSource = edit, onSaved = onSaved) {
        val web = LocalFilePlatform.current.web
        if (web == null) return@TwoViews ImageBody(source, FileKind.IMAGE)
        val whole = rememberWhole(source, FileLimits.TABLE_BYTES) ?: return@TwoViews Loading()
        if (whole.tooLarge || whole.failed) return@TwoViews InfoBody(source, FileKind.IMAGE, reason = if (whole.tooLarge) "Too large to draw here. See Source." else "Couldn't read this file.")
        web(remember(whole) { HtmlDoc.decode(whole.bytes) }, "image/svg+xml", Modifier.fillMaxSize())
    }
}

// ── V9: anything else ───────────────────────────────────────────────────────

/** A file whose name says nothing: text when it reads as text; else by its first bytes; else the hex view. */
@Composable
internal fun UnknownBody(source: FileSource, edit: Boolean, onSaved: (Long) -> Unit) {
    val head by produceState<Result<ByteArray>?>(null, source) { value = withContext(Dispatchers.IO) { runCatching { source.read(FileLimits.HEX_BYTES) } } }
    val r = head ?: return Loading()
    val b = r.getOrNull() ?: return InfoBody(source, FileKind.OTHER, reason = "Couldn't read this file.")
    val what = remember(b) {
        when {
            b.isEmpty() -> "empty"
            Sniff.looksLikeText(b) -> "text"
            b.size > 4 && b[0] == '%'.code.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'D'.code.toByte() && b[3] == 'F'.code.toByte() -> "pdf"
            Sniff.guess(b)?.let { it.endsWith(" image") && !it.startsWith("TIFF") && !it.startsWith("HEIF") } == true -> "image"
            ArchiveBytes.kind(source.name, b) != null || com.eumeter.ui.files.formats.Cfb.looksLike(b) -> "container"
            else -> "binary"
        }
    }
    when (what) {
        "empty" -> InfoBody(source, FileKind.OTHER, reason = "This file is empty.")
        "text" -> TextBody(source, FileKind.TEXT, edit, onSaved)
        "pdf" -> PdfBody(source)
        "image" -> ImageBody(source, FileKind.IMAGE)
        "container" -> ContainerBody(source, FileKind.OTHER, onSaved)
        else -> HexView(source, b, null)
    }
}

/**
 * What the file is by its first bytes, its size, why it isn't shown as
 * something better ([reason]), and then the bytes themselves: a hex view of
 * the start of the file, or the readable strings inside it.
 */
@Composable
internal fun HexView(source: FileSource, bytes: ByteArray, reason: String?) {
    val shown = remember(bytes) { if (bytes.size > FileLimits.HEX_BYTES) bytes.copyOf(FileLimits.HEX_BYTES) else bytes }
    val guess = remember(shown) { Sniff.guess(shown) }
    var strings by remember { mutableStateOf(false) }
    val found by produceState<List<String>?>(null, shown, strings) { value = if (strings) withContext(Dispatchers.Default) { Sniff.strings(shown) } else null }
    val open = LocalFilePlatform.current.openWith
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp)
    val total = source.size ?: bytes.size.toLong()
    Column(Modifier.fillMaxSize()) {
        SelectionContainer {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(reason ?: "No viewer for this kind of file.", style = MaterialTheme.typography.bodyMedium)
                Text(listOfNotNull(guess?.let { "Looks like: $it" } ?: "Kind not recognised", humanSize(total),
                    if (total > shown.size) "showing the first ${humanSize(shown.size.toLong())}" else null).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = !strings, onClick = { strings = false }, label = { EuLabel("Hex") })
            FilterChip(selected = strings, onClick = { strings = true }, label = { EuLabel("Strings") })
            if (open != null) TextButton(onClick = { open(source) }) { EuLabel("Open with…") }
        }
        HorizontalDivider()
        androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { SelectionContainer {
            if (!strings) Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                LazyColumn(Modifier.padding(horizontal = 12.dp)) {
                    // rows in blocks of 32, so a selection can run over many lines
                    items((shown.size + 511) / 512) { i ->
                        Text(remember(shown, i) { (0 until 32).mapNotNull { r -> (i * 512 + r * 16).takeIf { it < shown.size }?.let { Sniff.hexRow(shown, it) } }.joinToString("\n") }, style = mono, softWrap = false)
                    }
                }
            } else {
                val l = found
                if (l == null) Loading()
                else LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                    if (l.isEmpty()) item { Text("No readable text in the part shown.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp)) }
                    items(l.chunked(40)) { c -> Text(c.joinToString("\n"), style = mono) }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        } }
    }
}

/** The kind of work the .docx text editor parks under ([DraftKeeper]). */
internal const val DRAFT_DOCX = "docx"

/**
 * A .docx editor's unsaved paragraphs as parked bytes: a mark of the file
 * they were typed into (they are found again by their place in it), then
 * one line a paragraph — its key, a tab, its text with `\`, newline and
 * tab escaped. Pure: tested without a screen.
 */
internal object DocxDraft {
    fun bytes(mark: Long, edits: Map<Int, String>): ByteArray = buildString {
        append("eudocx1\n").append(mark).append('\n')
        for ((k, v) in edits) append(k).append('\t').append(v.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t")).append('\n')
    }.toByteArray(Charsets.UTF_8)

    fun read(bytes: ByteArray): Pair<Long, Map<Int, String>>? {
        val lines = String(bytes, Charsets.UTF_8).split('\n')
        if (lines.size < 2 || lines[0] != "eudocx1") return null
        val mark = lines[1].toLongOrNull() ?: return null
        val out = LinkedHashMap<Int, String>()
        for (line in lines.drop(2)) {
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val key = line.substring(0, tab).toIntOrNull() ?: continue
            val sb = StringBuilder()
            var i = tab + 1
            while (i < line.length) {
                val c = line[i]
                if (c == '\\' && i + 1 < line.length) { sb.append(when (line[i + 1]) { 'n' -> '\n'; 't' -> '\t'; else -> line[i + 1] }); i += 2 }
                else { sb.append(c); i++ }
            }
            out[key] = sb.toString()
        }
        return mark to out
    }
}
