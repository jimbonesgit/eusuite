package com.eumeter.ui.files

import com.eumeter.look.*

import com.eumeter.common.Csv

import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.em
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * THE BASIC VIEWERS (FILES_ROADMAP §3: V2 text/code/data, V3 markdown,
 * V4 images, V5 tables, V9 everything else) — one composable that picks by
 * [FileKinds]. Shared by eumeter on both platforms and by euview. Sleek
 * until asked: a name line, the content, and only the few switches a kind
 * actually needs (wrap, pretty JSON, header row). Everything shown is
 * selectable.
 */
@Composable
fun FileViewer(source: FileSource, modifier: Modifier = Modifier, edit: Boolean = false, onBack: (() -> Unit)? = null) {
    val kind = remember(source) { FileKinds.of(source.name, source.mime) }
    val platform = LocalFilePlatform.current
    // a save changes the file's size: the header says the new one, not what was first read
    var savedSize by remember(source) { mutableStateOf<Long?>(null) }
    // A FILE OPENED FROM INSIDE THIS ONE (an archive's entry, a mail's attachment) lies over it, with its own
    // header and a Back to here; what is under it stays as it was.
    var inner by remember(source) { mutableStateOf<FileSource?>(null) }
    val saved: (Long) -> Unit = { savedSize = it }
    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            FileHeader(source, kind, platform, savedSize ?: source.size, onBack)
            HorizontalDivider()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                androidx.compose.runtime.CompositionLocalProvider(LocalOpenInner provides { inner = it }) {
                    val ext = remember(source) { FileKinds.extensionOf(source.name) }
                    when {
                        // a picture that is text underneath: drawn, or its source
                        ext == "svg" || source.mime?.startsWith("image/svg") == true -> SvgBody(source, edit, saved)
                        kind == FileKind.TEXT || kind == FileKind.CODE || kind == FileKind.JSON -> TextBody(source, kind, edit, saved)
                        kind == FileKind.MARKDOWN -> MarkdownBody(source, edit, saved)
                        kind == FileKind.TABLE -> TableBody(source)
                        kind == FileKind.IMAGE -> ImageBody(source, kind)
                        kind == FileKind.PDF -> PdfBody(source)
                        kind == FileKind.AUDIO || kind == FileKind.VIDEO -> {
                            val media = platform.media
                            if (media != null) media(source, kind == FileKind.VIDEO, Modifier.fillMaxSize())
                            else InfoBody(source, kind)
                        }
                        kind == FileKind.DOCUMENT || kind == FileKind.SLIDES || kind == FileKind.SPREADSHEET || kind == FileKind.ARCHIVE -> ContainerBody(source, kind, saved)
                        kind == FileKind.WEB -> WebBody(source, edit, saved)
                        kind == FileKind.MAIL -> MailBody(source)
                        kind == FileKind.CALENDAR || kind == FileKind.CONTACT -> CardsBody(source, kind, edit, saved)
                        else -> UnknownBody(source, edit, saved)
                    }
                }
            }
        }
        inner?.let { i ->
            androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                platform.backHandler?.invoke(true) { inner = null }
                FileViewer(i, onBack = { inner = null })
            }
        }
    }
}

/** Opens a file that lives inside the one being shown (an archive's entry, a mail's attachment) over it. */
internal val LocalOpenInner = androidx.compose.runtime.staticCompositionLocalOf<(FileSource) -> Unit> { {} }

