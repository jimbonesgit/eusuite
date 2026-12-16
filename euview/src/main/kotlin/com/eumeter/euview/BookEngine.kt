package com.eumeter.euview

import com.eumeter.ui.files.ResumeBook
import android.webkit.WebView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.ui.files.FileKinds
import com.eumeter.ui.files.FileSource
import com.eumeter.ui.files.FindBar
import com.eumeter.ui.files.FindState
import com.eumeter.ui.files.LocalFilePlatform
import com.eumeter.ui.files.LocalFileViewerPrefs

/**
 * BOOKS ON FOLIATE-JS (docs/EUVIEW.md, "Books"): EPUB, MOBI / AZW3, FB2 /
 * FBZ and CBZ comics, laid out as pages by the engine behind Foliate and
 * Readest, in a shut WebView (Engines.kt). Around it, euview's own bar: the
 * chapter you are in, previous / next page, find (the shared FindBar, every
 * match marked in the accent), contents, and a slider through the book.
 * Swipe or tap the arrows to turn pages. The book is drawn in the family's
 * grounds and euview's text size.
 *
 * Where you were is remembered per book (an EPUB CFI, which survives a
 * change of text size or screen), in euview's private preferences.
 */
object Books {
    /** The kinds foliate-js reads, by extension. EPUB is also a shared-viewer kind; the engine wins when present. */
    val EXTENSIONS = setOf("epub", "mobi", "azw", "azw3", "kf8", "prc", "fb2", "fbz", "cbz")

    fun isBook(source: FileSource): Boolean {
        val name = source.name.lowercase()
        return FileKinds.extensionOf(source.name) in EXTENSIONS || name.endsWith(".fb2.zip") || source.mime in MIMES
    }

    val MIMES = setOf(
        "application/epub+zip", "application/x-mobipocket-ebook", "application/vnd.amazon.ebook",
        "application/x-fictionbook+xml", "application/x-zip-compressed-fb2", "application/vnd.comicbook+zip", "application/x-cbz",
    )

    private fun places(ctx: android.content.Context) = ctx.getSharedPreferences("euview_books", android.content.Context.MODE_PRIVATE)
    private fun key(source: FileSource) = ResumeBook.fileKey(source.name, source.size, (source as? UriSource)?.uri?.toString())

    fun place(ctx: android.content.Context, source: FileSource): String? = places(ctx).getString(key(source), null)

    fun keepPlace(ctx: android.content.Context, source: FileSource, cfi: String?) {
        val sp = places(ctx)
        if (cfi.isNullOrEmpty()) { sp.edit().remove(key(source)).apply(); return }
        sp.edit().putString(key(source), cfi).apply()
        // a few hundred books' places at most: the oldest-named go first (they are tiny either way)
        if (sp.all.size > 400) sp.edit().apply { sp.all.keys.sorted().take(sp.all.size - 400).forEach { remove(it) } }.apply()
    }
}

