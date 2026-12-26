package com.eumeter.euview

import android.graphics.BitmapFactory
import android.util.Base64
import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuShapes
import com.eumeter.ui.files.FileSource
import com.eumeter.ui.files.FindBar
import com.eumeter.ui.files.FindState
import com.eumeter.ui.files.LocalFilePlatform
import org.json.JSONObject

/**
 * PDF ON PDF.JS (docs/EUVIEW.md, "PDF"): Mozilla's engine draws the pages in
 * a shut WebView (Engines.kt); everything around them is euview's, in the
 * family look — the page count, find (the shared FindBar), contents,
 * thumbnails, night. Text is real text on the page: hold a word and drag to
 * select, and the system's own Copy / Share / Select all appear.
 *
 * The page the person was on is remembered per file ("pdf-page", the same
 * slot the old viewer used), and night is remembered for every PDF.
 *
 * ANNOTATING (Jim, 2026-11-21): pdf.js's own annotation editor — highlight,
 * text, drawing, picture — chosen in a row under the bar, with Undo and Redo;
 * the annotations are written INTO the PDF (pdf.js's saveDocument: the file
 * as it was, the changes appended), by the office editor's rules: Save over
 * the file only with a real write grant, otherwise "Save a copy…" in a place
 * the person picks, and the toast says where it went. Annotations already in
 * the file (Zotero's, Acrobat's) are drawn and kept. Unsaved ones count as
 * unsaved changes: leaving asks first; a theme change or turning the phone
 * never reloads the page.
 *
 * SIGNING (Jim, 2026-12-24; docs/EUVIEW.md "PDFs: one reader for the
 * family", step 1): a fifth tool, Sign. pdf.js's own signature editor places,
 * moves, sizes and writes it; the signature itself comes from euview's
 * dialog in the page (assets/host/sign.mjs: drawn, typed or from a picture),
 * and the ones the person keeps are one plain file of euview's on this phone
 * ([PdfSignatures]). Saved like every annotation: never over the file
 * unasked. A drawn mark, not a cryptographic signature.
 */
