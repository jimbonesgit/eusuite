package com.eumeter.euview

import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.opendocument.core.DecodedFile
import app.opendocument.core.Document
import app.opendocument.core.Html
import app.opendocument.core.HtmlColorScheme
import app.opendocument.core.HtmlConfig
import app.opendocument.core.HtmlService
import app.opendocument.core.Odr
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.ui.files.ContainerBody
import com.eumeter.ui.files.FileKind
import com.eumeter.ui.files.FileKinds
import com.eumeter.ui.files.FileSource
import com.eumeter.ui.files.FindBar
import com.eumeter.ui.files.FindState
import com.eumeter.ui.files.LocalFilePlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File

/**
 * OFFICE ON OPENDOCUMENT.CORE (docs/EUVIEW.md, "Office"; docs/EUOFFICE_RESEARCH.md
 * route 1): the engine of OpenDocument Reader (MPL-2.0, one Maven AAR) lays
 * out ODF, OOXML, legacy Office and iWork files as HTML pages — documents,
 * every sheet, every slide — and allows LIGHT EDITING (text, formatting,
 * sheet cells with formulas), written back with `Document.edit` + `save`.
 *
 * NO SOCKET. Upstream's app serves the pages from a localhost HTTP server
 * (that is why it asks INTERNET). euview asks the engine for each page's
 * bytes directly — `HtmlService.exists / mimetype / write`, the same calls
 * the server makes — and answers the WebView from `shouldInterceptRequest`
 * at `https://appassets.androidplatform.net/office/…`. euview keeps no
 * permission at all.
 *
 * Around the page, euview's bar: the views (sheets, slides) as chips, find
 * (the shared FindBar on the engine's own search), Edit, Save, and "Text"
 * — euview's own content reader (the shared viewers), kept for when the
 * layout engine can't read a file or the person prefers the plain text.
 */
object Office {
    /** The kinds this engine lays out, by extension. */
    val EXTENSIONS = setOf(
        "odt", "ott", "ods", "ots", "odp", "otp", "odg", "fodt", "fods", "fodp",
        "docx", "docm", "dotx", "xlsx", "xlsm", "xltx", "pptx", "pptm", "potx",
        "doc", "dot", "xls", "xlt", "ppt", "pot", "rtf", "pages", "numbers", "key",
    )

    fun isOffice(source: FileSource): Boolean = FileKinds.extensionOf(source.name) in EXTENSIONS

    /** Whether the engine's native library loads on this phone (one try per process). */
    val available: Boolean by lazy { runCatching { Odr.version(); true }.getOrDefault(false) }
}

/**
 * ONE EDITOR IN THE FAMILY (Jim, 2026-12-13: "euview having its own editing is wack, that's entirely separate from
 * euoffice? … use what we have"). euoffice is the family's office editor. With it on the phone, euview's Edit on an
 * office file hands the file to euoffice (the same file, with the grant euview holds), and euview's own in-page
 * editing is not offered: one way to edit, the full one. Alone, euview keeps its light in-page edit ("basics alone,
 * richer together", docs/INTEGRATION.md §10.1). "Open with…" stays for any other program, and is where a file
 * euoffice would not take goes.
 */
object EuofficeDoor {
    val PACKAGE: String = com.eumeter.common.EuApps.EUOFFICE.androidPackage ?: "com.eumeter.euoffice"

    fun here(ctx: android.content.Context): Boolean =
        runCatching { ctx.packageManager.getPackageInfo(PACKAGE, 0); true }.getOrDefault(false)

    /** The kind to ask euoffice with: the file's own when it says one, else by its name. */
    fun mimeFor(name: String, mime: String?): String {
        if (!mime.isNullOrBlank() && mime != "application/octet-stream" && mime != "*/*") return mime
        val ext = FileKinds.extensionOf(name)
        return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: BY_EXTENSION[ext] ?: "*/*"
    }
    private val BY_EXTENSION = mapOf(
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "odt" to "application/vnd.oasis.opendocument.text", "ods" to "application/vnd.oasis.opendocument.spreadsheet",
        "odp" to "application/vnd.oasis.opendocument.presentation", "doc" to "application/msword",
        "xls" to "application/vnd.ms-excel", "ppt" to "application/vnd.ms-powerpoint", "rtf" to "application/rtf",
    )

