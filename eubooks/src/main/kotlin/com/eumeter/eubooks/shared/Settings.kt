package com.eumeter.eubooks

import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.eumeter.look.EuSelectable
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuNavRow
import com.eumeter.look.EuSetting
import com.eumeter.look.EuSettingAnchor
import com.eumeter.look.EuSettingsGroup
import com.eumeter.look.EuSettingsPages
import com.eumeter.look.EuSettingsState
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuThemeRow
import com.eumeter.look.EuTonesRow
import kotlinx.coroutines.launch

/** The few glyphs Material's core set lacks (outlined shapes on the 24 grid). */
internal object BookGlyphs {
    private fun glyph(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()
    val Bookmark by lazy { glyph("Bookmark", "M17,3H7c-1.1,0 -2,0.9 -2,2v16l7,-3 7,3V5c0,-1.1 -0.9,-2 -2,-2zM17,18l-5,-2.18L7,18V5h10v13z") }
    val Bookmarked by lazy { glyph("Bookmarked", "M17,3H7c-1.1,0 -2,0.9 -2,2v16l7,-3 7,3V5c0,-1.1 -0.9,-2 -2,-2z") }
    val Larger by lazy { glyph("Larger", "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14zM12,10h-2v2H9v-2H7V9h2V7h1v2h2v1z") }
    val Devices by lazy { glyph("Devices", "M4,6h18V4H4c-1.1,0 -2,0.9 -2,2v11H0v3h14v-3H4V6zM23,8h-6c-0.55,0 -1,0.45 -1,1v10c0,0.55 0.45,1 1,1h6c0.55,0 1,-0.45 1,-1V9c0,-0.55 -0.45,-1 -1,-1zM22,17h-4v-7h4v7z") }
    val Contrast by lazy { glyph("Contrast", "M12,22c5.52,0 10,-4.48 10,-10S17.52,2 12,2 2,6.48 2,12s4.48,10 10,10zM13,4.07c3.94,0.49 7,3.85 7,7.93s-3.05,7.44 -7,7.93V4.07z") }
    val Quote by lazy { glyph("Quote", "M6,17h3l2,-4V7H5v6h3zM14,17h3l2,-4V7h-6v6h3z") }
    val Words by lazy { glyph("Words", "M2.5,4v3h5v12h3V7h5V4h-13zM21.5,9h-9v3h3v7h3v-7h3V9z") }
}

/**
 * A LINE OF CHIPS THAT NEVER HIDES ONE UNSAID (the second walk: "Newest first" was off the right edge of All highlights,
 * Paper after Sepia and Scroll in the View sheet, with nothing to say there was more). Where there is room to spare (a
 * computer's window) the chips go on to a next line. On a phone they stay on one line that moves sideways, so the head
 * of a list does not grow, and wherever chips lie beyond an edge that edge carries a small mark, which also moves the
 * line on when pressed. Every row of chips in eubooks is this.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ChipLine(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val host = LocalHost.current
    if (host.pointer) { androidx.compose.foundation.layout.FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }; return }
    val scroll = rememberScrollState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth()) {
        Row(Modifier.horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { content() }
        @Composable fun more(onward: Boolean) = Box(Modifier.align(if (onward) Alignment.CenterEnd else Alignment.CenterStart).size(22.dp, 32.dp).background(colors.surfaceVariant, MaterialTheme.shapes.small)
            .clickable(onClickLabel = if (onward) "More choices" else "The choices before") { scope.launch { scroll.animateScrollTo((scroll.value + (if (onward) 1 else -1) * scroll.viewportSize * 2 / 3).coerceIn(0, scroll.maxValue)) } }
            .drawBehind {
                // a small arrowhead, pointing where more lies
                val w = size.width; val h = size.height; val d = 4.dp.toPx(); val x = w / 2 + (if (onward) -d / 2 else d / 2); val to = if (onward) d else -d
                drawLine(colors.onSurfaceVariant, androidx.compose.ui.geometry.Offset(x, h / 2 - d), androidx.compose.ui.geometry.Offset(x + to, h / 2), 1.6.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(colors.onSurfaceVariant, androidx.compose.ui.geometry.Offset(x + to, h / 2), androidx.compose.ui.geometry.Offset(x, h / 2 + d), 1.6.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
            })
        if (scroll.canScrollForward) more(true)
        if (scroll.canScrollBackward) more(false)
    }
}

/** One of a few, as chips in a line ([ChipLine]): the family's theme row, for any choice. */
@Composable
internal fun <T> PickRow(label: String, options: List<T>, chosen: T, name: (T) -> String, onPick: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        ChipLine { for (o in options) FilterChip(selected = o == chosen, onClick = { onPick(o) }, label = { EuLabel(name(o)) }) }
    }
}