@Composable
fun PdfEngineBody(source: FileSource, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val platform = LocalFilePlatform.current
    val scheme = MaterialTheme.colorScheme
    val prefs = remember { ctx.getSharedPreferences("euview_engines", android.content.Context.MODE_PRIVATE) }

    // WHAT WAS ANNOTATED AND NOT SAVED LAST TIME (Drafts.kt): the PDF with those annotations in it, parked as euview
    // was left, is what opens — said, with Discard — and counts as unsaved until it is saved.
    val drafts = platform.drafts
    var restoredFrom by remember(source) { mutableStateOf<FileSource?>(null) }
    var draftChecked by remember(source) { mutableStateOf(drafts == null) }

    var pages by remember(source) { mutableIntStateOf(0) }
    var page by remember(source) { mutableIntStateOf(platform.resume?.load(source, "pdf-page")?.toInt() ?: 1) }
    var outline by remember(source) { mutableStateOf<List<OutlineItem>?>(null) }
    var failed by remember(source) { mutableStateOf<String?>(null) }
    var askPassword by remember(source) { mutableStateOf<Boolean?>(null) }   // null = not asking; true = asked again (wrong)
    var gone by remember(source) { mutableIntStateOf(0) }                  // renderer killed: bumps to rebuild
    var retry by remember(source) { mutableIntStateOf(0) }                 // "Enter the password" after a Cancel: bumps to open again
    var night by remember { mutableStateOf(prefs.getBoolean("pdf-night", false)) }
    var panel by remember(source) { mutableStateOf(Panel.NONE) }
    var findTotal by remember(source) { mutableIntStateOf(0) }
    /** The page sits at its fit (as opened, or after "Fit width"); false once pinched or double-tapped closer. */
    var fitted by remember(source, gone, retry, restoredFrom) { mutableStateOf(true) }
    val find = remember(source) { FindState() }
    val thumbs = remember(source) { mutableStateMapOf<Int, ImageBitmap>() }
    var view by remember { mutableStateOf<WebView?>(null) }
    var ready by remember(source, gone, retry, restoredFrom) { mutableStateOf(false) }
    /** Set while pdf.js's own "current match" is copied into the find bar, so the copy isn't sent back as a step. */
    val syncingFind = remember(source) { java.util.concurrent.atomic.AtomicBoolean(false) }

    // ── annotating ──
    // Save writes over the file only with a write grant; a file lent to read (a mail's attachment) is annotated all
    // the same and kept with "Save a copy", the system's own save-as, in a place the person picks (as office edits are).
    val controls = LocalEuview.current
    val scope = rememberCoroutineScope()
    val canSave = platform.save != null && platform.canSave(source)
    val writable = canSave && (source as? UriSource)?.writable == true
    var annotating by remember(source, gone, retry, restoredFrom) { mutableStateOf(false) }
    var tool by remember(source, gone, retry, restoredFrom) { mutableStateOf("none") }
    var canUndo by remember(source, gone, retry, restoredFrom) { mutableStateOf(false) }
    var canRedo by remember(source, gone, retry, restoredFrom) { mutableStateOf(false) }
    /** Annotations (or filled-in form fields) not yet saved anywhere. */
    /** The draft put back is not saved anywhere but euview's own parking yet. */
    var draftPending by remember(source, gone, retry, restoredFrom) { mutableStateOf(restoredFrom != null) }
    var changed by remember(source, gone, retry, restoredFrom) { mutableStateOf(restoredFrom != null) }
    var saving by remember(source, gone, retry, restoredFrom) { mutableStateOf(false) }
    /** pdf.js itself holds changes not yet written anywhere (a draft put back holds none until something more is drawn). */
    var engineDirty by remember(source, gone, retry, restoredFrom) { mutableStateOf(false) }
    /** The PDF is being handed over to be parked (the window stopped showing): not a save the person asked for. */
    var parking by remember(source, gone, retry, restoredFrom) { mutableStateOf(false) }
    val saved = remember(source) { java.io.ByteArrayOutputStream() }
    val picks = remember(source) { PickedPictures(ctx.applicationContext) }
    // signing: the dialog is up in the page (Back puts it away first); something on the page is selected (Remove)
    val signatures = remember { PdfSignatures.of(ctx.applicationContext) }
    var signing by remember(source, gone, retry, restoredFrom) { mutableStateOf(false) }
    var selected by remember(source, gone, retry, restoredFrom) { mutableStateOf(false) }
    LaunchedEffect(changed) { platform.onUnsavedChange?.invoke(changed) }
    DisposableEffect(source) { onDispose { platform.onUnsavedChange?.invoke(false) } }

    fun call(js: String) { if (ready) view?.evaluateJavascript(js, null) }
    fun toast(text: String) = euviewSay(ctx, text) // the family chip (docs/FAMILY_UI.md §14)

    /** Saved, or thrown away: nothing is offered back next time. */
    fun dropDraft() { drafts?.let { d -> runCatching { d.park(source, "pdf", null) } } }
    if (drafts != null) {
        // (asked again after the engine was rebuilt: what was parked the last time euview was left is then put back)
        LaunchedEffect(source, gone) {
            val bytes = withContext(Dispatchers.IO) { runCatching { drafts.load(source, "pdf") }.getOrNull() }
            // (the same draft already showing: nothing to put back twice)
            if (bytes != null && bytes.isNotEmpty() && restoredFrom?.size != bytes.size.toLong()) {
                restoredFrom = com.eumeter.ui.files.BytesSource(source.name, bytes, "application/pdf")
                val back = "What you hadn't saved is back. Save to keep it."
                platform.offer?.invoke(back, "Discard") { dropDraft(); restoredFrom = null } ?: toast(back)
            }
            draftChecked = true
        }
        // AS THE WINDOW STOPS SHOWING: the PDF with its unsaved annotations is asked of the page and parked
        DisposableEffect(source, gone, retry, restoredFrom) {
            val off = drafts.onFlush {
                if (engineDirty && changed && !saving && !parking && ready) { parking = true; call("euHost.save('park')") }
            }
            onDispose { off() }
        }
    }

    // a picture for the picture tool: the system's own picker (no permission), handed to the page at /pick/…
    val pickPicture = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        call("euHost.picked(${if (uri == null) "null" else Engines.js("/pick/" + picks.offer(uri))})")
    }

    /** Not kept after all (a refused write, a cancelled copy): the annotations count as unsaved again. */
    fun notKept() { changed = true; call("euHost.modifiedAgain()") }

    /** The PDF with its annotations, from the page: over the file itself, or as a copy where the person picks. */
    fun keep(bytes: ByteArray, asCopy: Boolean) {
        if (asCopy) {
            val copy = controls?.saveCopy
            if (copy != null) copy(source.name, "application/pdf", bytes) { ok -> saving = false; if (ok) { changed = false; engineDirty = false; draftPending = false; dropDraft() } else notKept() }
            else { saving = false; platform.saveCopy?.invoke(source.name, "application/pdf", bytes) ?: notKept() }
            return
        }
        scope.launch {
            val at = page; val of = pages
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    platform.save?.invoke(source, bytes) ?: throw java.io.IOException("Couldn't save.")
                    // the file is a new size now: its page is remembered under the new one too
                    (source as? UriSource)?.let { u ->
                        val again = UriSource(ctx, u.uri, u.mime)
                        runCatching {
                            platform.resume?.save(again, "pdf-page", at.takeIf { it > 1 }?.toLong())
                            platform.resume?.save(again, "pdf-pages", of.toLong().takeIf { it > 0 })
                        }
                    }
                }
            }
            saving = false
            r.onSuccess {
                changed = false; engineDirty = false; draftPending = false
                dropDraft()
                toast("Saved: the annotations are in ${source.name} itself, where it came from.")
            }.onFailure { e -> notKept(); toast(e.message ?: "Couldn't save.") }
        }
    }

    fun save(asCopy: Boolean) {
        if (saving || parking || !ready) return
        saving = true
        saved.reset()
        call("euHost.save(${Engines.js(if (asCopy) "copy" else "file")})")
    }

    fun pickTool(name: String) {
        val next = if (tool == name) "none" else name     // the chosen tool again puts it down: scroll and read
        call("euHost.tool(${Engines.js(next)})")
        tool = next
        when (next) {
            "highlight", "text", "draw" -> {
                call("euHost.colour(${Engines.js(AnnotateColours.chosen(prefs, next))})")
                if (next == "draw") call("euHost.thickness(${AnnotateColours.thickness(prefs)})")
            }
            "picture" -> call("euHost.addPicture()")
            "sign" -> call("euHost.addSignature()")
        }
    }

    // the engine's messages
    val bridge = remember(source, gone, retry, restoredFrom) {
        EngineBridge { type, d ->
            when (type) {
                "ready" -> ready = true
                "loaded" -> {
                    pages = d.optInt("pages"); failed = null; askPassword = null
                    // with the page reached, the start screen's Recent row says "p. 42 of 310"
                    platform.resume?.save(source, "pdf-pages", pages.toLong().takeIf { it > 0 })
                }
                "scale" -> fitted = !d.isNull("preset")
                "page" -> {
                    page = d.optInt("page", 1)
                    // the last page read is remembered; back at the first, nothing is
                    platform.resume?.save(source, "pdf-page", page.takeIf { it > 1 }?.toLong())
                }
                "outline" -> outline = OutlineItem.list(d)
                "find" -> {
                    findTotal = d.optInt("total")
                    val cur = d.optInt("current")
                    if (cur > 0 && find.current != cur - 1) { syncingFind.set(true); find.current = cur - 1 }
                }
                "thumb" -> decodeDataUrl(d.optString("data"))?.let { thumbs[d.optInt("page")] = it }
                "password" -> askPassword = d.optBoolean("again")
                "link" -> openLinkElsewhere(ctx, d.optString("url"))
                "tools" -> { tool = d.optString("tool", "none"); canUndo = d.optBoolean("undo"); canRedo = d.optBoolean("redo"); selected = d.optBoolean("selected") }
                // the kept signatures' file, asked for by the page and handed back whole (PdfSignatures)
                "sigLoad" -> scope.launch {
                    val text = withContext(Dispatchers.IO) { signatures.read() }
                    call("euHost.signatures(${text?.let { Engines.js(it) } ?: "null"})")
                }
                "sigStore" -> d.optString("text").let { text ->
                    scope.launch { if (!withContext(Dispatchers.IO) { signatures.write(text) }) toast("The signature couldn't be kept on this phone. It is on the page all the same.") }
                }
                "signing" -> signing = d.optBoolean("on")
                "sigSaid" -> toast(d.optString("text"))
                // (while saving, pdf.js marks itself clean before euview has written anything: euview decides then)
                "modified" -> if (!saving && !parking) {
                    engineDirty = d.optBoolean("on")
                    // (a draft put back stays unsaved whatever pdf.js thinks of its own, still untouched, copy)
                    changed = engineDirty || draftPending
                }
                "pickImage" -> if (runCatching { pickPicture.launch("image/*") }.isFailure) call("euHost.picked(null)")
                "pickFailed" -> toast("That picture can't go into a PDF here: PNG, JPEG, WebP and GIF can.")
                "saveStart" -> saved.reset()
                "saveChunk" -> runCatching { saved.write(Base64.decode(d.optString("data"), Base64.DEFAULT)) }
                "saveEnd" -> if (d.optString("tag") == "park") {
                    // parked, not saved: the annotations still count as unsaved, here and in the page
                    val bytes = saved.toByteArray(); saved.reset()
                    parking = false
                    call("euHost.modifiedAgain()")
                    if (bytes.size.toLong() == d.optLong("size", -1) && drafts != null) Thread { runCatching { drafts.park(source, "pdf", bytes) } }.start()
                } else {
                    val bytes = saved.toByteArray(); saved.reset()
                    if (bytes.size.toLong() != d.optLong("size", -1)) { saving = false; notKept(); toast("Couldn't save: the PDF came back incomplete. Nothing was written.") }
                    else keep(bytes, asCopy = d.optString("tag") == "copy")
                }
                "saveFailed" -> if (d.optString("tag") == "park") { parking = false; saved.reset(); call("euHost.modifiedAgain()") }
                    else { saving = false; saved.reset(); notKept(); toast("Couldn't save the annotations (${d.optString("message")}). Nothing was written.") }
                "error" -> if (pages == 0) failed = pdfProblem(d.optString("kind"), d.optString("message"), source.size)
            }
        }
    }

    // find: the shared bar's query and steps, sent to pdf.js (which counts and marks every match)
    LaunchedEffect(source, find) {
        var last = ""
        snapshotFlow { find.open to find.query }.collect { (open, q) ->
            if (!open) { if (last.isNotEmpty()) call("euHost.findClose()"); last = ""; findTotal = 0; return@collect }
            if (q != last) { last = q; findTotal = 0; if (q.isNotEmpty()) call("euHost.find(${Engines.js(q)}, false, false)") }
        }
    }
    LaunchedEffect(source, find) {
        var prev = find.current
        snapshotFlow { find.current }.collect { cur ->
            if (syncingFind.getAndSet(false)) { prev = cur; return@collect }
            if (find.query.isNotEmpty() && findTotal > 0 && cur != prev) {
                // the bar stepped one way or the other: forward is the next index round, anything else is back
                val back = cur != (prev + 1) % findTotal
                call("euHost.find(${Engines.js(find.query)}, true, $back)")
            }
            prev = cur
        }
    }
    LaunchedEffect(night, ready) { call("euHost.night($night)") }
    // the family's ground, ink and accent followed live (the phone turning dark at dusk, or Settings › Theme)
    val ground0 = scheme.background; val ink0 = scheme.onSurface; val accent0 = scheme.primary
    LaunchedEffect(ground0, ink0, accent0, ready) {
        view?.setBackgroundColor(ground0.toArgb())
        call("euHost.colours(${Engines.js(Engines.css(ground0))}, ${Engines.js(Engines.css(ink0))}, ${Engines.js(Engines.css(accent0))})")
    }
    platform.backHandler?.invoke(panel != Panel.NONE) { panel = Panel.NONE }
    platform.backHandler?.invoke(find.open && panel == Panel.NONE) { find.close() }
    // Back puts the tools down first (the annotations stay, unsaved, and leaving then asks)
    platform.backHandler?.invoke(annotating && panel == Panel.NONE && !find.open) { call("euHost.tool('none')"); tool = "none"; annotating = false }
    // (asked before the one above: Back with the signature dialog up only puts the dialog away)
    platform.backHandler?.invoke(signing) { call("euHost.signCancel()") }

    Column(modifier.fillMaxSize()) {
        // ── the bar: where you are, and the page's tools ──
        // Nothing is squeezed out on a narrow phone with big type (U71): the page count and "Fit width" give way
        // (they scroll), Find / Annotate / ⋮ always show, and Save has a row of its own. Every tool is also in the
        // ⋮ IN WORDS (U74): "Go to page…" is not only a tap on the count, and the pencil here is "Annotate".
        var goTo by remember { mutableStateOf(false) }
        val toggleAnnotate: () -> Unit = {
            if (annotating) { call("euHost.tool('none')"); tool = "none"; annotating = false }
            else { annotating = true; find.close(); panel = Panel.NONE }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { if (pages > 0) goTo = true }, enabled = pages > 0) {
                    EuLabel(if (pages > 0) "$page / $pages" else "…", color = scheme.onSurfaceVariant)
                }
                // after a pinch (or a double-tap closer): one tap back to the page's width (a double-tap does the same)
                if (!fitted && pages > 0) TextButton(onClick = { call("euHost.zoom('page-width')") }) { EuLabel("Fit width") }
            }
            if (!annotating) EuIconAction(EuIcons.Search, "Find in this PDF", onClick = { find.open = !find.open; panel = Panel.NONE }, enabled = pages > 0)
            EuIconAction(EuIcons.Edit, if (annotating) "Stop annotating" else "Annotate", onClick = toggleAnnotate,
                enabled = pages > 0 && !saving, tint = if (annotating) scheme.primary else Color.Unspecified)
            var menu by remember { mutableStateOf(false) }
            Box {
                EuIconAction(EuIcons.More, "More", onClick = { menu = true })
                androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    @Composable fun entry(label: String, enabled: Boolean = true, act: () -> Unit) =
                        androidx.compose.material3.DropdownMenuItem(text = { EuLabel(label) }, enabled = enabled, onClick = { menu = false; act() })
                    entry("Go to page…", pages > 0) { goTo = true }
                    entry("Find in this PDF", pages > 0) { if (annotating) toggleAnnotate(); find.open = true; panel = Panel.NONE }
                    entry("Contents", !outline.isNullOrEmpty()) { panel = if (panel == Panel.OUTLINE) Panel.NONE else Panel.OUTLINE }
                    entry("Pages", pages > 0) { panel = if (panel == Panel.PAGES) Panel.NONE else Panel.PAGES }
                    entry(if (night) "Night pages: on" else "Night pages: off") { night = !night; prefs.edit().putBoolean("pdf-night", night).apply() }
                    entry("Fit width", pages > 0) { call("euHost.zoom('page-width')") }
                    entry(if (annotating) "Stop annotating" else "Annotate (highlight, write, draw, sign)", pages > 0 && !saving) { toggleAnnotate() }
                }
            }
        }
        if (goTo) GoToPageDialog(pages, page, onDismiss = { goTo = false }) { n -> goTo = false; call("euHost.goTo($n)") }
        // SAVE HAS ITS OWN ROW: from the moment annotating starts, so the first stroke
        // never pushes the page down under the finger; otherwise only with something to save
        if (changed || annotating) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (!changed) "Nothing to save yet" else if (draftPending && !engineDirty) "Put back, not saved yet" else "Annotations not saved", Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = { save(asCopy = true) }, enabled = changed && !saving && !parking) { EuLabel("Save a copy…") }
            if (writable) FilledTonalButton(onClick = { save(asCopy = false) }, enabled = changed && !saving && !parking) { EuLabel(if (saving) "Saving…" else "Save") }
        }
        if (annotating) AnnotateBar(
            tool = tool, canUndo = canUndo, canRedo = canRedo, selected = selected, enabled = !saving, prefs = prefs,
            onTool = { pickTool(it) }, onRemove = { call("euHost.remove()") },
            onUndo = { call("euHost.undo()") }, onRedo = { call("euHost.redo()") },
            onColour = { c -> call("euHost.colour(${Engines.js(c)})") },
            onThickness = { w -> call("euHost.thickness($w)") },
        )
        // said while annotating, before anything is kept: where the annotations will go
        if (annotating && !writable) Text(
            "This file was lent to euview to read: your annotations are kept with Save a copy, in a place you choose.",
            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        )
        if (find.open) FindBar(find, findTotal)
        HorizontalDivider()

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (!draftChecked) CircularProgressIndicator(Modifier.align(Alignment.Center))
            else if (failed == null) {
                val ground = scheme.background
                val startPage = remember(source, gone, retry, restoredFrom) { page }
                // the file itself, or the draft put back in its place (the same PDF with the unsaved annotations in it)
                val shownDoc = restoredFrom ?: source
                androidx.compose.runtime.key(source, gone, retry, restoredFrom) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { c ->
                            Engines.webView(c, shownDoc, "application/pdf", ground, bridge, onGone = {
                                view = null; ready = false
                                // never silent: annotations the engine held are gone with it (what was parked the last
                                // time euview was left comes back when the page is rebuilt)
                                if (engineDirty) toast("The page engine stopped, and the annotations made since euview was last left were lost with it.")
                                if (gone >= 2) failed = "The page engine stopped: this PDF may be too big for the phone's memory." else gone++
                            }, extra = mapOf("/pick/" to picks)).also { wv ->
                                view = wv
                                val q = "doc=" + android.net.Uri.encode(Engines.docUrl(wv)) + "&page=$startPage&night=${if (night) 1 else 0}" +
                                    "&ground=" + android.net.Uri.encode(Engines.css(ground)) + "&ink=" + android.net.Uri.encode(Engines.css(scheme.onSurface)) +
                                    "&accent=" + android.net.Uri.encode(Engines.css(scheme.primary))
                                wv.loadUrl("${Engines.ORIGIN}/assets/host/pdf.html?$q")
                            }
                        },
                        onRelease = { wv -> if (view === wv) view = null; wv.stopLoading(); wv.destroy() },
                    )
                }
                if (pages == 0 && askPassword == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
            } else Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(failed ?: "", color = scheme.onSurfaceVariant)
                // a Cancel on the password is not the end: the way back to it is here
                if (failed == LOCKED) FilledTonalButton(onClick = { failed = null; pages = 0; retry++ }) { EuLabel("Enter the password") }
                platform.openWith?.let { ow -> if (failed == LOCKED) TextButton(onClick = { ow(source) }) { EuLabel("Open with…") } else FilledTonalButton(onClick = { ow(source) }) { EuLabel("Open with…") } }
            }

            // ── the panels lie over the page ──
            when (panel) {
                Panel.OUTLINE -> Surface(Modifier.fillMaxSize(), color = scheme.background) {
                    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                        items(outline.orEmpty()) { item ->
                            Row(
                                Modifier.fillMaxWidth().clickable(enabled = item.page != null) { item.page?.let { call("euHost.goTo($it)") }; panel = Panel.NONE }
                                    .padding(start = (16 + 16 * item.depth.coerceAtMost(6)).dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(item.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    color = if (item.page == null) scheme.onSurfaceVariant else scheme.onSurface)
                                item.page?.let { Text("$it", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp)) }
                            }
                        }
                    }
                }
                Panel.PAGES -> Surface(Modifier.fillMaxSize(), color = scheme.background) {
                    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = (page - 1).coerceAtLeast(0))
                    LazyVerticalGrid(GridCells.Adaptive(104.dp), state = grid, contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items((1..pages).toList(), key = { it }) { n ->
                            LaunchedEffect(n) { if (thumbs[n] == null) call("euHost.thumb($n, 200)") }
                            val here = n == page
                            Column(
                                Modifier.clickable { call("euHost.goTo($n)"); panel = Panel.NONE },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                val img = thumbs[n]
                                val shape = EuShapes.Badge
                                val frame = Modifier.fillMaxWidth().border(BorderStroke(if (here) 2.dp else 1.dp, if (here) scheme.primary else scheme.outline), shape)
                                if (img != null) Image(img, "Page $n", frame.aspectRatio(img.width.toFloat() / img.height.coerceAtLeast(1)), contentScale = ContentScale.Fit)
                                else Box(frame.aspectRatio(0.707f).background(scheme.surfaceVariant, shape))
                                Text("$n", style = MaterialTheme.typography.labelMedium, color = if (here) scheme.primary else scheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                }
                Panel.NONE -> {}
            }
        }
    }

    askPassword?.let { again ->
        PasswordDialog(again, onCancel = { askPassword = null; failed = LOCKED }) { pw ->
            askPassword = null
            call("euHost.password(${Engines.js(pw)})")
        }
    }
    DisposableEffect(source) { onDispose { thumbs.clear() } }
}