    /** Opens [src] in euoffice to edit. False when euoffice would not take it (the caller says so). */
    fun edit(ctx: android.content.Context, src: UriSource): Boolean {
        var flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
        if (src.writable) flags = flags or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val edit = android.content.Intent(android.content.Intent.ACTION_EDIT)
            .setDataAndType(src.uri, mimeFor(src.name, src.mime)).setPackage(PACKAGE).addFlags(flags)
        if (ctx !is android.app.Activity) edit.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { ctx.startActivity(edit); true }.getOrDefault(false)
    }
}

/** One open office file: the decoded file, its document (when it has one), and its pages. */
private class OfficeDoc(
    val file: DecodedFile, val doc: Document?, val service: HtmlService, val views: List<Pair<String, String>>, val copy: File,
    /** The engine laid the pages out for editing (it can edit and save this kind): only then is Edit offered. */
    val editable: Boolean,
) : AutoCloseable {
    val lock = Any()
    override fun close() {
        runCatching { service.close() }; runCatching { doc?.close() }; runCatching { file.close() }; copy.delete()
    }
}

private sealed interface OfficeState {
    data object Opening : OfficeState
    data class Password(val again: Boolean) : OfficeState
    data class Ready(val d: OfficeDoc) : OfficeState
    /** [locked]: the password was cancelled — the way back to it is offered (its text can't be read either). */
    data class Failed(val message: String, val locked: Boolean = false) : OfficeState
}

