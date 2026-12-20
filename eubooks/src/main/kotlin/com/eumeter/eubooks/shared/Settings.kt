package com.eumeter.eubooks

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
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
    val Words by lazy { glyph("Words", "M2.5,4v3h5v12h3V7h5V4h-13zM21.5,9h-9v3h3v7h3v-7h3V9z") }
}

/** One of a few, as chips in a row that scrolls: the family's theme row, for any choice. */
@Composable
internal fun <T> PickRow(label: String, options: List<T>, chosen: T, name: (T) -> String, onPick: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (o in options) FilterChip(selected = o == chosen, onClick = { onPick(o) }, label = { EuLabel(name(o)) })
        }
    }
}

/** How a book's page looks and turns: the same rows under "Aa" in a book and in Settings. */
@Composable
internal fun ReadingRows(store: Store, beforeTurn: () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    EuSettingAnchor("Text size") {
        Text("Text size", style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
        Slider(store.textSize, { store.chooseTextSize(it) }, valueRange = 12f..40f)
    }
    Surface(Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = MaterialTheme.shapes.medium, tonalElevation = 1.dp) {
        Text("It is a truth universally acknowledged, that a single man in possession of a good fortune, must be in want of a wife.",
            Modifier.padding(horizontal = (14 * store.sides.times).dp, vertical = 12.dp), color = colors.onBackground,
            fontSize = store.textSize.sp, lineHeight = store.leading.em.em, textAlign = if (store.justify) TextAlign.Justify else TextAlign.Start,
            fontFamily = if (store.sans) FontFamily.SansSerif else FontFamily.Serif)
    }
    EuSettingAnchor("Typeface") { PickRow("Typeface", listOf(false, true), store.sans, { if (it) "Sans serif" else "Serif" }) { store.chooseSans(it) } }
    EuSettingAnchor("Room between lines") { PickRow("Room between lines", Leading.entries, store.leading, { it.label }) { store.chooseLeading(it) } }
    EuSettingAnchor("Margins") { PickRow("Margins", Sides.entries, store.sides, { it.label }) { store.chooseSides(it) } }
    EuSettingAnchor("Straight right edge") { EuSwitchRow("Straight right edge", store.justify, { store.chooseJustify(it) }) }
    EuSettingAnchor("Page turn") { PickRow("Page turn", TurnStyle.entries, store.turn, { it.label }) { beforeTurn(); store.chooseTurn(it) } }
}

/** eubooks' settings, on the family's settings pages (eu-look EuSettings): grouped, with a search. */
@Composable
internal fun BooksSettings(store: Store, pages: EuSettingsState, onClose: () -> Unit, onKindle: () -> Unit) {
    val host = LocalHost.current
    val back = { if (!pages.back()) onClose() }
    host.Back(true, back)
    val groups = listOf(
        EuSettingsGroup("reading", "Reading", "Text, margins and how a page turns.", BookGlyphs.Words,
            listOf(EuSetting("Text size", "font bigger smaller letters"), EuSetting("Typeface", "font serif sans"), EuSetting("Room between lines", "line spacing leading"),
                EuSetting("Margins", "sides width"), EuSetting("Straight right edge", "justify justified align"), EuSetting("Page turn", "curl slide scroll none animation"),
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
            listOf(EuSetting("Order", "sort last read newest"), EuSetting("Where your books are", "folder files backup"))) {
            EuSettingAnchor("Order") { PickRow("Order", ShelfOrder.entries, store.order, { it.label }) { store.chooseOrder(it) } }
            Spacer(Modifier.height(8.dp))
            EuSettingAnchor("Where your books are") {
                Text("Where your books are", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                if (host.pointer) {
                    Quiet("In ${host.libraryDir.path}. A book put there by any program is in the library. eubooks never changes a book's file.")
                    TextButton(onClick = { host.libraryDir.mkdirs(); host.showFolder(host.libraryDir) }) { Text("Open the folder") }
                } else Quiet("Inside eubooks on this phone, as copies: the files you added stay where they were. eubooks never changes a book's file.")
            }
        },
        EuSettingsGroup("devices", "Your devices", "Books, highlights and places on all of them.", BookGlyphs.Devices,
            listOf(EuSetting("Keep your books on all your devices", "sync eusync carry cloud share phone computer"))) {
            EuSettingAnchor("Keep your books on all your devices") { Between(store) }
        },
        EuSettingsGroup("kindle", "Kindle", "Highlights and notes from your Kindle life.", EuIcons.Into,
            listOf(EuSetting("Bring your Kindle", "amazon import highlights notebook clippings"), EuSetting("All books at once", "browser helper notebook")) +
                (if (host.doorDir != null) listOf(EuSetting("Also look in Downloads", "folder exports")) else emptyList())) {
            EuSettingAnchor("Bring your Kindle") { EuNavRow("Bring your Kindle", onKindle, about = "The steps for where you read, and what has come over.") }
            EuSettingAnchor("All books at once") {
                EuSwitchRow("All books at once from Kindle in a browser", store.kindleAllAtOnce, { store.chooseKindleAllAtOnce(it) },
                    about = "A small helper you run yourself on your own notebook page. Its steps are on the Kindle page while this is on.")
            }
            if (host.doorDir != null) EuSettingAnchor("Also look in Downloads") {
                EuSwitchRow("Also look in Downloads", store.kindleDownloads, { store.chooseKindleDownloads(it) }, about = "Only files that are Kindle notes are taken.")
            }
        },
    )
    EuSettingsPages(groups, pages, onBack = back)
}

@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier) = SelectionContainer {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    Text("${b.here} here" + if (b.coming.isEmpty()) "." else ", ${b.coming.size} on the way.", color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
    if (b.broken > 0) Quiet("${b.broken} came damaged and will come again.")
    for ((r, part) in b.coming.take(40)) Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        SelectionContainer(Modifier.weight(1f)) { Text(r.title.ifBlank { r.name } + if (part > 0) " · $part%" else "", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
        TextButton(onClick = { scope.launch(kotlinx.coroutines.Dispatchers.IO) { store.dropComing(r.id) } }) { EuLabel("Not wanted") }
    }
    if (b.coming.size > 40) Quiet("and ${b.coming.size - 40} more")
    Quiet("“Not wanted” takes that book off all your devices. A book removed in eubooks goes from all of them too; its highlights stay.")
}