private enum class Panel { NONE, OUTLINE, PAGES }

/**
 * The pictures the person picked for the picture tool, each at its own address (`/pick/<token>`) that only the
 * page can ask for, answered from the picker's grant: no file access for the page, no permission for euview.
 */
private class PickedPictures(private val ctx: android.content.Context) : androidx.webkit.WebViewAssetLoader.PathHandler {
    private val offered = java.util.concurrent.ConcurrentHashMap<String, android.net.Uri>()
    fun offer(uri: android.net.Uri): String = java.util.UUID.randomUUID().toString().also { offered[it] = uri }
    override fun handle(path: String): android.webkit.WebResourceResponse? {
        val uri = offered.remove(path) ?: return null
        val mime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull() ?: "application/octet-stream"
        val stream = runCatching { ctx.contentResolver.openInputStream(uri) }.getOrNull() ?: return null
        return android.webkit.WebResourceResponse(mime, null, 200, "OK", mapOf("Cache-Control" to "no-store"), stream)
    }
}

/** The colours offered for each tool (content colours, not the family's chrome), and the drawing's thickness. */
internal object AnnotateColours {
    /** pdf.js's own five highlight colours. */
    val highlight = listOf("#FFFF98" to "Yellow", "#53FFBC" to "Green", "#80EBFF" to "Blue", "#FFCBE6" to "Pink", "#FF4F5F" to "Red")
    /** Ink for words and drawings. */
    val ink = listOf("#000000" to "Black", "#D7301F" to "Red", "#1E5FD0" to "Blue", "#1A8A47" to "Green", "#D4860A" to "Amber")
    val thicknesses = listOf(2 to "Thin", 5 to "Medium", 10 to "Thick")
    fun options(tool: String) = if (tool == "highlight") highlight else ink
    fun chosen(prefs: android.content.SharedPreferences, tool: String): String =
        prefs.getString("pdf-colour-$tool", null)?.takeIf { c -> options(tool).any { it.first == c } } ?: options(tool).first().first
    fun choose(prefs: android.content.SharedPreferences, tool: String, colour: String) = prefs.edit().putString("pdf-colour-$tool", colour).apply()
    fun thickness(prefs: android.content.SharedPreferences): Int =
        prefs.getInt("pdf-thickness", 2).takeIf { w -> thicknesses.any { it.first == w } } ?: 2
}