@Composable
fun OfficeEngineBody(source: FileSource, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val platform = LocalFilePlatform.current
    val scheme = MaterialTheme.colorScheme
    val kind = remember(source) { FileKinds.of(source.name, source.mime) }
    val dark = (scheme.background.red + scheme.background.green + scheme.background.blue) / 3f < 0.5f
    val canSave = platform.save != null && platform.canSave(source)
    // Save writes over the file only with a write grant; a file lent to read (a mail's attachment) is edited
    // all the same and kept with "Save a copy", the system's own save-as, in a place the person picks.
    val writable = canSave && (source as? UriSource)?.writable == true
    val controls = LocalEuview.current

    // the family's editor, when it is on the phone and this is a file it can be handed (FilePlatform.editInOffice)
    // (a derived state: the host may answer from state, so the button follows euoffice arriving or leaving)
    val inOffice by remember(source, platform) { derivedStateOf { platform.editInOffice?.invoke(source) } }
    var state by remember(source) { mutableStateOf<OfficeState>(OfficeState.Opening) }
    var password by remember(source) { mutableStateOf<String?>(null) }
    var textView by remember(source) { mutableStateOf(false) }
    var viewIndex by remember(source) { mutableIntStateOf(0) }
    var editing by remember(source) { mutableStateOf(false) }
    var changed by remember(source) { mutableStateOf(false) }
    var saving by remember(source) { mutableStateOf(false) }
    // WHAT WAS CHANGED AND NOT SAVED LAST TIME (Drafts.kt): the file with those changes in it, parked as euview was
    // left, is what opens — said, with Discard — and counts as unsaved until it is saved.
    val drafts = platform.drafts
    var restoredFrom by remember(source) { mutableStateOf<FileSource?>(null) }
    var draftChecked by remember(source) { mutableStateOf(drafts == null) }
    /** Changes typed into the page since it opened (a draft put back holds none until something more is typed). */
    var pageDirty by remember(source) { mutableStateOf(false) }
    fun dropDraft() { drafts?.let { d -> runCatching { d.park(source, "office", null) } } }
    var findTotal by remember(source) { mutableIntStateOf(0) }
    val find = remember(source) { FindState() }
    var view by remember { mutableStateOf<WebView?>(null) }
    val scope = rememberCoroutineScope()

    // The pages are laid out light or dark once; the phone turning dark later re-lays them out, but never
    // while there are edits (that would open the file again and drop them): those wait for Save.
    var openDark by remember(source) { mutableStateOf(dark) }
    LaunchedEffect(dark, changed, editing) { if (!changed && !editing) openDark = dark }
    // open (and, for a locked file, open again with its password) off the main thread
    LaunchedEffect(source, password, openDark, restoredFrom) {
        state = OfficeState.Opening
        if (!draftChecked && drafts != null) {
            val bytes = withContext(Dispatchers.IO) { runCatching { drafts.load(source, "office") }.getOrNull() }
            draftChecked = true
            if (bytes != null && bytes.isNotEmpty()) {
                changed = true
                val back = "What you hadn't saved is back. Save to keep it."
                platform.offer?.invoke(back, "Discard") { dropDraft(); changed = false; pageDirty = false; restoredFrom = null } ?: euviewSay(ctx, back)
                // (opens again, from the draft: this run ends here)
                restoredFrom = com.eumeter.ui.files.BytesSource(source.name, bytes, source.mime)
                return@LaunchedEffect
            }
        }
        state = withContext(Dispatchers.IO) { openOffice(ctx, restoredFrom ?: source, password, openDark, editable = canSave) }
    }
    DisposableEffect(source, password, openDark, restoredFrom) {
        onDispose { (state as? OfficeState.Ready)?.d?.let { d -> synchronized(d.lock) { d.close() } } }
    }
    LaunchedEffect(changed) { platform.onUnsavedChange?.invoke(changed) }
    // what Print prints: the sheet or slide on screen, opened with the same password
    LaunchedEffect(source, viewIndex, password) { OfficePrint.shown = OfficePrint.Shown(source, viewIndex, password) }
    DisposableEffect(source) { onDispose { if (OfficePrint.shown?.source === source) OfficePrint.shown = null } }

    fun call(js: String) { view?.evaluateJavascript(js, null) }

    // find: the engine's own search (odr.search / searchNext / searchPrevious), counted back through odr.onSearchChange
    LaunchedEffect(source, find) {
        var last = ""
        snapshotFlow { find.open to find.query }.collect { (open, q) ->
            if (!open) { if (last.isNotEmpty()) call("window.odr && odr.resetSearch && odr.resetSearch()"); last = ""; findTotal = 0; return@collect }
            if (q != last) { last = q; call("window.odr && odr.search && odr.search(${Engines.js(q)})") }
        }
    }
    LaunchedEffect(source, find) {
        var prev = find.current
        snapshotFlow { find.current }.collect { cur ->
            if (findTotal > 0 && cur != prev) {
                val back = cur != (prev + 1) % findTotal
                call("window.odr && odr.${if (back) "searchPrevious" else "searchNext"}(${Engines.js(find.query)})")
            }
            prev = cur
        }
    }
    platform.backHandler?.invoke(find.open) { find.close() }

    val bridge = remember(source) {
        EngineBridge { type, d ->
            when (type) {
                "find" -> findTotal = d.optInt("count").coerceAtLeast(0)
                "changed" -> { changed = true; pageDirty = true }
                "editing" -> editing = d.optBoolean("editing")
            }
        }
    }

    /** The edits, from the page into the document, and the document back over the file. */
    fun save(asCopy: Boolean) {
        val d = (state as? OfficeState.Ready)?.d ?: return
        val doc = d.doc ?: return
        val w = view ?: return
        saving = true
        w.evaluateJavascript("JSON.stringify(window.odr && odr.generateDiff ? odr.generateDiff() : null)") { raw ->
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        // evaluateJavascript hands back the string JSON-quoted
                        val diff = runCatching { org.json.JSONTokener(raw).nextValue() as? String }.getOrNull()
                        synchronized(d.lock) {
                            if (!diff.isNullOrEmpty() && diff != "null") doc.edit(diff)
                            doc.saveToMemory()
                        }
                    }
                }
                saving = false
                result.onSuccess { bytes ->
                    val mime = source.mime ?: "application/octet-stream"
                    // a copy written: the edits are kept (in the copy), so leaving no longer asks
                    if (asCopy) controls?.saveCopy?.invoke(source.name, mime, bytes) { ok -> if (ok) { changed = false; pageDirty = false; dropDraft() } }
                        ?: platform.saveCopy?.invoke(source.name, mime, bytes)
                    else withContext(Dispatchers.IO) { runCatching { platform.save?.invoke(source, bytes) ?: throw java.io.IOException("Couldn't save.") } }.onSuccess {
                        changed = false; pageDirty = false
                        dropDraft()
                        euviewSay(ctx, "Saved: ${source.name} itself was changed, where it came from.")
                    }.onFailure { e -> euviewSay(ctx, e.message ?: "Couldn't save.") }
                }.onFailure { e -> euviewSay(ctx, "Couldn't save: ${e.message ?: "the engine refused the edit"}") }
            }
        }
    }

    // AS THE WINDOW STOPS SHOWING: the document with its unsaved changes is asked of the engine and parked (the same
    // two steps a Save takes — the page's changes into the document, the document to bytes — written to euview's
    // own files instead of over the person's).
    if (drafts != null) DisposableEffect(source) {
        val off = drafts.onFlush {
            val d = (state as? OfficeState.Ready)?.d
            val doc = d?.doc
            val w = view
            if (pageDirty && changed && !saving && d != null && doc != null && w != null) {
                w.evaluateJavascript("JSON.stringify(window.odr && odr.generateDiff ? odr.generateDiff() : null)") { raw ->
                    Thread {
                        runCatching {
                            val diff = runCatching { org.json.JSONTokener(raw).nextValue() as? String }.getOrNull()
                            val bytes = synchronized(d.lock) {
                                if (!diff.isNullOrEmpty() && diff != "null") doc.edit(diff)
                                doc.saveToMemory()
                            }
                            drafts.park(source, "office", bytes)
                        }
                    }.start()
                }
            }
        }
        onDispose { off() }
    }

    Column(modifier.fillMaxSize()) {
        val ready = (state as? OfficeState.Ready)?.d
        // Nothing is squeezed out on a narrow phone with big type: the view chips give way (they scroll), Find and
        // the edit switch always show — in words, "Edit in page" (the pencil alone means three things across the
        // viewers) — and Save has a row of its own.
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                // pages (the engine's layout) or text (euview's own reader); not while there are edits — leaving the
                // pages would close them, and the edits with them
                if (!changed) {
                    FilterChip(selected = !textView, onClick = { textView = false }, label = { EuLabel("Pages") })
                    Spacer(Modifier.padding(start = 6.dp))
                    FilterChip(selected = textView, onClick = { textView = true }, label = { EuLabel("Text") })
                }
            }
            if (!textView && ready != null) {
                EuIconAction(EuIcons.Search, "Find", onClick = { find.open = !find.open })
                val toOffice = inOffice
                if (toOffice != null && !editing && !changed) TextButton(onClick = toOffice) { EuLabel("Edit in euoffice") }
                else if (ready.doc != null && ready.editable) TextButton(
                    onClick = { call(if (editing) "odr.editing.disable()" else "odr.editing.enable()"); editing = !editing },
                ) { EuLabel(if (editing) "Stop editing" else "Edit in page", color = if (editing) scheme.primary else Color.Unspecified) }
            }
        }
        if (!textView && ready != null && changed) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (restoredFrom != null && !pageDirty) "Put back, not saved yet" else "Changes not saved", Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2)
            TextButton(onClick = { save(asCopy = true) }, enabled = !saving) { EuLabel("Save a copy…") }
            if (writable) FilledTonalButton(onClick = { save(asCopy = false) }, enabled = !saving) { EuLabel(if (saving) "Saving…" else "Save") }
        }
        // said on entering, before the first change: where an edit will go
        if (!textView && (editing || changed) && !writable) Text(
            "Lent to read: your changes save as a copy, in a place you choose.",
            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        )
        if (!textView && ready != null && ready.views.size > 1) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ready.views.forEachIndexed { i, (name, _) ->
                // another sheet or slide loads a new page: the edits on this one are saved first
                FilterChip(selected = i == viewIndex, onClick = { viewIndex = i }, enabled = !changed || i == viewIndex,
                    label = { EuLabel(name.ifBlank { "${i + 1}" }) })
            }
        }
        if (find.open && !textView) FindBar(find, findTotal)
        HorizontalDivider()

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (textView) ContainerBody(source, if (kind == FileKind.SLIDES || kind == FileKind.SPREADSHEET) kind else FileKind.DOCUMENT) {}
            else when (val st = state) {
                OfficeState.Opening -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is OfficeState.Password -> Box(Modifier.fillMaxSize())
                is OfficeState.Failed -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(st.message, color = scheme.onSurfaceVariant)
                    if (st.locked) FilledTonalButton(onClick = { state = OfficeState.Password(again = false) }) { EuLabel("Enter the password") }
                    else FilledTonalButton(onClick = { textView = true }) { EuLabel("Show its text") }
                    platform.openWith?.let { ow -> TextButton(onClick = { ow(source) }) { EuLabel("Open with…") } }
                }
                is OfficeState.Ready -> {
                    val d = st.d
                    val path = d.views.getOrNull(viewIndex)?.second ?: d.views.firstOrNull()?.second
                    androidx.compose.runtime.key(d) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { c ->
                                Engines.webView(
                                    c, source, source.mime ?: "application/octet-stream", scheme.background, bridge,
                                    onGone = {
                                        // never silent (U122): what was typed into the page since euview was last left went with
                                        // the engine; what was parked then is offered back when the file opens again
                                        val lost = pageDirty
                                        changed = false; pageDirty = false; editing = false
                                        state = OfficeState.Failed("The page engine stopped: this file may be too big for the phone's memory." +
                                            if (lost) " The changes you had not saved were lost with it." else "")
                                        if (lost) euviewSay(ctx, "The page engine stopped, and the changes not yet saved were lost with it.")
                                    },
                                    extra = mapOf("/office/" to OfficePages(d)),
                                    onPage = { wv -> wv.evaluateJavascript(HOOKS, null) },
                                ).also { wv ->
                                    // the pages zoom as the engine lays them out; let the person pinch too
                                    wv.settings.setSupportZoom(true); wv.settings.builtInZoomControls = true; wv.settings.displayZoomControls = false
                                    wv.settings.useWideViewPort = true; wv.settings.loadWithOverviewMode = true
                                    view = wv
                                }
                            },
                            update = { wv ->
                                val url = "${Engines.ORIGIN}/office/${path.orEmpty()}"
                                if (path != null && wv.url != url) { editing = false; wv.loadUrl(url) }
                            },
                            onRelease = { wv -> if (view === wv) view = null; wv.stopLoading(); wv.destroy() },
                        )
                    }
                }
            }
        }
    }

    (state as? OfficeState.Password)?.let { p ->
        OfficePasswordDialog(p.again, onCancel = { state = OfficeState.Failed("This file is locked with a password.", locked = true) }) { pw -> password = pw }
    }
}

