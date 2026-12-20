package com.eumeter.ui.files

import com.eumeter.look.*

import com.eumeter.common.Csv

import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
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
            if (!platform.immersive()) {
                FileHeader(source, kind, platform, savedSize ?: source.size, onBack)
                HorizontalDivider()
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                androidx.compose.runtime.CompositionLocalProvider(LocalOpenInner provides { inner = it }) {
                    val ext = remember(source) { FileKinds.extensionOf(source.name) }
                    // the host's own viewer for this kind, when it has one (FilePlatform.bodyFor)
                    val hostBody = remember(source, kind) { platform.bodyFor?.invoke(source, kind) }
                    when {
                        // AN EMPTY FILE (0 bytes) of a kind that is not text: said plainly, instead of each viewer
                        // failing its own way ("damaged", "can't be opened here yet", a blank page). Text kinds
                        // open as usual: an empty note or list can be written into.
                        source.size == 0L && !kind.isTextLike && kind != FileKind.OTHER ->
                            InfoBody(source, kind, reason = "This file is empty (0 bytes): there is nothing in it to show.")
                        hostBody != null -> hostBody(Modifier.fillMaxSize())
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
        val print = remember(source) { platform.print?.invoke(source) }
        val more = platform.moreFor.takeIf { !inside }
        if (share != null || settings != null || copy != null || print != null || more != null) {
            // The rest behind one quiet overflow: share, a copy of a file from inside another, the host's settings.
            var menu by remember { mutableStateOf(false) }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            Box {
                androidx.compose.material3.IconButton(onClick = { menu = true }) {
                    androidx.compose.material3.Icon(EuIcons.More, contentDescription = "More", tint = tint)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    // "Open with…" in words too: the bar's icon alone is not one everyone knows
                    if (!inside) platform.openWith?.let { open -> com.eumeter.look.EuMenuItem(text = { EuLabel("Open with…") }, onClick = { menu = false; open(source) }) }
                    if (share != null) com.eumeter.look.EuMenuItem(text = { EuLabel("Share") }, onClick = { menu = false; share(source) })
                    // the host's own acts on this kind of file (euview: a picture's Info, Rotate, Delete), in words
                    if (menu) more?.invoke(source, kind)?.forEach { (label, act) ->
                        com.eumeter.look.EuMenuItem(text = { EuLabel(label) }, onClick = { menu = false; act() })
                    }
                    if (print != null) com.eumeter.look.EuMenuItem(text = { EuLabel("Print") }, onClick = { menu = false; print() })
                    if (copy != null) com.eumeter.look.EuMenuItem(text = { EuLabel("Save a copy…") }, onClick = {
                        menu = false
                        scope.launch {
                            val bytes = withContext(Dispatchers.IO) { runCatching { source.read(FileLimits.DOC_BYTES) }.getOrNull() }
                            if (bytes != null) copy(source.name, source.mime ?: "application/octet-stream", bytes)
                            // never silent: the file inside could not be read out (damaged archive, too big)
                            else platform.say?.invoke("Couldn't read ${source.name} to save a copy of it.")
                        }
                    })
                    if (settings != null) com.eumeter.look.EuMenuItem(text = { EuLabel("Settings") }, onClick = { menu = false; settings() })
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
internal class Loaded(
    val text: String?, val truncated: Boolean, val bytes: ByteArray, val failed: Boolean = false,
    /** The encoding [text] was read in: found by [TextEdit.detect], or the person's own choice. */
    val charset: java.nio.charset.Charset = Charsets.UTF_8,
)

@Composable
internal fun rememberLoaded(source: FileSource, limit: Int, charset: java.nio.charset.Charset? = null): Loaded? {
    val state by produceState<Loaded?>(null, source, limit, charset) {
        value = withContext(Dispatchers.IO) {
            val read = runCatching { source.read(limit + 1) }
            val bytes = read.getOrDefault(ByteArray(0))
            val truncated = bytes.size > limit
            val body = if (truncated) bytes.copyOf(limit) else bytes
            // the person's choice of encoding, else the likeliest (TextEdit.detect): never mojibake without a way out
            val cs = charset ?: TextEdit.detect(body, cut = truncated)
            Loaded(decodeText(body, cs), truncated, body, failed = read.isFailure, charset = cs)
        }
    }
    return state
}

/**
 * The text of [bytes] in [charset] (found by [TextEdit.detect] when not
 * given), or null when the bytes are clearly binary (a NUL early on, in an
 * encoding that has none).
 */
internal fun decodeText(bytes: ByteArray, charset: java.nio.charset.Charset = TextEdit.detect(bytes)): String? {
    if (charset != Charsets.UTF_16LE && charset != Charsets.UTF_16BE) {
        val probe = minOf(bytes.size, 8192)
        for (i in 0 until probe) if (bytes[i] == 0.toByte()) return null
    }
    return String(bytes, charset)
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
    // A long log or dump: the first 2 MB, and "Show more" reads on (×4 a time, to 16 MB).
    var limit by remember(source) { androidx.compose.runtime.mutableIntStateOf(FileLimits.TEXT_BYTES) }
    // THE ENCODING: guessed (UTF-8, UTF-16, else Windows-1252), and the person's to change when the guess reads wrong
    var encoding by remember(source) { mutableStateOf<java.nio.charset.Charset?>(null) }
    val loaded = rememberLoaded(source, limit, encoding) ?: return Loading()
    if (loaded.failed) return InfoBody(source, kind, reason = UNREADABLE)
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
    // Monospace: code and data by default; a plain text file can have it too (columns, ASCII art, logs).
    var mono by remember { mutableStateOf(kind != FileKind.TEXT) }
    val find = remember { FindState() }
    val matches = rememberMatches(chunks, find.query)
    val byChunk = remember(matches) { matches.withIndex().groupBy { it.value.chunk } }
    val list = rememberLazyListState()
    val h = rememberScrollState()
    val layouts = remember(chunks) { HashMap<Int, TextLayoutResult>() }
    val lead = with(LocalDensity.current) { 48.dp.roundToPx() }
    val back = LocalFilePlatform.current.backHandler
    if (back != null) back(find.open) { find.close() }
    // the host's keys (desktop): find, and the list under the arrows and Page Up / Down
    OnFileCommand(FileCommands.FIND) { find.open = true }
    FileScrollKeys(list)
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
    val colour = LocalFilePlatform.current.highlight.takeIf { kind != FileKind.TEXT }
    val colourExt = remember(source) { FileKinds.extensionOf(source.name) }
    val darkGround = MaterialTheme.colorScheme.background.let { (it.red + it.green + it.blue) / 3f < 0.5f }
    val style = (if (mono) MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp)
                 else MaterialTheme.typography.bodyLarge).scaled(prefs.textScale)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = wrap, onClick = { wrap = !wrap }, label = { EuLabel("Wrap") })
            FilterChip(selected = mono, onClick = { mono = !mono }, label = { EuLabel("Mono") })
            if (canPretty) FilterChip(selected = pretty, onClick = { pretty = !pretty }, label = { EuLabel("Tidy") })
            ToolIcon(EuIcons.Search, "Find", on = find.open) { if (find.open) find.close() else find.open = true }
            // only where it matters: a file that isn't plain UTF-8 says what it was read as, and offers the others
            if (loaded.charset != Charsets.UTF_8 || encoding != null) {
                var pick by remember { mutableStateOf(false) }
                Box {
                    TextButton(onClick = { pick = true }) { EuLabel("Read as ${TextEdit.charsetLabel(loaded.charset)}") }
                    DropdownMenu(expanded = pick, onDismissRequest = { pick = false }) {
                        TextEdit.CHARSETS.forEach { c ->
                            com.eumeter.look.EuMenuItem(
                                text = { EuLabel(TextEdit.charsetLabel(c), color = if (c == loaded.charset) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Unspecified) },
                                onClick = { pick = false; encoding = c },
                            )
                        }
                    }
                }
            }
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
        if (loaded.truncated) Row(verticalAlignment = Alignment.CenterVertically) {
            TruncatedNote(limit)
            if (limit < MAX_TEXT_SHOWN) TextButton(onClick = { limit = (limit * 4).coerceAtMost(MAX_TEXT_SHOWN) }) { EuLabel("Show more") }
        }
        androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { SelectionContainer {
            LazyColumn(
                Modifier.fillMaxSize().then(if (wrap) Modifier else Modifier.horizontalScroll(h)),
                state = list,
            ) {
                itemsIndexed(chunks) { i, chunk ->
                    val hits = byChunk[i]
                    // code in colour, where the host colours it (FilePlatform.highlight); plain text stays plain
                    val base = if (colour == null) AnnotatedString(chunk)
                        else remember(chunk, colourExt, darkGround) { runCatching { colour(chunk, colourExt, darkGround) }.getOrNull() ?: AnnotatedString(chunk) }
                    val text = if (hits == null) base else remember(base, hits, find.current, hitBg) {
                        val cur = hits.firstOrNull { it.index == find.current }?.value
                        highlightMatches(
                            base,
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

/** The most of a text file "Show more" reads (a String of it is twice this in memory). */
private const val MAX_TEXT_SHOWN = 16 * 1024 * 1024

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
    if (loaded.failed) return InfoBody(source, FileKind.MARKDOWN, reason = UNREADABLE)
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
    // A table's columns line up where the page is wide enough for them: how many of the code face's letters (0.6 of 0.9 of the body's size) go on a line.
    var wide by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    val letter = with(density) { MaterialTheme.typography.bodyLarge.scaled(prefs.textScale).fontSize.toPx() } * 0.9f * 0.6f
    val columns = if (wide == 0) 30 else ((minOf(wide.toFloat(), with(density) { prefs.readingWidth.toPx() }) - with(density) { 40.dp.toPx() }) / letter).toInt()
    val page = remember(raw, render, accent, onSurface, columns) {
        render?.let { r ->
            runCatching {
                MarkdownFences.render(raw, SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 0.9.em), columns) { r(it, accent, onSurface, codeBg) }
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
    OnFileCommand(FileCommands.FIND) { find.open = true }
    FileScrollKeys(page = { viewport }, by = { scroll.scrollBy(it) }, toStart = { scroll.scrollTo(0) }, toEnd = { scroll.scrollTo(scroll.maxValue) })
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
            Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewport = it.height; wide = it.width }.verticalScroll(scroll),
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
    if (loaded.failed) return InfoBody(source, FileKind.TABLE, reason = UNREADABLE)
    val raw = loaded.text ?: return InfoBody(source, FileKind.TABLE)
    val rows = remember(raw) { Csv.parse(raw, Csv.sniffDelimiter(raw, source.name)) }
    if (rows.isEmpty()) return InfoBody(source, FileKind.TABLE, reason = "This table is empty.")
    TableGrid(rows) { if (loaded.truncated) TruncatedNote(FileLimits.TABLE_BYTES) }
}

/**
 * Rows of cells as a table: columns that line up, a tap on a heading sorts
 * by it, "Header row" says whether the first row names the columns. Shared
 * by CSV files and a workbook's sheets. [tools] sits at the end of the
 * strip; [note] under it.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun TableGrid(rows: List<List<String>>, tools: @Composable () -> Unit = {}, note: @Composable () -> Unit = {}) {
    var headerRow by remember(rows) { mutableStateOf(true) }
    var sortCol by remember(rows) { mutableStateOf<Int?>(null) }
    var descending by remember(rows) { mutableStateOf(false) }
    val header = if (headerRow) rows.first() else rows.first().indices.map { "${it + 1}" }
    val body = if (headerRow) rows.drop(1) else rows
    // FILTER: only the rows with the words in some cell (the row's number stays its place in the file).
    var filterOpen by remember(rows) { mutableStateOf(false) }
    var filter by remember(rows) { mutableStateOf("") }
    val numbered = remember(body) { body.withIndex().toList() }
    val sorted = remember(numbered, sortCol, descending) {
        val c = sortCol ?: return@remember numbered
        val order = Csv.sortRows(numbered.map { listOf(it.index.toString()) + it.value }, c + 1, descending)
        order.map { r -> IndexedValue(r[0].toInt(), r.drop(1)) }
    }
    val shown = remember(sorted, filter) {
        val q = filter.trim()
        if (q.isEmpty()) sorted else sorted.filter { r -> r.value.any { it.contains(q, ignoreCase = true) } }
    }
    // Column widths from the longest cell (capped), so columns line up.
    val widths = remember(rows) {
        rows.first().indices.map { c ->
            val longest = rows.take(500).maxOf { r -> r.getOrElse(c) { "" }.lineSequence().maxOfOrNull { it.length } ?: 0 }.coerceIn(3, 40)
            (longest * 8 + 24).dp
        }
    }
    // the row numbers' gutter, wide enough for the last one
    val gutter = (body.size.toString().length * 8 + 20).dp
    val total = widths.fold(gutter) { a, b -> a + b }
    val cellStyle = MaterialTheme.typography.bodyMedium.scaled(LocalFileViewerPrefs.current.textScale)
    // the host's keys (desktop): Find opens the rows' filter; the arrows and Page Up / Down move the rows
    val tableList = rememberLazyListState()
    OnFileCommand(FileCommands.FIND) { filterOpen = true }
    FileScrollKeys(tableList)
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = headerRow, onClick = { headerRow = !headerRow; sortCol = null }, label = { EuLabel("Header row") })
            ToolIcon(EuIcons.Search, "Filter rows", on = filterOpen) { filterOpen = !filterOpen; if (!filterOpen) filter = "" }
            Text(
                (if (filter.isNotBlank()) "${shown.size} of " else "") + counted(body.size, "row") + " · " + counted(header.size, "column"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            tools()
        }
        if (filterOpen) com.eumeter.look.EuOutlinedTextField(
            value = filter, onValueChange = { filter = it }, singleLine = true,
            placeholder = { Text("Rows containing…") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        )
        note()
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            SelectionContainer {
                LazyColumn(Modifier.width(total), state = tableList) {
                    // the column names stay at the top while the rows scroll under them
                    stickyHeader {
                        Row(Modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
                            Spacer(Modifier.width(gutter))
                            header.forEachIndexed { c, h ->
                                // Tap a heading to sort by it; again to reverse; a third time to unsort. The direction
                                // is the family's arrow glyph (FAMILY_UI §12), never an arrow typed into the words.
                                val on = sortCol == c
                                Row(
                                    Modifier.width(widths[c]).clickable(onClickLabel = "Sort by $h") {
                                        when {
                                            sortCol != c -> { sortCol = c; descending = false }
                                            !descending -> descending = true
                                            else -> { sortCol = null; descending = false }
                                        }
                                    }.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        h,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = cellStyle,
                                        color = if (on) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Unspecified,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (on) EuSortArrow(!descending, tint = MaterialTheme.colorScheme.primary, size = 14.dp)
                                }
                            }
                        }
                    }
                    itemsIndexed(shown) { i, numberedRow ->
                        val r = numberedRow.value
                        Row(Modifier.background(if (i % 2 == 1) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surface)) {
                            Text(
                                "${numberedRow.index + 1}", style = cellStyle, color = muted, maxLines = 1,
                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                modifier = Modifier.width(gutter).padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            )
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

// ZoomableImage: ImageView.kt (pinch about the fingers, edges held, double tap where it lands).

// ── V6: PDF — PdfView.kt ───────────────────────────────────────────────────

// ── V9: everything else ─────────────────────────────────────────────────────

/** A file that could not be read is never shown as an empty one. */
private const val UNREADABLE = "Couldn't read this file. It may have moved, or the app it came from may no longer lend it."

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