/**
 * The annotating row: the tools (the chosen one again puts it down), Remove for what is selected on the page, Undo,
 * Redo, and for the tool in hand its colours (and a drawing's thickness), remembered per tool. On a narrow phone the
 * tools scroll; Remove, Undo and Redo always show.
 */
@Composable
private fun AnnotateBar(
    tool: String, canUndo: Boolean, canRedo: Boolean, selected: Boolean, enabled: Boolean, prefs: android.content.SharedPreferences,
    onTool: (String) -> Unit, onRemove: () -> Unit, onUndo: () -> Unit, onRedo: () -> Unit, onColour: (String) -> Unit, onThickness: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                listOf(
                    Triple("highlight", EngineGlyphs.Highlight, "Highlight"),
                    Triple("text", EngineGlyphs.TextBox, "Text"),
                    Triple("draw", EngineGlyphs.Draw, "Draw"),
                    Triple("picture", EngineGlyphs.Picture, "Picture"),
                    Triple("sign", EngineGlyphs.Sign, "Sign"),
                ).forEach { (name, icon, label) ->
                    EuIconAction(icon, if (tool == name) "$label (tap again to scroll and read)" else label, onClick = { onTool(name) },
                        enabled = enabled, tint = if (tool == name) scheme.primary else Color.Unspecified)
                }
            }
            // what is selected on the page (a signature, a picture, a text box, a drawing) taken off; Undo brings it back
            EuIconAction(EuIcons.Delete, "Remove what is selected", onClick = onRemove, enabled = enabled && selected)
            EuIconAction(EngineGlyphs.Undo, "Undo", onClick = onUndo, enabled = enabled && canUndo)
            EuIconAction(EngineGlyphs.Redo, "Redo", onClick = onRedo, enabled = enabled && canRedo)
        }
        if (tool == "highlight" || tool == "text" || tool == "draw") {
            var colour by remember(tool) { mutableStateOf(AnnotateColours.chosen(prefs, tool)) }
            var thick by remember { mutableIntStateOf(AnnotateColours.thickness(prefs)) }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                AnnotateColours.options(tool).forEach { (hex, name) ->
                    val here = hex == colour
                    Box(
                        Modifier.size(32.dp)
                            .border(if (here) 2.dp else 1.dp, if (here) scheme.onSurface else scheme.outline, androidx.compose.foundation.shape.CircleShape)
                            .padding(4.dp)
                            .background(Color(android.graphics.Color.parseColor(hex)), androidx.compose.foundation.shape.CircleShape)
                            .clickable(enabled = enabled) { colour = hex; AnnotateColours.choose(prefs, tool, hex); onColour(hex) }
                            .semantics { contentDescription = name + if (here) ", chosen" else "" },
                    )
                }
                if (tool == "draw") {
                    Spacer(Modifier.width(6.dp))
                    AnnotateColours.thicknesses.forEach { (w, name) ->
                        val here = w == thick
                        Box(
                            Modifier.size(32.dp)
                                .border(if (here) 2.dp else 0.dp, if (here) scheme.onSurface else Color.Transparent, androidx.compose.foundation.shape.CircleShape)
                                .clickable(enabled = enabled) { thick = w; prefs.edit().putInt("pdf-thickness", w).apply(); onThickness(w) }
                                .semantics { contentDescription = "$name line" + if (here) ", chosen" else "" },
                            contentAlignment = Alignment.Center,
                        ) { Box(Modifier.size((4 + w * 1.4f).dp).background(scheme.onSurface, androidx.compose.foundation.shape.CircleShape)) }
                    }
                }
            }
        }
    }
}