/**
 * PRINT FOR OFFICE FILES (Printing.kt): the file laid out again by the engine, read-only and in its
 * light colours (paper is white whatever the screen's theme), in a WebView off screen, then WebView's
 * own print adapter. A document prints whole; a workbook or deck prints the sheet or slide on screen.
 * The file as last saved: typing not yet saved is not on the paper.
 */
internal object OfficePrint {
    data class Shown(val source: FileSource, val view: Int, val password: String?)
    @Volatile var shown: Shown? = null

    fun print(activity: android.app.Activity, source: FileSource) {
        val s = shown?.takeIf { it.source === source }
        Printing.toast(activity, "Laying out ${source.name} for printing…")
        Thread {
            val st = openOffice(activity, source, s?.password, dark = false, editable = false)
            activity.runOnUiThread {
                val d = when (st) {
                    is OfficeState.Ready -> st.d
                    is OfficeState.Failed -> { Printing.toast(activity, st.message); return@runOnUiThread }
                    else -> { Printing.toast(activity, "This file is locked: open it with its password first."); return@runOnUiThread }
                }
                val path = d.views.getOrNull(s?.view ?: 0)?.second ?: d.views.first().second
                Printing.printPage(activity, source.name, onDone = { Thread { synchronized(d.lock) { d.close() } }.start() }) { loaded ->
                    Engines.webView(
                        activity, source, source.mime ?: "application/octet-stream", Color.White, EngineBridge { _, _ -> },
                        onGone = {}, extra = mapOf("/office/" to OfficePages(d)), onPage = { wv -> loaded(wv) },
                    ).also { it.loadUrl("${Engines.ORIGIN}/office/$path") }
                }
            }
        }.start()
    }
}

