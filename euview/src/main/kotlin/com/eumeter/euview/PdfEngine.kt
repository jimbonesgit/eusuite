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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.viewinterop.AndroidView
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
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
 * The engine sits behind this one screen: when Jim decides on Zotero's
 * reader (EUVIEW_BASE.md §5.3, AGPL), it replaces assets/host/pdf-host.mjs
 * and the pdf.js files, and these controls drive it the same way.
 *
 * The page the person was on is remembered per file ("pdf-page", the same
 * slot the old viewer used), and night is remembered for every PDF.
 */
@Composable
fun PdfEngineBody(source: FileSource, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val platform = LocalFilePlatform.current
    val scheme = MaterialTheme.colorScheme
    val prefs = remember { ctx.getSharedPreferences("euview_engines", android.content.Context.MODE_PRIVATE) }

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
    var fitted by remember(source, gone, retry) { mutableStateOf(true) }
    val find = remember(source) { FindState() }
    val thumbs = remember(source) { mutableStateMapOf<Int, ImageBitmap>() }
    var view by remember { mutableStateOf<WebView?>(null) }
    var ready by remember(source, gone, retry) { mutableStateOf(false) }
    /** Set while pdf.js's own "current match" is copied into the find bar, so the copy isn't sent back as a step. */
    val syncingFind = remember(source) { java.util.concurrent.atomic.AtomicBoolean(false) }

    fun call(js: String) { if (ready) view?.evaluateJavascript(js, null) }

    // the engine's messages
    val bridge = remember(source, gone, retry) {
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

    Column(modifier.fillMaxSize()) {
        // ── the bar: where you are, and the page's tools ──
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            var goTo by remember { mutableStateOf(false) }
            TextButton(onClick = { if (pages > 0) goTo = true }, enabled = pages > 0) {
                EuLabel(if (pages > 0) "$page / $pages" else "…", color = scheme.onSurfaceVariant)
            }
            if (goTo) GoToPageDialog(pages, page, onDismiss = { goTo = false }) { n -> goTo = false; call("euHost.goTo($n)") }
            Spacer(Modifier.weight(1f))
            // after a pinch (or a double-tap closer): one tap back to the page's width (a double-tap does the same)
            if (!fitted && pages > 0) TextButton(onClick = { call("euHost.zoom('page-width')") }) { EuLabel("Fit width") }
            EuIconAction(EuIcons.Search, "Find in this PDF", onClick = { find.open = !find.open; panel = Panel.NONE }, enabled = pages > 0)
            EuIconAction(Icons.AutoMirrored.Outlined.List, "Contents", onClick = { panel = if (panel == Panel.OUTLINE) Panel.NONE else Panel.OUTLINE },
                enabled = !outline.isNullOrEmpty(), tint = if (panel == Panel.OUTLINE) scheme.primary else Color.Unspecified)
            EuIconAction(EuIcons.GridView, "Pages", onClick = { panel = if (panel == Panel.PAGES) Panel.NONE else Panel.PAGES },
                enabled = pages > 0, tint = if (panel == Panel.PAGES) scheme.primary else Color.Unspecified)
            EuIconAction(EngineGlyphs.Night, if (night) "Night: on" else "Night: off",
                onClick = { night = !night; prefs.edit().putBoolean("pdf-night", night).apply() },
                tint = if (night) scheme.primary else Color.Unspecified)
        }
        if (find.open) FindBar(find, findTotal)
        HorizontalDivider()

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (failed == null) {
                val ground = scheme.background
                val startPage = remember(source, gone, retry) { page }
                androidx.compose.runtime.key(source, gone, retry) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { c ->
                            Engines.webView(c, source, "application/pdf", ground, bridge, onGone = {
                                view = null; ready = false
                                if (gone >= 2) failed = "The page engine stopped — this PDF may be too big for the phone's memory." else gone++
                            }).also { wv ->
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
                                val shape = RoundedCornerShape(4.dp)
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
        confirmButton = { Button(onClick = { onOpen(pw) }, enabled = pw.isNotEmpty()) { EuLabel("Open") } },
        dismissButton = { TextButton(onClick = onCancel) { EuLabel("Cancel") } },
    )
}