private const val LOCKED = "This PDF is locked with a password."

/**
 * What pdf.js said, in words a person can act on: an empty file, a damaged one, one euview may no longer
 * read (its grant taken back, or moved: the page got a 404). pdf.js's own words follow in brackets where
 * they add anything.
 */
internal fun pdfProblem(kind: String, message: String, size: Long?): String = when {
    size == 0L || message.contains("size is zero") -> "This file is empty (0 bytes): there is no PDF in it."
    kind == "ResponseException" || kind == "MissingPDFException" ->
        "euview can no longer read this file: it was moved or deleted, or the app it came from took its permission back."
    kind == "InvalidPDFException" -> "This PDF is damaged, or isn't a PDF" + (message.takeIf { it.isNotBlank() }?.let { " ($it)." } ?: ".")
    message.isBlank() -> "This PDF can't be read."
    else -> "This PDF can't be read ($message)."
}

/** One line of a document's contents: its words, the page it leads to (null: nowhere), how deep it sits. */
data class OutlineItem(val title: String, val page: Int?, val depth: Int) {
    companion object {
        fun list(d: JSONObject): List<OutlineItem> {
            val a = d.optJSONArray("items") ?: return emptyList()
            return (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                OutlineItem(o.optString("title"), if (o.isNull("page")) null else o.optInt("page"), o.optInt("depth"))
            }
        }
    }
}