/** The engine's pages, asked of it directly: no server, no socket. */
private class OfficePages(private val d: OfficeDoc) : androidx.webkit.WebViewAssetLoader.PathHandler {
    override fun handle(path: String): WebResourceResponse? = synchronized(d.lock) {
        runCatching {
            if (!d.service.exists(path)) return null
            val bytes = d.service.write(path)
            val mime = d.service.mimetype(path).ifBlank { Engines.mimeOf(path) }
            val text = mime.startsWith("text/") || mime.contains("javascript") || mime.contains("svg")
            WebResourceResponse(mime.substringBefore(';'), if (text) "utf-8" else null, 200, "OK",
                mapOf("Cache-Control" to "no-store",
                    // the pages may run the engine's own scripts, and reach nothing but these answers
                    "Content-Security-Policy" to "default-src 'self' 'unsafe-inline' data: blob:; connect-src 'self'; object-src 'none'; form-action 'none'"),
                ByteArrayInputStream(bytes))
        }.getOrNull()
    }
}

/** Hooks euview into the engine's page: search counts, edits made, edit mode — sent over the bridge. */
private val HOOKS = """
(function () {
  if (!window.odr || window.__euHooked) return; window.__euHooked = true;
  var post = function (t, o) { try { euview.post(t, JSON.stringify(o || {})) } catch (e) {} };
  odr.onSearchChange = function (e) { post('find', { count: e.count, current: e.current, complete: e.complete }) };
  odr.onEditChange = function () { post('changed') };
  odr.onEditModeChange = function (e) { post('editing', { editing: !!e.editing }) };
})();
""".trimIndent()

