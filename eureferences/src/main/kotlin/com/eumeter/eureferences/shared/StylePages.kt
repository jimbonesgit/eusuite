package com.eumeter.eureferences.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.eumeter.eureferences.CslHand
import com.eumeter.eureferences.CslStyle
import com.eumeter.eureferences.Rich
import com.eumeter.eureferences.StyleAbout
import com.eumeter.eureferences.StyleEdit
import com.eumeter.eureferences.Styles
import com.eumeter.eureferences.XmlTree
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.EuSection
import com.eumeter.look.EuShapes
import com.eumeter.look.EuTopBar

/** Opens another page from wherever a style is named. */
internal val LocalGo = staticCompositionLocalOf<(Page) -> Unit> { {} }
/** Back, for what opens over a screen and must close first (a menu of the list: Escape closes it, not the work behind it). */
internal val LocalBacks = staticCompositionLocalOf<Backs?> { null }

private fun rtl(ch: Char) = ch in '\u0590'..'\u08FF' || ch in '\uFB1D'..'\uFDFF' || ch in '\uFE70'..'\uFEFC'
/**
 * Runs of a writing that goes from right to left (Hebrew, Arabic and their kin), each set apart FOR THE SCREEN (Unicode's
 * isolates), so that what the style puts round it (the full stop after a title, a year in brackets) stays where the style
 * put it and is not drawn into the run. A run is its letters and what stands between two of them. What is copied by the
 * buttons is the text itself, without these marks.
 */
/**
 * THE ONE WAY PARTS ARE SET SIDE BY SIDE ON A LINE ("2019 · the journal · 12(3) · 45-67"): with a dot between them, and
 * where any of them is written from right to left, each part set apart for the screen (Unicode's first-strong isolate),
 * so a page range or a year beside an Arabic journal's name is not drawn into its run and turned round (the fourth
 * walk: "67-45" for pages 45-67). A line with no such writing is the plain text, with nothing added.
 */
internal fun List<String>.dotted(): String = if (none { it.any(::rtl) }) joinToString(" · ") else joinToString(" · ") { "\u2068$it\u2069" }
internal fun apart(text: String): String {
    if (text.none(::rtl)) return text
    val out = StringBuilder(); var i = 0
    while (i < text.length) {
        if (!rtl(text[i])) { out.append(text[i]); i++; continue }
        var end = i; var j = i
        while (j < text.length && (rtl(text[j]) || text[j] == ' ' || text[j].isDigit() || text[j] in "-'’\"،؛:,")) { if (rtl(text[j])) end = j; j++ }
        out.append('\u2067').append(text, i, end + 1).append('\u2069'); i = end + 1
    }
    return out.toString()
}

/** A citation or an entry with every look its style gives it. */
internal fun rich(r: Rich): AnnotatedString = buildAnnotatedString {
    for ((i, p) in r.parts.withIndex()) {
        if (i > 0 && (p.kind == "block" || p.kind == "indent")) append("\n") else if (i > 0 && r.parts[i - 1].kind == "left-margin" && !r.parts[i - 1].text.endsWith(" ")) append(" ")
        for (x in p.runs) withStyle(SpanStyle(fontStyle = if (x.look.italic) FontStyle.Italic else null, fontWeight = if (x.look.bold) FontWeight.Bold else null, fontFeatureSettings = if (x.look.smallCaps) "smcp" else null,
            textDecoration = if (x.look.underline) TextDecoration.Underline else null, baselineShift = if (x.look.up > 0) BaselineShift.Superscript else if (x.look.up < 0) BaselineShift.Subscript else null, fontSize = if (x.look.up != 0) 0.75.em else androidx.compose.ui.unit.TextUnit.Unspecified)) { append(apart(x.text)) }
    }
}