/** A row of colours to choose one from. */
@Composable
private fun Swatches(label: String, colours: List<Long>, chosen: Long, onPick: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (c in colours) Box(Modifier.size(if (c == chosen) 36.dp else 30.dp).background(Color(c), androidx.compose.foundation.shape.CircleShape)
                .border(if (c == chosen) 2.dp else 1.dp, if (c == chosen) colors.onSurface else colors.outline, androidx.compose.foundation.shape.CircleShape)
                .clickable(onClickLabel = label) { onPick(c) })
        }
    }
}

/**
 * VIEW: how a book's page is set, its paper, its light, what stands in its margins, how it turns. The same rows under
 * "View" in a book and in Settings › Reading. Every change shows at once: in the sample here and on the page behind.
 * [fixed]: the open book is pictures of pages (a comic, a PDF's own pages): the rows about text are left out.
 */
@Composable
internal fun ReadingRows(store: Store, beforeTurn: () -> Unit = {}, fixed: Boolean = false, /** Two lines set as the page will be: shown where no page is in sight (Settings); in a book the page itself shows it. */ sample: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val host = LocalHost.current
    val view = store.view
    val faces = remember { host.typefaces() }
    val look = view.look(colors)
    var naming by remember { mutableStateOf(false) }

    // sets of everything below, by a name of the person's own
    EuSettingAnchor("Saved views") {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text("Saved views", style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                for (n in view.presets) FilterChip(selected = view.isPreset(n), onClick = { beforeTurn(); view.usePreset(n) }, label = { EuLabel(n) })
                androidx.compose.material3.AssistChip(onClick = { naming = true }, label = { EuLabel("Save this view") })
                view.presets.firstOrNull { view.isPreset(it) }?.let { n -> TextButton(onClick = { view.removePreset(n) }) { EuLabel("Remove “$n”") } }
            }
            if (view.presets.isEmpty()) Quiet("Set the page as you like it below, then save it under a name: one for the evening, one for the train.")
        }
    }
    if (!fixed) {
        EuSettingAnchor("Text size") {
            // the size as a number: to find the same one again, and to say it to someone
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Text size", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                Text("${store.textSize.toInt()}", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            Slider(store.textSize, { store.chooseTextSize(kotlin.math.round(it)) }, valueRange = 12f..40f)
        }
        // the page as it will be: the same paper, ink, typeface, weight and room
        if (sample) Surface(Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = MaterialTheme.shapes.medium, color = look.paper, border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant)) {
            Column(Modifier.padding(horizontal = (14 * store.sides.times).dp, vertical = 12.dp)) {
                for ((i, words) in listOf("The lantern was lit at four, an hour before it was needed, out of habit and not out of fear.",
                    "By the second winter the orchard had taught them what the first had only hinted at.").withIndex()) {
                    if (i > 0) Spacer(Modifier.height((store.textSize * 0.55f * view.paraGap.times).dp))
                    Text(words, Modifier.fillMaxWidth(), color = look.ink, fontSize = store.textSize.sp, lineHeight = store.leading.em.em, textAlign = if (store.justify) TextAlign.Justify else TextAlign.Start,
                        fontFamily = view.family(faces), fontWeight = androidx.compose.ui.text.font.FontWeight(view.weight.weight),
                        style = androidx.compose.ui.text.TextStyle(textIndent = androidx.compose.ui.text.style.TextIndent(firstLine = (store.textSize * view.indent.em).sp)))
                }
            }
        }
        EuSettingAnchor("Typeface") { PickRow("Typeface", faces, faces.firstOrNull { it.key == view.face } ?: faces.first(), { it.label }) { view.chooseFace(it.key) } }
        EuSettingAnchor("Weight") { PickRow("Weight", Weight.entries, view.weight, { it.label }) { view.chooseWeight(it) } }
        EuSettingAnchor("Room between lines") { PickRow("Room between lines", Leading.entries, store.leading, { it.label }) { store.chooseLeading(it) } }
        EuSettingAnchor("Room between paragraphs") { PickRow("Room between paragraphs", ParaGap.entries, view.paraGap, { it.label }) { view.chooseParaGap(it) } }
        EuSettingAnchor("First line set in") { PickRow("First line set in", Indent.entries, view.indent, { it.label }) { view.chooseIndent(it) } }
        EuSettingAnchor("Margins") { PickRow("Margins", Sides.entries, store.sides, { it.label }) { store.chooseSides(it) } }
        EuSettingAnchor("Line length") {
            PickRow("Line length", Measure.entries, view.measure, { it.label }) { view.chooseMeasure(it) }
            Quiet("On a wide window or a tablet: the text keeps to the middle and the lines stay short enough to read. As a book: about 65 letters a line, whatever the size.")
        }
        EuSettingAnchor("Straight right edge") { EuSwitchRow("Straight right edge", store.justify, { store.chooseJustify(it) }) }
        if (host.hyphenates) EuSettingAnchor("Break long words") { EuSwitchRow("Break long words", view.hyphens, { view.chooseHyphens(it) }, about = "At a line's end, where the word allows: evener lines, most of all with a straight right edge.") }
    }
    EuSettingAnchor("Paper") {
        PickRow("Paper", Paper.entries, view.paper, { it.label }) { view.choosePaper(it) }
        if (view.paper == Paper.OWN) {
            Swatches("Paper colour", OWN_PAPERS, view.ownPaper) { view.chooseOwn(it, view.ownInk) }
            Swatches("Ink colour", OWN_INKS, view.ownInk) { view.chooseOwn(view.ownPaper, it) }
        }
    }
    EuSettingAnchor("Page turn") { PickRow("Page turn", TurnStyle.entries, store.turn, { it.label }) { beforeTurn(); store.chooseTurn(it) } }

    EuSettingAnchor("Dim the page") {
        Text("Dim the page", style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
        Slider(view.dim, { view.chooseDim(it) }, valueRange = 0f..0.8f)
        Quiet(if (host.ownsBrightness) "Darker than the screen's lowest, for reading in the dark." else "Darker than the screen's lowest. The screen's own brightness is your computer's to set.")
    }
    EuSettingAnchor("Warmth") {
        Text("Warmth", style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
        Slider(view.warmth, { view.chooseWarmth(it) }, valueRange = 0f..0.6f)
        Quiet("Takes the blue out of the page. It shows most on a light paper.")
    }
    if (host.ownsBrightness) EuSettingAnchor("Screen brightness in a book") {
        Text("Screen brightness in a book", style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(if (view.brightness < 0f) 0.5f else view.brightness, { view.chooseBrightness(it) }, Modifier.weight(1f), valueRange = 0.01f..1f)
            TextButton(onClick = { view.chooseBrightness(-1f) }, enabled = view.brightness >= 0f) { EuLabel("As the phone") }
        }
        Quiet(if (view.brightness < 0f) "As the phone sets it." else "Only while a book is open in eubooks. The phone's own setting is not changed.")
    }
    if (host.keepsAwake) EuSettingAnchor("Keep the screen on") { EuSwitchRow("Keep the screen on", view.keepAwake, { view.chooseKeepAwake(it) }, about = "While a book is open.") }
    if (host.hasVolumeKeys) EuSettingAnchor("Volume keys turn pages") { EuSwitchRow("Volume keys turn pages", view.volumeTurns, { view.chooseVolumeTurns(it) }, about = "While a book is open: the lower key goes on, the upper one back, a page a press. Off: they are the volume's.") }

    EuSettingAnchor("Shown while reading") {
        Text("Shown while reading", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
        Quiet("Small, in the page's margins. Each is yours to switch.")
        EuSwitchRow("The chapter's name", view.showChapter, { view.chooseShow("showChapter", it) })
        EuSwitchRow("The time", view.showClock, { view.chooseShow("showClock", it) }, about = if (com.eumeter.look.EuClock.hidden) "Not shown now: the time of day is hidden in the family's apps." else null)
        if (remember { host.battery() } != null) EuSwitchRow("The battery", view.showBattery, { view.chooseShow("showBattery", it) })
        EuSwitchRow("The printed page's number", view.showPrinted, { view.chooseShow("showPrinted", it) }, about = "Where the book gives them.")
        EuSwitchRow("The page of the chapter", view.showPageOf, { view.chooseShow("showPageOf", it) }, about = "As in “12 of 30”.")
        EuSwitchRow("How far through the book", view.showPercent, { view.chooseShow("showPercent", it) })
        EuSwitchRow("Time left in the chapter", view.showTimeLeft, { view.chooseShow("showTimeLeft", it) }, about = "From how fast you are turning pages now; shown once a few pages have been read.")
    }

    if (naming) {
        var name by remember { mutableStateOf("") }
        // the field has the keys from the moment the box opens (it had them only after a click on it, and letters typed
        // straight away, or in the instant after that click, went nowhere: "vening")
        val field = remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.compose.runtime.LaunchedEffect(Unit) { repeat(2) { androidx.compose.runtime.withFrameNanos { } }; runCatching { field.requestFocus() } }
        com.eumeter.look.EuFieldBox({ naming = false }, "Save this view",
            content = { androidx.compose.material3.OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().focusRequester(field), singleLine = true, label = { Text("A name for it") }) },
            confirmButton = { androidx.compose.material3.FilledTonalButton(onClick = { view.savePreset(name); naming = false }, enabled = name.isNotBlank()) { EuLabel("Save") } },
            dismissButton = { TextButton(onClick = { naming = false }) { EuLabel("Cancel") } })
    }
}

/** eubooks' settings, on the family's settings pages (eu-look EuSettings): grouped, with a search. */
@Composable
internal fun BooksSettings(store: Store, pages: EuSettingsState, onClose: () -> Unit, onKindle: () -> Unit, onAgain: (() -> Unit)? = null) {
    val host = LocalHost.current
    val back = { if (!pages.back()) onClose() }
    host.Back(true, back)
    val groups = listOf(
        EuSettingsGroup("reading", "Reading", "Type, paper, light, what the margins show and how a page turns.", BookGlyphs.Words,
            listOf(EuSetting("Saved views", "preset profile named"), EuSetting("Text size", "font bigger smaller letters"), EuSetting("Typeface", "font serif sans"), EuSetting("Weight", "bold light heavier"),
                EuSetting("Room between lines", "line spacing leading"), EuSetting("Room between paragraphs", "paragraph spacing gap"), EuSetting("First line set in", "indent paragraph"),
                EuSetting("Margins", "sides width"), EuSetting("Line length", "column width narrow wide tablet"), EuSetting("Straight right edge", "justify justified align"),
                EuSetting("Paper", "theme sepia black light dark colours background ink"), EuSetting("Page turn", "curl slide fade scroll none animation"),
                EuSetting("Dim the page", "brightness dark night"), EuSetting("Warmth", "night light blue amber"), EuSetting("Shown while reading", "clock time battery progress percent page chapter"),
                EuSetting("Highlight colour", "yellow blue pink orange marker"))) {
            ReadingRows(store)
            EuSettingAnchor("Highlight colour") { PickRow("Highlight colour", Mark.entries, store.lastMark, { it.label }) { store.chooseMark(it) } }
            Quiet("The colour a new highlight takes. It follows the one you used last.")
        },
        EuSettingsGroup("look", "Look", "Dark or light, and the tones.", BookGlyphs.Contrast,
            listOf(EuSetting("Theme", "dark light appearance night"), EuSetting("Tones", "colour tide warm"))) {
            EuSettingAnchor("Theme") { EuThemeRow(device = host.device) }
            EuSettingAnchor("Tones") { EuTonesRow() }
        },
        EuSettingsGroup("library", "Library", "The order of your books, and where they are kept.", EuIcons.GridView,
            listOf(EuSetting("Order", "sort last read newest"), EuSetting("Where your books are", "folder files backup"), EuSetting("Look up", "dictionary define meaning other app internet"), EuSetting("Start again", "empty library blank fresh reset clear delete all"))) {
            EuSettingAnchor("Order") { PickRow("Order", ShelfOrder.entries, store.order, { it.label }) { store.chooseOrder(it) } }
            Spacer(Modifier.height(8.dp))
            EuSettingAnchor("Where your books are") {
                Text("Where your books are", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                if (host.pointer) {
                    Quiet("In ${host.libraryDir.path}. A book put there by any program is in the library. eubooks never changes a book's file.")
                    TextButton(onClick = { host.libraryDir.mkdirs(); host.showFolder(host.libraryDir) }) { Text("Open the folder") }
                } else Quiet("Inside eubooks on this phone, as copies: the files you added stay where they were. eubooks never changes a book's file.")
            }
            Spacer(Modifier.height(8.dp))
            // what the person agreed to hand a book's words to (HandOver.kt), and the way to take that back
            EuSettingAnchor("Look up") {
                Text("Look up", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                val agreed = host.handOver.agreedTo()
                if (agreed.isEmpty()) Quiet("eubooks itself never goes on the internet. Where Look up would open another app, it asks you first, naming the app.")
                for ((kind, app) in agreed) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Quiet("$kind opens $app without asking, as you said. That app may use the internet; eubooks itself never does.") }
                    TextButton(onClick = { host.handOver.forget(kind) }) { EuLabel("Ask again") }
                }
            }
            if (onAgain != null) { Spacer(Modifier.height(8.dp)); EuSettingAnchor("Start again") { StartAgainRow(store, onAgain) } }
        },
        EuSettingsGroup("devices", "Your devices", "Books, highlights and places on all of them.", BookGlyphs.Devices,
            listOf(EuSetting("Keep your books on all your devices", "sync eusync carry cloud share phone computer"))) {
            EuSettingAnchor("Keep your books on all your devices") { Between(store) }
        },
        EuSettingsGroup("kindle", "Kindle", "Highlights and notes from your Kindle life.", EuIcons.Into,
            listOf(EuSetting("Bring your Kindle", "amazon import highlights notebook clippings all books at once website helper")) +
                (if (host.doorDir != null) listOf(EuSetting("Keep looking for Kindle files", "downloads folder exports e-reader usb watch")) else emptyList())) {
            EuSettingAnchor("Bring your Kindle") { EuNavRow("Bring your Kindle", onKindle, about = "Every way to bring your highlights over, and what has come.") }
            // the one standing setting (computer): everything else on the Kindle page happens only while that page is open
            if (host.doorDir != null) EuSettingAnchor("Keep looking for Kindle files") {
                EuSwitchRow("Keep looking for Kindle files", store.kindleWatch, { store.chooseKindleWatch(it) },
                    about = "Downloads and a connected Kindle e-reader are looked at all the time eubooks is open, not only on the Bring your Kindle page. Only Kindle's notes are taken, nothing else.")
            }
        },
    )
    EuSettingsPages(groups, pages, onBack = back)
}

/** The one way to begin anew ([StartAgain]): what it does in a sentence, a button, asked once. */
@Composable
private fun StartAgainRow(store: Store, onAgain: () -> Unit) {
    val host = LocalHost.current; var asking by remember { mutableStateOf(false) }
    Text("Start again", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    val all = "Books, highlights, places and collections leave eubooks on " + (if (store.carrying) "all your devices" else "this ${host.device}, and on no other") + "; what is here is set aside in a dated folder in your library's folder, not deleted."
    Quiet(all)
    androidx.compose.material3.FilledTonalButton(onClick = { asking = true }) { EuLabel("Start again with an empty library") }
    if (asking) com.eumeter.look.EuConfirm(title = "Start again with an empty library?", confirm = "Start again", destructive = true, text = all +
        (if (store.carrying) " Each of your other devices does the same when eusync next reaches it. One whose eubooks is not up to date keeps what it has until it is." else ""),
        onConfirm = { asking = false; onAgain() }, onDismiss = { asking = false })
}

@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier) = SelectionContainer {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The library's folder is empty or not there, though books stood in it (core BookCarry): said, and the person says what it means. */
@Composable
internal fun LibraryAway(store: Store, modifier: Modifier = Modifier) {
    val host = LocalHost.current; val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(modifier) {
        SelectionContainer { Text((when { store.between?.emptied == true -> "There is no book in your library's folder any more"; host.libraryDir.isDirectory -> "The folder that is your library now is not the one your books stood in"; else -> "Your library's folder is not there just now" }) + ": ${host.libraryDir.path}. " +
            (if (store.between?.emptied == true) "Add one, or bring yours here again. " else "If it is on a disk or a network folder that is away, your books are back when it is. ") + "Until then books are not carried between this ${host.device} and your others: nothing is taken off there, and nothing is brought here.", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium) }
        androidx.compose.material3.FilledTonalButton(onClick = { scope.launch(kotlinx.coroutines.Dispatchers.IO) { store.bringAll() } }) { EuLabel("Bring my books here again") }
    }
}

/** The switch that lets eusync carry the books, and how they stand between the devices. */
@Composable
internal fun Between(store: Store) {
    val host = LocalHost.current
    val colors = MaterialTheme.colorScheme
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    if (!host.eusyncHere() && !store.carrying) {
        Quiet("eusync carries books between devices, and it isn't on this ${host.device}. With it here, the switch stands in this place.")
        return
    }
    EuSwitchRow("Keep your books on all your devices", store.carrying, { store.chooseCarrying(it) },
        about = "eusync carries your books, highlights, notes and the place you are at, on its next runs. Switch it on in eubooks on each device. eubooks itself never uses the internet.")
    val b = store.between
    if (!store.carrying) return
    if (b == null) { Quiet("Looking at your books…"); return }
    if (store.away) { LibraryAway(store); return }
    Text("${b.here} here" + if (b.coming.isEmpty()) "." else ", ${b.coming.size} on the way.", color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
    var unwanted by remember { mutableStateOf<com.eumeter.eubooks.core.BookCarry.Row?>(null) }
    b.shut?.let { why -> SelectionContainer { Text("Books that came can't be put into your library: $why (${host.libraryDir.path}). They wait here whole, and go in as soon as it can be written.", color = colors.onSurface, style = MaterialTheme.typography.bodyMedium) } }
    if (b.broken > 0) Quiet("${b.broken} came damaged and will come again.")
    for ((r, part) in b.coming.take(40)) Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        EuSelectable(Modifier.weight(1f)) { Text(r.title.ifBlank { r.name } + if (part > 0) " · $part%" else "", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
        TextButton(onClick = { unwanted = r }) { EuLabel("Not wanted") }
    }
    unwanted?.let { r ->
        com.eumeter.look.EuConfirm(title = "Take “${r.title.ifBlank { r.name }}” off all your devices?", confirm = "Off all devices", destructive = true,
            text = "Its file is not only not brought here: it leaves the library of every device that has it. Highlights and notes of it stay. To keep it there, leave it on its way.",
            onConfirm = { unwanted = null; scope.launch(kotlinx.coroutines.Dispatchers.IO) { store.dropComing(r.id) } }, onDismiss = { unwanted = null })
    }
    if (b.coming.size > 40) Quiet("and ${b.coming.size - 40} more")
    Quiet("“Not wanted” takes that book off all your devices. A book removed in eubooks goes from all of them too; its highlights stay.")
}