/** Copies [source] beside euview's cache (the engine reads a path), decodes, and translates to pages. */
private fun openOffice(ctx: android.content.Context, source: FileSource, password: String?, dark: Boolean, editable: Boolean): OfficeState {
    if (!Office.available) return OfficeState.Failed("The office engine isn't available on this phone.")
    val dir = File(ctx.cacheDir, "office").apply { mkdirs() }
    val ext = FileKinds.extensionOf(source.name).ifEmpty { "bin" }
    val copy = File(dir, java.util.UUID.randomUUID().toString() + "." + ext)
    return try {
        val ok = try {
            when (source) {
                is UriSource -> ctx.contentResolver.openInputStream(source.uri)?.use { i -> copy.outputStream().use { i.copyTo(it) }; true } ?: false
                else -> { copy.writeBytes(source.read(Int.MAX_VALUE)); true }
            }
        } catch (e: SecurityException) { false } catch (e: java.io.FileNotFoundException) { false }
        // a grant taken back or a file moved: said as such, not as the engine failing to lay it out
        if (!ok) { copy.delete(); return OfficeState.Failed("euview can no longer read this file: it was moved or deleted, or the app it came from took its permission back.") }
        if (copy.length() == 0L) { copy.delete(); return OfficeState.Failed("This file is empty (0 bytes): there is nothing in it to show.") }
        var file = Odr.open(copy.path)
        if (file.passwordEncrypted()) {
            if (password == null) { file.close(); copy.delete(); return OfficeState.Password(again = false) }
            val opened = runCatching { file.decrypt(password) }.getOrNull()
            file.close()
            if (opened == null) { copy.delete(); return OfficeState.Password(again = true) }
            file = opened
        }
        val doc = if (file.isDocumentFile) runCatching { file.asDocumentFile().document() }.getOrNull() else null
        val config = HtmlConfig().apply {
            embedImages = true
            embedShippedResources = true
            allowExternalContent = false
            colorScheme = if (dark) HtmlColorScheme.DARK else HtmlColorScheme.LIGHT
            this.editable = editable && doc?.isEditable == true && doc.isSavable
        }
        val service = if (doc != null) Html.translate(doc, config) else Html.translate(file, config)
        val views = service.listViews().map { v -> v.name() to v.path() }
        if (views.isEmpty()) { service.close(); doc?.close(); file.close(); copy.delete(); return OfficeState.Failed("Nothing in this file can be shown as pages.") }
        OfficeState.Ready(OfficeDoc(file, doc, service, views, copy, editable = config.editable))
    } catch (e: Throwable) {
        copy.delete()
        OfficeState.Failed("The office engine couldn't lay this file out" + (e.message?.let { ": $it" } ?: "."))
    }
}

@Composable
private fun OfficePasswordDialog(again: Boolean, onCancel: () -> Unit, onOpen: (String) -> Unit) {
    var pw by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (again) "That password didn't open it. Try again." else "This file is locked. Its password opens it here only; euview keeps no copy.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(pw, { pw = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
        },
        confirmButton = { FilledTonalButton(onClick = { onOpen(pw) }, enabled = pw.isNotEmpty()) { EuLabel("Open") } },
        dismissButton = { TextButton(onClick = onCancel) { EuLabel("Cancel") } },
    )
}