/** The style in use, and the way to the others. */
@Composable
internal fun StylePick(store: Store, label: String = "Style") {
    val go = LocalGo.current
    LayoutRow(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium); Spacer(Modifier.width(8.dp))
        TextButton({ go(Page.Styles) }) { EuLabel(store.style.label, Modifier.weight(1f, fill = false)); Icon(EuIcons.Next, null, Modifier.size(18.dp)) }
    }
}

/** A work as the style writes it, each with its copy. */
@Composable
internal fun Cited(store: Store, r: Row) {
    val go = LocalGo.current; val s = remember(r, store.style) { store.shown(r) }
    StylePick(store)
    Copied(store, if (store.style.note) "In a note" else "In the text", { store.copy(s.inText, "Citation") }) { Text(rich(s.inText), style = MaterialTheme.typography.bodyMedium) }
    if (s.inSentence.isNotEmpty() && !store.style.numeric) Copied(store, "In the sentence", { store.copy(s.inSentence, "Citation") }) { Text(apart(s.inSentence), style = MaterialTheme.typography.bodyMedium) }
    s.entry?.let { e -> Copied(store, "In the list", { store.copyList(listOf(r.work)) }) { Text(rich(e), style = MaterialTheme.typography.bodyMedium) } }
    TextButton({ go(Page.Cite(listOf(r.id))) }) { EuLabel("With a page or other words…") }
}

// ── choosing a style ─────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StylesScreen(store: Store, back: () -> Unit) {
    val go = LocalGo.current
    var q by remember { mutableStateOf("") }; var adding by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { store.listStyles() }
    val recent = store.recentStyles; val all = store.styleList
    val groups: List<Pair<String, List<StyleAbout>>> = remember(all, q, recent) {
        val l = Styles.find(all, q, recent)
        if (q.isNotBlank()) listOf("" to l) else {
            val late = recent.mapNotNull { id -> l.firstOrNull { it.id == id } }.take(5); val mine = l.filter { it.where == "mine" && it !in late }; val rest = l.filter { it !in late && it !in mine }
            listOf("Used lately" to late, "Your own" to mine) + KINDS.map { k -> k to rest.filter { it.kind == k } }
        }.filter { it.second.isNotEmpty() }
    }
    Column(Modifier.fillMaxSize()) {
        EuTopBar("Styles", back) { TextButton({ adding = true }, enabled = store.busy == null) { EuLabel("Add styles") } }
        val state = rememberLazyListState()
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), state) {
                item("top") {
                    Column(Modifier.widthIn(max = 720.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Now(store)
                        // (three made-up works with every field a style may write, so two styles are told apart: the library's first work may be a bare file)
                        Quiet("How it writes an article, a book and a chapter (made-up works):"); Preview(SAMPLES, store.style)
                        SearchField(q, { q = it }, "A name, a journal or a field")
                        if (q.isBlank()) Pick("Language", listOf("" to "the style's own") + languages(store), store.language, about = "The words a style writes itself: “and”, “pp.”, the months.") { store.takeLanguage(it) }
                    }
                }
                if (groups.isEmpty() && all.isNotEmpty()) item("none") { Quiet("None of the ${all.size} styles here has these words. “Add styles” takes in a .csl file, the kind Zotero's style list and journals offer.", Modifier.padding(16.dp).widthIn(max = 688.dp)) }
                for ((name, l) in groups) {
                    if (name.isNotEmpty()) item("g $name") { Text(name, Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(l, key = { it.id }) { s -> StyleRow(store, s, name in KINDS, { store.takeStyle(s.id) }, { go(Page.OwnStyle(s.id, it)) }) }
                }
                item("end") { Quiet("The styles and languages come from the Citation Style Language project (citationstyles.org), Creative Commons BY-SA 3.0, unchanged. Each names its makers in its file.", Modifier.padding(16.dp).widthIn(max = 688.dp)) }
            }
            SideBar(state)
        }
    }
    if (adding) Small("Add styles", null, {}, { adding = false }, dismiss = "Cancel") {
        Press("From a file", "A .csl file, from a journal or from Zotero's list of styles.") { adding = false; store.addStyle() }
        if (!store.side.phone) Press("From my Zotero", "Every style your Zotero has that is not here yet. Zotero's own files are only read.") { adding = false; store.stylesFromZotero() }
        Press("Make one of my own", "Start from “${store.style.label}” and change it.") { adding = false; go(Page.OwnStyle(store.style.id, false)) }
    }
}