@Composable
fun BookEngineBody(source: FileSource, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val platform = LocalFilePlatform.current
    val scheme = MaterialTheme.colorScheme
    // euview's text size times the phone's own font size (Accessibility › Font size): a WebView follows neither by itself
    val textScale = LocalFileViewerPrefs.current.textScale * androidx.compose.ui.platform.LocalDensity.current.fontScale

    var loaded by remember(source) { mutableStateOf(false) }
    var failed by remember(source) { mutableStateOf<String?>(null) }
    var gone by remember(source) { mutableIntStateOf(0) }
    var toc by remember(source) { mutableStateOf<List<TocItem>>(emptyList()) }
    var chapter by remember(source) { mutableStateOf("") }
    var fraction by remember(source) { mutableFloatStateOf(0f) }
    var dragging by remember(source) { mutableStateOf<Float?>(null) }
    var showToc by remember(source) { mutableStateOf(false) }
    var findTotal by remember(source) { mutableIntStateOf(0) }
    val find = remember(source) { FindState() }
    var view by remember { mutableStateOf<WebView?>(null) }
    var ready by remember(source, gone) { mutableStateOf(false) }

    fun call(js: String) { if (ready) view?.evaluateJavascript(js, null) }

    val shownPct = remember(source) { intArrayOf(-1) }
    val bridge = remember(source, gone) {
        EngineBridge { type, d ->
            when (type) {
                "ready" -> ready = true
                "loaded" -> { loaded = true; failed = null }
                "toc" -> toc = d.optJSONArray("items")?.let { a ->
                    (0 until a.length()).map { i -> a.getJSONObject(i).let { TocItem(it.optString("label"), it.optString("href"), it.optInt("depth")) } }
                }.orEmpty()
                "relocate" -> {
                    chapter = d.optString("label")
                    fraction = d.optDouble("fraction", 0.0).toFloat()
                    Books.keepPlace(ctx, source, d.optString("cfi").takeIf { fraction > 0.0005f })
                    // how far in, for the start screen's Recent row ("37%"), written only when the whole percent moves
                    val pct = (fraction * 100).toInt()
                    if (pct != shownPct[0]) { shownPct[0] = pct; platform.resume?.save(source, "book-pct", pct.toLong().takeIf { fraction > 0.0005f }) }
                }
                "results" -> findTotal = d.optInt("total")
                "link" -> openLinkElsewhere(ctx, d.optString("url"))
                "error" -> if (!loaded) failed = bookProblem(d.optString("kind"), d.optString("message"))
            }
        }
    }

    // the family's colours and euview's text size, followed live
    val ground = scheme.background
    val ink = scheme.onSurface
    val accent = scheme.primary
    LaunchedEffect(ground, ink, accent, textScale, ready, loaded) {
        if (loaded) call("euHost.styles(${Engines.js(Engines.css(ground))}, ${Engines.js(Engines.css(ink))}, ${Engines.js(Engines.css(accent))}, $textScale)")
    }
    // find: the shared bar's query searches the whole book; its steps go from match to match
    LaunchedEffect(source, find) {
        var last = ""
        snapshotFlow { find.open to find.query }.collect { (open, q) ->
            if (!open) { if (last.isNotEmpty()) call("euHost.searchClose()"); last = ""; findTotal = 0; return@collect }
            if (q != last) { last = q; findTotal = 0; call("euHost.search(${Engines.js(q)})") }
        }
    }
    LaunchedEffect(source, find) {
        var prev = -1
        snapshotFlow { find.current to findTotal }.collect { (cur, total) ->
            if (total > 0 && cur != prev) call("euHost.result($cur)")
            prev = if (total > 0) cur else -1
        }
    }
    platform.backHandler?.invoke(showToc) { showToc = false }
    platform.backHandler?.invoke(find.open && !showToc) { find.close() }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                chapter.ifEmpty { if (loaded) "" else "…" },
                Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            EuIconAction(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Previous page", onClick = { call("euHost.prev()") }, enabled = loaded)
            EuIconAction(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Next page", onClick = { call("euHost.next()") }, enabled = loaded)
            EuIconAction(EuIcons.Search, "Find in this book", onClick = { find.open = !find.open; showToc = false }, enabled = loaded)
            EuIconAction(Icons.AutoMirrored.Outlined.List, "Contents", onClick = { showToc = !showToc }, enabled = toc.isNotEmpty(),
                tint = if (showToc) scheme.primary else Color.Unspecified)
            // text size and theme where the reading is (the family's gear; the book follows at once, at the same place)
            LocalEuview.current?.let { EuviewGear(it, withWrap = false) }
        }
        if (find.open) FindBar(find, findTotal)
        HorizontalDivider()

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (failed == null) {
                val start = remember(source, gone) { Books.place(ctx, source) }
                androidx.compose.runtime.key(source, gone) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { c ->
                            Engines.webView(c, source, source.mime ?: "application/octet-stream", ground, bridge, onGone = {
                                view = null; ready = false
                                if (gone >= 2) failed = "The page engine stopped — this book may be too big for the phone's memory." else gone++
                            }).also { wv ->
                                view = wv
                                val enc: (String) -> String = { android.net.Uri.encode(it) }
                                val q = "doc=" + enc(Engines.docUrl(wv)) + "&name=" + enc(source.name) + "&type=" + enc(source.mime ?: "") +
                                    (start?.let { "&cfi=" + enc(it) } ?: "") + "&scale=$textScale" +
                                    "&ground=" + enc(Engines.css(ground)) + "&ink=" + enc(Engines.css(ink)) + "&accent=" + enc(Engines.css(accent))
                                wv.loadUrl("${Engines.ORIGIN}/assets/host/book.html?$q")
                            }
                        },
                        onRelease = { wv -> if (view === wv) view = null; wv.stopLoading(); wv.destroy() },
                    )
                }
                if (!loaded) CircularProgressIndicator(Modifier.align(Alignment.Center))
            } else Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(failed ?: "", color = scheme.onSurfaceVariant)
                platform.openWith?.let { ow -> FilledTonalButton(onClick = { ow(source) }) { EuLabel("Open with…") } }
            }
            if (showToc) Surface(Modifier.fillMaxSize(), color = scheme.background) {
                LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(toc) { item ->
                        Text(
                            item.label, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = if (item.label == chapter) scheme.primary else scheme.onSurface,
                            modifier = Modifier.fillMaxWidth().clickable { call("euHost.goTo(${Engines.js(item.href)})"); showToc = false }
                                .padding(start = (16 + 16 * item.depth.coerceAtMost(6)).dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                        )
                    }
                }
            }
        }
        // through the book: where you are, and a drag to anywhere in it
        if (loaded) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = dragging ?: fraction,
                onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { call("euHost.goToFraction($it)") }; dragging = null },
                modifier = Modifier.weight(1f).semantics { contentDescription = "Place in the book" },
                colors = SliderDefaults.colors(inactiveTrackColor = scheme.surfaceVariant),
            )
            Text("${((dragging ?: fraction) * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp))
        }
    }
}

data class TocItem(val label: String, val href: String, val depth: Int)

/** What the book page said, in words a person can act on; the engine's own words in brackets when they add anything. */
internal fun bookProblem(kind: String, message: String): String = when (kind) {
    "Empty" -> "This file is empty (0 bytes): there is no book in it."
    "Unreadable" -> "euview can no longer read this file: it was moved or deleted, or the app it came from took its permission back."
    else -> "This book can't be read: it may be damaged, or of a kind euview doesn't know" +
        (message.takeIf { it.isNotBlank() }?.let { " ($it)." } ?: ".")
}