@Composable
private fun FileHeader(source: FileSource, kind: FileKind, platform: FilePlatform, size: Long?, onBack: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(start = if (onBack != null) 0.dp else 16.dp, end = if (onBack != null) 4.dp else 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) androidx.compose.material3.IconButton(onClick = onBack) {
            androidx.compose.material3.Icon(EuIcons.Back, contentDescription = "Back")
        }
        Column(Modifier.weight(1f)) {
            SelectionContainer {
                Text(source.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(
                listOfNotNull(kind.label, size?.takeIf { it >= 0 }?.let { humanSize(it) }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val tint = MaterialTheme.colorScheme.onSurfaceVariant
        // a file that came out of another (onBack) has no place of its own: "Open with" has nothing to hand over
        val inside = onBack != null && !platform.canSave(source)
        if (!inside) platform.openWith?.let { open ->
            androidx.compose.material3.IconButton(onClick = { open(source) }) {
                androidx.compose.material3.Icon(EuIcons.OpenWith, contentDescription = "Open with…", tint = tint)
            }
        }
        val share = platform.share.takeIf { !inside }
        val settings = platform.onSettings
        val copy = platform.saveCopy.takeIf { inside }
        if (share != null || settings != null || copy != null) {
            // The rest behind one quiet overflow: share, a copy of a file from inside another, the host's settings.
            var menu by remember { mutableStateOf(false) }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            Box {
                androidx.compose.material3.IconButton(onClick = { menu = true }) {
                    androidx.compose.material3.Icon(EuIcons.More, contentDescription = "More", tint = tint)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (share != null) DropdownMenuItem(text = { EuLabel("Share") }, onClick = { menu = false; share(source) })
                    if (copy != null) DropdownMenuItem(text = { EuLabel("Save a copy…") }, onClick = {
                        menu = false
                        scope.launch {
                            val bytes = withContext(Dispatchers.IO) { runCatching { source.read(FileLimits.DOC_BYTES) }.getOrNull() }
                            if (bytes != null) copy(source.name, source.mime ?: "application/octet-stream", bytes)
                        }
                    })
                    if (settings != null) DropdownMenuItem(text = { EuLabel("Settings") }, onClick = { menu = false; settings() })
                }
            }
        }
    }
}

/**
 * A tool on a viewer's strip, as an icon (Find, Edit): the family's 48 dp
 * icon button, in the accent while it is [on].
 */
@Composable
internal fun ToolIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, on: Boolean = false, onClick: () -> Unit) {
    androidx.compose.material3.IconButton(onClick = onClick) {
        androidx.compose.material3.Icon(icon, contentDescription = description,
            tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What a viewer read: the text (or null for binary), whether it stopped short, and whether reading failed. */
internal class Loaded(val text: String?, val truncated: Boolean, val bytes: ByteArray, val failed: Boolean = false)

@Composable
internal fun rememberLoaded(source: FileSource, limit: Int): Loaded? {
    val state by produceState<Loaded?>(null, source) {
        value = withContext(Dispatchers.IO) {
            val read = runCatching { source.read(limit + 1) }
            val bytes = read.getOrDefault(ByteArray(0))
            val truncated = bytes.size > limit
            val body = if (truncated) bytes.copyOf(limit) else bytes
            Loaded(decodeText(body), truncated, body, failed = read.isFailure)
        }
    }
    return state
}

/** UTF-8 text, or null when the bytes are clearly binary (a NUL early on). */
internal fun decodeText(bytes: ByteArray): String? {
    val probe = minOf(bytes.size, 8192)
    for (i in 0 until probe) if (bytes[i] == 0.toByte()) return null
    return String(bytes, Charsets.UTF_8)
}

@Composable
internal fun Loading() = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

@Composable
internal fun TruncatedNote(limit: Int) = Text(
    "Showing the first ${humanSize(limit.toLong())}.",
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
)

// ── V2: text, code, data ────────────────────────────────────────────────────

@Composable
internal fun TextBody(source: FileSource, kind: FileKind, startEditing: Boolean, onSaved: (Long) -> Unit) {
    val loaded = rememberLoaded(source, FileLimits.TEXT_BYTES) ?: return Loading()
    val edit = rememberEditState(source, loaded, startEditing, onSaved)
    val raw = edit.text ?: return InfoBody(source, kind)
    if (edit.editing) return TextEditor(edit, mono = kind != FileKind.TEXT, closeAfterSave = false)
    val prefs = LocalFileViewerPrefs.current
    var wrap by remember { mutableStateOf(kind == FileKind.TEXT || prefs.wrapCode) }
    val canPretty = kind == FileKind.JSON && prettyJson(raw) != null
    var pretty by remember { mutableStateOf(false) }
    val shown = remember(raw, pretty) { if (pretty) prettyJson(raw) ?: raw else raw }
    // Chunks of lines: a LazyColumn keeps a 2 MB file smooth; selection works within a chunk.
    val chunks = remember(shown) { shown.lines().chunked(200).map { it.joinToString("\n") } }
    val mono = kind != FileKind.TEXT
    val find = remember { FindState() }
    val matches = rememberMatches(chunks, find.query)
    val byChunk = remember(matches) { matches.withIndex().groupBy { it.value.chunk } }
    val list = rememberLazyListState()
    val h = rememberScrollState()
    val layouts = remember(chunks) { HashMap<Int, TextLayoutResult>() }
    val lead = with(LocalDensity.current) { 48.dp.roundToPx() }
    val back = LocalFilePlatform.current.backHandler
    if (back != null) back(find.open) { find.close() }
    // Bring the current match into view: its chunk, then its line (a third down), then its column.
    LaunchedEffect(matches, find.current) {
        val m = matches.getOrNull(find.current) ?: return@LaunchedEffect
        if (list.layoutInfo.visibleItemsInfo.none { it.index == m.chunk }) list.scrollToItem(m.chunk)
        withFrameNanos { }
        val lay = layouts[m.chunk] ?: return@LaunchedEffect
        val at = m.start.coerceAtMost(lay.layoutInput.text.length)
        val top = lay.getLineTop(lay.getLineForOffset(at)).toInt()
        val viewport = list.layoutInfo.viewportSize.height
        list.animateScrollToItem(m.chunk, (top - viewport / 3).coerceAtLeast(0))
        if (!wrap) h.animateScrollTo((lay.getHorizontalPosition(at, true).toInt() - lead).coerceAtLeast(0))
    }
    val hitBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
    val currentBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    val style = (if (mono) MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp)
                 else MaterialTheme.typography.bodyLarge).scaled(prefs.textScale)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = wrap, onClick = { wrap = !wrap }, label = { EuLabel("Wrap") })
            if (canPretty) FilterChip(selected = pretty, onClick = { pretty = !pretty }, label = { EuLabel("Tidy") })
            ToolIcon(EuIcons.Search, "Find", on = find.open) { if (find.open) find.close() else find.open = true }
            // Edit puts the caret on the line in the middle of what is being read; a file all in view (or tidied): at its end.
            EditChip(edit) {
                if (pretty || (!list.canScrollBackward && !list.canScrollForward)) null else runCatching {
                    val i = list.firstVisibleItemIndex.coerceIn(0, chunks.lastIndex)
                    val before = chunks.take(i).sumOf { it.length + 1 }
                    val y = list.firstVisibleItemScrollOffset + list.layoutInfo.viewportSize.height / 2f
                    before + (layouts[i]?.let { it.getLineStart(it.getLineForVerticalPosition(y)) } ?: 0)
                }.getOrNull()
            }
        }
        if (find.open) FindBar(find, matches.size)
        if (loaded.truncated) TruncatedNote(FileLimits.TEXT_BYTES)
        androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { SelectionContainer {
            LazyColumn(
                Modifier.fillMaxSize().then(if (wrap) Modifier else Modifier.horizontalScroll(h)),
                state = list,
            ) {
                itemsIndexed(chunks) { i, chunk ->
                    val hits = byChunk[i]
                    val text = if (hits == null) AnnotatedString(chunk) else remember(chunk, hits, find.current, hitBg) {
                        val cur = hits.firstOrNull { it.index == find.current }?.value
                        highlightMatches(
                            AnnotatedString(chunk),
                            hits.map { it.value.start until it.value.end },
                            cur?.let { it.start until it.end },
                            hitBg, currentBg,
                        )
                    }
                    Text(
                        text,
                        softWrap = wrap,
                        fontFamily = if (mono) FontFamily.Monospace else null,
                        style = style,
                        onTextLayout = { layouts[i] = it },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        } }
    }
}

/** The find's matches over [chunks], worked out off the main thread a beat after typing stops. */
@Composable
internal fun rememberMatches(chunks: List<String>, query: String): List<FindMatch> {
    val state by produceState(emptyList<FindMatch>(), chunks, query) {
        if (query.isEmpty()) { value = emptyList(); return@produceState }
        delay(120)
        value = withContext(Dispatchers.Default) { TextFind.inChunks(chunks, query) }
    }
    return state
}

/** Indented JSON, or null when [text] isn't one JSON object/array. */
internal fun prettyJson(text: String): String? = runCatching {
    val t = text.trim()
    if (!t.startsWith("{") && !t.startsWith("[")) return null
    // org.json stops after the first value and ignores the rest, so a
    // JSON-lines file would "tidy" down to its first line. One whole
    // document only: nothing may follow it.
    val tok = org.json.JSONTokener(t)
    val value = tok.nextValue()
    if (tok.nextClean() != 0.toChar()) return null
    when (value) {
        is org.json.JSONObject -> value.toString(2)
        is org.json.JSONArray -> value.toString(2)
        else -> null
    }
}.getOrNull()

// ── V3: markdown ────────────────────────────────────────────────────────────

@Composable
internal fun MarkdownBody(source: FileSource, startEditing: Boolean, onSaved: (Long) -> Unit) {
    val loaded = rememberLoaded(source, FileLimits.TEXT_BYTES) ?: return Loading()
    val edit = rememberEditState(source, loaded, startEditing, onSaved)
    val raw = edit.text ?: return InfoBody(source, FileKind.MARKDOWN)
    // Markdown edits its source, and goes back to the page once saved.
    if (edit.editing) return TextEditor(edit, mono = false, closeAfterSave = true)
    val render = LocalFilePlatform.current.renderMarkdown
    val prefs = LocalFileViewerPrefs.current
    val accent = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    // Fenced code is taken out first (MarkdownFences): the note renderer knows no fences, and shows their lines as text.
    val page = remember(raw, render, accent, onSurface) {
        render?.let { r ->
            runCatching {
                MarkdownFences.render(raw, SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 0.9.em)) { r(it, accent, onSurface, codeBg) }
            }.getOrNull()
        } ?: MarkdownFences.Rendered(AnnotatedString(raw), emptyList())
    }
    val shown = page.text
    val find = remember { FindState() }
    val plain = remember(shown) { listOf(shown.text) }
    val matches = rememberMatches(plain, find.query)
    val hitBg = accent.copy(alpha = 0.22f)
    val currentBg = accent.copy(alpha = 0.55f)
    val text = remember(shown, matches, find.current, hitBg) {
        val cur = matches.getOrNull(find.current)
        highlightMatches(shown, matches.map { it.start until it.end }, cur?.let { it.start until it.end }, hitBg, currentBg)
    }
    val scroll = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var textTop by remember { mutableFloatStateOf(0f) }
    var viewport by remember { mutableStateOf(0) }
    val back = LocalFilePlatform.current.backHandler
    if (back != null) back(find.open) { find.close() }
    LaunchedEffect(matches, find.current) {
        val m = matches.getOrNull(find.current) ?: return@LaunchedEffect
        val lay = layout ?: return@LaunchedEffect
        val top = lay.getLineTop(lay.getLineForOffset(m.start.coerceAtMost(lay.layoutInput.text.length)))
        scroll.animateScrollTo((textTop + top - viewport / 3f).toInt().coerceAtLeast(0))
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ToolIcon(EuIcons.Search, "Find", on = find.open) { if (find.open) find.close() else find.open = true }
            // Edit puts the caret about where the page is being read (the source has no exact match for a rendered line); a page all in view: at its end.
            EditChip(edit) {
                if (scroll.maxValue <= 0) null else {
                    val part = ((scroll.value + viewport / 2f) / (scroll.maxValue + viewport).coerceAtLeast(1)).coerceIn(0f, 1f)
                    val at = (raw.length * part).toInt().coerceIn(0, raw.length)
                    raw.lastIndexOf('\n', (at - 1).coerceAtLeast(0)) + 1
                }
            }
        }
        if (find.open) FindBar(find, matches.size)
        Column(
            Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewport = it.height }.verticalScroll(scroll),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (loaded.truncated) TruncatedNote(FileLimits.TEXT_BYTES)
            SelectionContainer(Modifier.onPlaced { textTop = it.positionInParent().y }) {
                // A reading measure, like the note editor's (the host may set it).
                Text(
                    text,
                    style = MaterialTheme.typography.bodyLarge.scaled(prefs.textScale),
                    onTextLayout = { layout = it },
                    modifier = Modifier.widthIn(max = prefs.readingWidth).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)
                        // each code block's surface, behind its lines and a little past them
                        .drawBehind {
                            val lay = layout ?: return@drawBehind
                            val len = lay.layoutInput.text.length
                            val pad = 8.dp.toPx()
                            for (b in page.blocks) {
                                if (b.isEmpty() || b.last >= len) continue
                                val top = lay.getLineTop(lay.getLineForOffset(b.first)) - pad / 2
                                val bottom = lay.getLineBottom(lay.getLineForOffset(b.last)) + pad / 2
                                drawRoundRect(codeBg, Offset(-pad, top), Size(size.width + 2 * pad, bottom - top), CornerRadius(pad))
                            }
                        },
                )
            }
        }
    }
}

// ── V5: tables ──────────────────────────────────────────────────────────────

@Composable
private fun TableBody(source: FileSource) {
    val loaded = rememberLoaded(source, FileLimits.TABLE_BYTES) ?: return Loading()
    val raw = loaded.text ?: return InfoBody(source, FileKind.TABLE)
    val rows = remember(raw) { Csv.parse(raw, Csv.sniffDelimiter(raw, source.name)) }
    if (rows.isEmpty()) return InfoBody(source, FileKind.TABLE)
    TableGrid(rows) { if (loaded.truncated) TruncatedNote(FileLimits.TABLE_BYTES) }
}

/**
 * Rows of cells as a table: columns that line up, a tap on a heading sorts
 * by it, "Header row" says whether the first row names the columns. Shared
 * by CSV files and a workbook's sheets. [tools] sits at the end of the
 * strip; [note] under it.
 */
@Composable
internal fun TableGrid(rows: List<List<String>>, tools: @Composable () -> Unit = {}, note: @Composable () -> Unit = {}) {
    var headerRow by remember(rows) { mutableStateOf(true) }
    var sortCol by remember(rows) { mutableStateOf<Int?>(null) }
    var descending by remember(rows) { mutableStateOf(false) }
    val header = if (headerRow) rows.first() else rows.first().indices.map { "${it + 1}" }
    val body = if (headerRow) rows.drop(1) else rows
    val shown = remember(body, sortCol, descending) { sortCol?.let { Csv.sortRows(body, it, descending) } ?: body }
    // Column widths from the longest cell (capped), so columns line up.
    val widths = remember(rows) {
        rows.first().indices.map { c ->
            val longest = rows.take(500).maxOf { r -> r.getOrElse(c) { "" }.lineSequence().maxOfOrNull { it.length } ?: 0 }.coerceIn(3, 40)
            (longest * 8 + 24).dp
        }
    }
    val total = widths.fold(0.dp) { a, b -> a + b }
    val cellStyle = MaterialTheme.typography.bodyMedium.scaled(LocalFileViewerPrefs.current.textScale)
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = headerRow, onClick = { headerRow = !headerRow; sortCol = null }, label = { EuLabel("Header row") })
            Text(
                counted(body.size, "row") + " · " + counted(header.size, "column"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            tools()
        }
        note()
        Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            SelectionContainer {
                LazyColumn(Modifier.width(total)) {
                    item {
                        Row(Modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
                            header.forEachIndexed { c, h ->
                                val mark = if (sortCol == c) (if (descending) " ↓" else " ↑") else ""
                                Text(
                                    h + mark,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = cellStyle,
                                    // Tap a heading to sort by it; again to reverse; a third time to unsort.
                                    modifier = Modifier.width(widths[c]).clickable {
                                        when {
                                            sortCol != c -> { sortCol = c; descending = false }
                                            !descending -> descending = true
                                            else -> { sortCol = null; descending = false }
                                        }
                                    }.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                    itemsIndexed(shown) { i, r ->
                        Row(Modifier.background(if (i % 2 == 1) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surface)) {
                            r.forEachIndexed { c, cell ->
                                Text(
                                    cell,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    style = cellStyle,
                                    modifier = Modifier.width(widths.getOrElse(c) { 80.dp }).padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── V4: images ──────────────────────────────────────────────────────────────

@Composable
internal fun ImageBody(source: FileSource, kind: FileKind) {
    val decode = LocalFilePlatform.current.decodeImage
    val image by produceState<Result<ImageBitmap?>?>(null, source) {
        value = withContext(Dispatchers.IO) {
            runCatching { decode(source.read(FileLimits.IMAGE_BYTES)) }
        }
    }
    val r = image ?: return Loading()
    val bmp = r.getOrNull() ?: return InfoBody(source, kind, reason = "This image can't be shown here.")
    ZoomableImage(bmp, source.name)
}

/** An image to look at closely: pinch / drag to zoom and pan, double tap in to 2.5× or back to fit. */
@Composable
internal fun ZoomableImage(bmp: ImageBitmap, description: String, modifier: Modifier = Modifier) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier.fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 8f)
                    offset = if (scale == 1f) Offset.Zero else offset + pan
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bmp,
            contentDescription = description,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale; scaleY = scale
                translationX = offset.x; translationY = offset.y
            },
        )
    }
}

// ── V6: PDF ─────────────────────────────────────────────────────────────────

/**
 * Pages fit the width and render as they scroll in (one at a time, under the
 * document's lock); a page counter sits in the corner; a tap opens that page
 * to zoom into. The renderer is the platform's ([FilePlatform.openPdf]);
 * without one, the info card offers Open with.
 */
@Composable
internal fun PdfBody(source: FileSource) {
    val open = LocalFilePlatform.current.openPdf ?: return InfoBody(source, FileKind.PDF)
    val opened by produceState<Result<PdfDoc?>?>(null, source) {
        val r = withContext(Dispatchers.IO) { runCatching { open(source) } }
        value = r
        awaitDispose { r.getOrNull()?.let { d -> synchronized(d) { runCatching { d.close() } } } }
    }
    val r = opened ?: return Loading()
    val doc = r.getOrNull()?.takeIf { it.pageCount > 0 }
        ?: return InfoBody(source, FileKind.PDF, reason = "This PDF can't be opened here.")
    var zoomPage by remember { mutableStateOf<Int?>(null) }
    val back = LocalFilePlatform.current.backHandler
    if (back != null) back(zoomPage != null) { zoomPage = null }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.coerceIn(1, 2048)
        LazyColumn(
            state = list,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(doc.pageCount) { i ->
                val aspect = remember(doc, i) { synchronized(doc) { runCatching { doc.aspect(i) }.getOrDefault(1.414f) } }
                val page by produceState<ImageBitmap?>(null, doc, i, widthPx) {
                    value = withContext(Dispatchers.IO) { synchronized(doc) { runCatching { doc.render(i, widthPx) }.getOrNull() } }
                }
                Box(
                    Modifier.fillMaxWidth()
                        .aspectRatio(1f / aspect.coerceIn(0.1f, 10f))
                        .background(androidx.compose.ui.graphics.Color.White)
                        .clickable { zoomPage = i },
                ) { page?.let { Image(it, contentDescription = "Page ${i + 1}", modifier = Modifier.fillMaxSize()) } }
            }
        }
        Text(
            "${list.firstVisibleItemIndex + 1} / ${doc.pageCount}",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
        zoomPage?.let { i ->
            // One page, sharper, to zoom into; Done (or Back on the host) puts it away.
            val sharp by produceState<ImageBitmap?>(null, doc, i) {
                value = withContext(Dispatchers.IO) { synchronized(doc) { runCatching { doc.render(i, (widthPx * 2).coerceAtMost(4096)) }.getOrNull() } }
            }
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                sharp?.let { ZoomableImage(it, "Page ${i + 1}") } ?: Loading()
                androidx.compose.material3.FilledTonalIconButton(onClick = { zoomPage = null }, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                    androidx.compose.material3.Icon(EuIcons.Close, contentDescription = "Done")
                }
            }
        }
    }
}

// ── V9: everything else ─────────────────────────────────────────────────────

@Composable
internal fun InfoBody(source: FileSource, kind: FileKind, reason: String? = null) {
    val open = LocalFilePlatform.current.openWith
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(kind.label, style = MaterialTheme.typography.titleMedium)
        SelectionContainer {
            Text(
                reason ?: "No viewer for this kind yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (open != null) FilledTonalButton(onClick = { open(source) }, modifier = Modifier.padding(top = 8.dp)) { EuLabel("Open with…") }
    }
}