private val KINDS = listOf("Name and year", "In footnotes", "By number", "Name and page", "By label", "Other")

@Composable
internal fun Press(title: String, about: String, act: () -> Unit) = Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, EuShapes.Card).clickable(onClick = act).padding(12.dp)) { Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface); QuietSelects(false) { Quiet(about) } }

@Composable
private fun StyleRow(store: Store, s: StyleAbout, /** Its kind stands above it already. */ grouped: Boolean, take: () -> Unit, change: (own: Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }; val on = store.style.id == s.id
    LayoutRow(Modifier.widthIn(max = 736.dp).fillMaxWidth().clickable(onClick = take).background(if (on) MaterialTheme.colorScheme.surfaceVariant else androidx.compose.ui.graphics.Color.Transparent).padding(start = 16.dp, end = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(s.title, style = MaterialTheme.typography.bodyMedium, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Quiet(listOf(if (grouped) "" else s.kind, s.fieldsSaid, when (s.where) { "mine" -> "made by you"; "added" -> "added"; else -> "" }).filter { it.isNotEmpty() }.dotted().ifEmpty { "Any field" })
        }
        Box {
            EuIconAction(EuIcons.More, "More for ${s.title}", { open = true }, tooltip = tip(store))
            com.eumeter.look.EuMenu(open, { open = false }) {
                @Composable fun m(t: String, act: () -> Unit) = EuMenuItem(text = { EuLabel(t) }, onClick = { open = false; act() })
                if (s.where == "mine") m("Change it") { change(true) }
                m("Make one of my own from it") { change(false) }
                m("Save as a .csl file") { store.exportStyle(s) }
                if (s.where.isNotEmpty()) EuMenuItem(text = { EuLabel("Delete", color = MaterialTheme.colorScheme.error) }, onClick = { open = false; store.removeStyle(s) })
            }
        }
    }
}

/** The languages by their names, those of the first people to use this first. */
internal fun languages(store: Store): List<Pair<String, String>> {
    val l = store.styles.languages; val first = listOf("en-US", "en-GB", "fr-FR", "de-DE", "ja-JP").filter { it in l }
    fun name(t: String) = java.util.Locale.forLanguageTag(t).getDisplayName(java.util.Locale.ENGLISH).replaceFirstChar { it.uppercase() }
    return first.map { it to name(it) } + (l - first.toSet()).map { it to name(it) }.sortedBy { it.second }
}

/** A journal article, a book and a chapter, made up and complete: what a style is shown on where the person's own works may lack what it writes. */
private val SAMPLES: List<Row> by lazy {
    fun who(vararg n: Pair<String, String>) = n.map { (f, g) -> mapOf("family" to f, "given" to g) }
    fun year(y: Int) = mapOf("date-parts" to listOf(listOf(y)))
    listOf(
        mapOf("id" to "sample-article", "type" to "article-journal", "title" to "Tidal memory in estuarine sediments", "author" to who("Okafor" to "Jide A.", "Lindqvist" to "Maja", "Haddad" to "Rania"),
            "container-title" to "Journal of Coastal Studies", "volume" to "41", "issue" to "3", "page" to "201-219", "issued" to year(2019), "DOI" to "10.5555/jcs.2019.0412"),
        mapOf("id" to "sample-book", "type" to "book", "title" to "The shape of the shore", "author" to who("Haddad" to "Rania"), "edition" to "2", "publisher" to "Marram Press", "publisher-place" to "Bergen", "issued" to year(2021)),
        mapOf("id" to "sample-chapter", "type" to "chapter", "title" to "Ledgers of the tide", "author" to who("Brandt" to "Eva", "Imai" to "Sota"), "editor" to who("Novak" to "Petra"),
            "container-title" to "Keeping accounts of water", "publisher" to "Marram Press", "publisher-place" to "Bergen", "page" to "55-78", "issued" to year(2022)),
    ).map { Row(com.eumeter.eureferences.Shelf.Item(it), com.eumeter.eureferences.About()) }
}

/** Works as a style writes them. */
@Composable
private fun Preview(l: List<Row>, hand: CslHand) = SelectionContainer {
    val c = remember(l, hand) { runCatching { hand.compose(l.map { listOf(CslHand.Said(it.work)) }, source = { w -> l.firstOrNull { it.work === w }?.item?.csl }) }.getOrNull() }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, EuShapes.Card).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (c == null) Quiet("This style cannot write these works.") else {
            if (hand.note) for (x in c.citations) Text(rich(x), style = MaterialTheme.typography.bodyMedium)
            else Text(buildAnnotatedString { for ((i, x) in c.citations.withIndex()) { if (i > 0) append("   "); append(rich(x)) } }, style = MaterialTheme.typography.bodyMedium)
            if (hand.note && hand.listed) Quiet("In the list")
            for ((_, e) in c.entries) Text(rich(e), style = MaterialTheme.typography.bodyMedium)
        }
        if (!hand.listed) Quiet("This style has no list of works.")
    }
}