private fun decodeDataUrl(data: String): ImageBitmap? = runCatching {
    val bytes = Base64.decode(data.substringAfter(','), Base64.DEFAULT)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
}.getOrNull()

@Composable
private fun GoToPageDialog(pages: Int, current: Int, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    // ready to type: the field focused with the current page selected, the keyboard's Go goes
    var text by remember { mutableStateOf(TextFieldValue("$current", TextRange(0, "$current".length))) }
    val n = text.text.toIntOrNull()?.takeIf { it in 1..pages }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to page") },
        text = {
            OutlinedTextField(text, { v -> text = v.copy(text = v.text.filter(Char::isDigit).take(6)) }, singleLine = true,
                label = { Text("1 – $pages") }, modifier = Modifier.focusRequester(focus),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { n?.let(onGo) }))
        },
        confirmButton = { TextButton(onClick = { n?.let(onGo) }, enabled = n != null) { EuLabel("Go") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

@Composable
private fun PasswordDialog(again: Boolean, onCancel: () -> Unit, onOpen: (String) -> Unit) {
    var pw by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (again) "That password didn't open it. Try again." else "This PDF is locked. Its password opens it here only; euview keeps no copy.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(pw, { pw = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.width(280.dp))
            }
        },
        confirmButton = { FilledTonalButton(onClick = { onOpen(pw) }, enabled = pw.isNotEmpty()) { EuLabel("Open") } },
        dismissButton = { TextButton(onClick = onCancel) { EuLabel("Cancel") } },
    )
}