// ── one of the person's own ──────────────────────────────────────────────

/** [id] changed ([own]: it is the person's), or a new one made from it. What is chosen is seen on the person's works at once; nothing is kept until it is saved. */
@Composable
internal fun OwnStyleScreen(store: Store, id: String, own: Boolean, changed: (Boolean) -> Unit, back: () -> Unit, saved: () -> Unit) {
    val start = remember(id) { runCatching { store.styles.hand(id) }.getOrNull() }
    if (start == null) { Column { EuTopBar("A style of your own", back); Quiet("This style cannot be read.", Modifier.padding(16.dp)) }; return }
    // (half changed when the program ended: as it stood, also where its text does not read yet)
    val half = remember(id) { store.styling?.takeIf { it.id == id && it.own == own } }; val halfRoot = remember(id) { half?.let { runCatching { CslStyle.parse(it.text).root } } }
    val edit = remember(id) { StyleEdit(halfRoot?.getOrNull() ?: start.style.root) }
    var title by remember(id) { mutableStateOf(half?.title ?: if (own) start.label else "My ${start.label}") }
    var turn by remember { mutableStateOf(0) }; var typed by remember { mutableStateOf(half?.text?.takeIf { halfRoot?.isFailure == true }) }; var wrong by remember { mutableStateOf(halfRoot?.exceptionOrNull()?.message) }; var open by remember { mutableStateOf(typed != null) }; var touched by remember { mutableStateOf(half != null) }
    var editNow by remember { mutableStateOf(edit) }
    fun set(act: StyleEdit.() -> Unit) { editNow.act(); typed = null; wrong = null; turn++; touched = true; changed(true) }
    LaunchedEffect(turn, typed, title, touched) { if (touched) { changed(true); store.styling = Store.Styling(id, own, title, typed ?: editNow.xml()) } }
    val made = remember(turn, store.language) { runCatching { store.styles.of(id, CslStyle.of(editNow.root), store.language) } }
    val works = remember(store.rows) { store.rows.distinctBy { it.type }.take(3) + store.rows.filter { it.work.authors.size > 2 }.take(1) }.distinct().take(4)
    val phone = store.side.phone
    Column(Modifier.fillMaxSize()) {
        EuTopBar(if (own) "Change a style" else "A style of your own", back) { FilledTonalButton({ store.keepStyle(if (own) id else null, title.trim(), editNow, saved) }, enabled = title.isNotBlank() && wrong == null && made.isSuccess && store.busy == null) { EuLabel("Save") } }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).widthIn(max = 720.dp).heightIn(max = if (phone) 230.dp else 260.dp).verticalScroll(rememberScrollState())) {
            made.onSuccess { h -> Preview(works, h) }
            if (works.isEmpty()) Quiet("With works in your library you see here how it writes them.")
        }
        Sheet(8) {
            Now(store); turn
            Line(title, { title = it; touched = true; changed(true) }, "Its name", {}, first = false)
            val e = editNow
            @Composable fun <T> c(label: String, value: T, options: List<Pair<T, String>>, unset: T? = null, about: String? = null, on: StyleEdit.(T) -> Unit) =
                Pick(label, (if (options.none { it.first == value }) listOf(value to (if (value == unset || unset == null) "as it came" else "$value")) else emptyList()) + options, value, about = about) { v -> if (v != value) set { on(v) } }
            EuSection("In the ${if (start.note) "notes" else "text"}")
            if (start.numeric) c("Numbers", e.numbers, listOf("SQUARE" to "[1]", "ROUND" to "(1)", "SUPERSCRIPT" to "raised ¹"), "") { numbers = it }
            else {
                c("How many names", e.namesInText, NAMES) { namesInText = it }
                c("Before the last name", e.andInText, AND, "") { andInText = it }
            }
            HorizontalDivider()
            EuSection("In the list")
            c("How many names", e.namesInList, NAMES) { namesInList = it }
            c("Before the last name", e.andInList, AND, "") { andInList = it }
            c("First names", e.firstNames, listOf("full" to "Jane Ann", ". " to "J. A.", "." to "J.A.", "-" to "JA"), "") { firstNames = it }
            // (the long line is not punctuation of ours: it is what the style then prints in place of the names, the three-em dash of
            // CSL's subsequent-author-substitute, StyleEdit.kt; shown so the person sees what they choose)
            c("The same authors again", e.dashes, listOf(false to "names each time", true to "a line ———")) { dashes = it }
            c("Capitals in titles", e.capitals, listOf("kept" to "as typed", "sentence" to "First word only", "title" to "Every Main Word"), "") { capitals = it }
            c("Titles in quotation marks", e.quotes, YESNO, "") { quotes = it }
            c("Journals and books in italics", e.italics, YESNO, "") { italics = it }
            c("Date", e.dates, if (e.dates == "year") listOf("year" to "the year alone") else listOf("whole" to "whole, where there is one", "year" to "the year alone")) { dates = it }
            c("DOI", e.doi, SHOWN) { doi = it }
            c("Web address", e.url, SHOWN) { url = it }
            c("Order", e.order, (if (e.order == "style") listOf("style" to "as it came") else emptyList()) + listOf("names" to "by name", "year" to "the newest first", "cited" to "as cited")) { order = it }
            c("Lines after the first set in", e.hanging, listOf(true to "yes", false to "no")) { hanging = it }
            HorizontalDivider()
            TextButton({ open = !open }) { EuLabel(if (open) "Close the style's own text" else "The style's own text (CSL)…") }
            if (open) {
                val text = typed ?: remember(turn) { editNow.xml() }
                Quiet("Everything a style can do is in its text. The choices above follow what you write here. The language is described at citationstyles.org.")
                wrong?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) } }
                EuOutlinedTextField(text, { t ->
                    typed = t; touched = true; changed(true)
                    try { val s = CslStyle.parse(t); wrong = null; editNow = StyleEdit(s.root); turn++ } catch (x: XmlTree.Bad) { wrong = x.message?.replaceFirstChar { it.uppercase() } }
                }, Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 560.dp), textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), isError = wrong != null)
            }
        }
    }
}

private val YESNO = listOf("yes" to "yes", "no" to "no")
private val SHOWN = listOf(true to "shown", false to "left out")
private val AND = listOf("text" to "and", "symbol" to "&", "none" to "nothing")
private val NAMES = listOf((0 to 0) to "all of them", (2 to 1) to "1, then et al.", (3 to 1) to "up to 2, else 1 et al.", (4 to 1) to "up to 3, else 1 et al.", (4 to 3) to "up to 3, then et al.", (6 to 1) to "up to 5, else 1 et al.", (7 to 3) to "up to 6, else 3 et al.", (7 to 6) to "up to 6, then et al.", (11 to 10) to "up to 10, then et al.", (21 to 19) to "up to 20, else 19 et al.")

// ── a citation with its places ───────────────────────────────────────────

/** CSL's names for places in a work, as people say them; the usual ones first. */
internal val PLACES = listOf("page" to "page", "chapter" to "chapter", "section" to "section", "paragraph" to "paragraph", "figure" to "figure", "table" to "table", "note" to "note", "volume" to "volume", "part" to "part", "line" to "line", "verse" to "verse", "book" to "book", "column" to "column", "folio" to "folio", "issue" to "issue", "opus" to "opus",
    "act" to "act", "scene" to "scene", "canon" to "canon", "article-locator" to "article", "rule" to "rule", "title-locator" to "title", "algorithm" to "algorithm", "equation" to "equation", "appendix" to "appendix", "supplement" to "supplement", "timestamp" to "time", "elocation" to "e-location", "sub-verbo" to "under the word")

private class Place1(val row: Row) { var label by mutableStateOf("page"); var at by mutableStateOf(""); var before by mutableStateOf(""); var after by mutableStateOf(""); var nameless by mutableStateOf(false) }

/** One citation of one or several works, each with a page or another place, words around it, its names left out; seen as it is made, and copied. */
@Composable
internal fun CiteScreen(store: Store, ids: List<String>, back: () -> Unit) {
    val l = remember(ids) { mutableStateListOf<Place1>().also { m -> ids.mapNotNull { store.row(it) }.forEach { m += Place1(it) } } }
    var more by remember { mutableStateOf(false) }
    val r = store.cited(l.map { CslHand.Said(it.row.work, it.at.trim(), it.label, if (it.before.isBlank()) "" else it.before.trim() + " ", it.after.trim(), it.nameless) })
    Column(Modifier.fillMaxSize()) {
        EuTopBar("Cite", back) { FilledTonalButton({ store.copy(r, "Citation") }, enabled = !r.isEmpty) { Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); EuLabel("Copy") } }
        Sheet(12) {
            SelectionContainer { Text(if (r.isEmpty) AnnotatedString("Nothing to show in this style: give a page, or leave the names in.") else rich(r), Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, EuShapes.Card).padding(12.dp), style = MaterialTheme.typography.bodyLarge) }
            StylePick(store)
            for (p in l.toList()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HorizontalDivider()
                LayoutRow(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 4.dp)) { Text(p.row.work.title.ifEmpty { "Untitled" }, style = MaterialTheme.typography.bodyMedium); Quiet(listOfNotNull(p.row.work.authors.take(3).joinToString(", ") { it.family }.ifEmpty { null }, p.row.work.year?.toString()).dotted()) }
                    if (l.size > 1) EuIconAction(EuIcons.Close, "Leave this work out", { l.remove(p) }, tooltip = tip(store))
                }
                Pick("Place", PLACES, p.label) { p.label = it }
                Line(p.at, { p.at = it }, "Which, such as 14 or 14-16", {}, first = p === l.firstOrNull() && !store.side.phone)
                LayoutRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Line(p.before, { p.before = it }, "Before, such as see", {}, Modifier.weight(1f), first = false); Line(p.after, { p.after = it }, "After", {}, Modifier.weight(1f), first = false) }
                Tick("Leave the names out: they stand in my sentence", p.nameless) { p.nameless = it }
            }
            HorizontalDivider()
            TextButton({ more = true }) { EuLabel("Add another work") }
        }
    }
    if (more) WorkPick(store, "Cite another work", l.map { it.row.id }.toSet(), { more = false }) { id -> more = false; store.row(id)?.let { l += Place1(it) } }
}
