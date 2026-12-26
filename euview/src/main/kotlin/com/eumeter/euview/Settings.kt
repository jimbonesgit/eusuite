package com.eumeter.euview

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import com.eumeter.ui.files.FileViewerPrefs

/**
 * EUVIEW'S SETTINGS (FILES_ROADMAP §5, "Customisation"): theme, accent,
 * text size, wrap for code and data, markdown reading width. Kept in
 * SharedPreferences on this device only. The viewer-facing part reaches the
 * shared viewers as [FileViewerPrefs]; theme and accent colour euview itself.
 */
// Dark first and the default (docs/FAMILY_UI.md §19); kept by name, so the order is free.
// The words are the family's (eu-look EuThemeChoice), not a copy of them.
enum class ThemeMode { DARK, LIGHT, SYSTEM;
    val label: String get() = choice.label
    val choice: com.eumeter.look.EuThemeChoice get() = com.eumeter.look.EuThemeChoice.valueOf(name)
}

/** An accent: its tone on the dark ground and on the light one. */
enum class Accent(val label: String, val dark: Color, val light: Color) {
    // eumeter's own amber first, and the default: the family reads as one (Jim, 2026-11-14).
    EUMETER("eumeter", Color(0xFFD4860A), Color(0xFF8A5500)),
    ORANGE("Orange", Color(0xFFFD5F3A), Color(0xFFC8431F)),
    AMBER("Amber", Color(0xFFFBB82E), Color(0xFFA06F06)),
    ROSE("Rose", Color(0xFFFF6B9A), Color(0xFFB8336A)),
    VIOLET("Violet", Color(0xFFB48CFF), Color(0xFF6E44C2)),
    BLUE("Blue", Color(0xFF6FA8FF), Color(0xFF2F5FB3)),
    TEAL("Teal", Color(0xFF3CCFC0), Color(0xFF0E7C72)),
    GREEN("Green", Color(0xFF86D98F), Color(0xFF2E7D32)),
}

enum class TextSize(val label: String, val scale: Float) { SMALL("Small", 0.88f), NORMAL("Normal", 1f), LARGE("Large", 1.2f) }

enum class ReadingWidth(val label: String, val width: Dp) { NARROW("Narrow", 560.dp), NORMAL("Normal", 720.dp), WIDE("Wide", 960.dp) }

data class EuviewSettings(
    val theme: ThemeMode = ThemeMode.DARK,
    val accent: Accent = Accent.EUMETER,
    val textSize: TextSize = TextSize.NORMAL,
    val wrapCode: Boolean = false,
    val readingWidth: ReadingWidth = ReadingWidth.NORMAL,
    /** Sound (and a video's sound) going on when euview is left, with lock-screen controls (Background.kt): asked once. */
    val backgroundPlay: BackgroundPlay = BackgroundPlay.UNASKED,
    /** A sound or video starts playing as the person opens it (never one put back after the system closed euview). */
    val playOnOpen: Boolean = true,
) {
    fun viewerPrefs() = FileViewerPrefs(textScale = textSize.scale, wrapCode = wrapCode, readingWidth = readingWidth.width)
}

/** The settings as Compose state, written through to SharedPreferences on every change. */
class SettingsStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("euview_settings", Context.MODE_PRIVATE)

    var current by mutableStateOf(load())
        private set

    fun update(change: (EuviewSettings) -> EuviewSettings) {
        val next = change(current)
        if (next == current) return
        current = next
        sp.edit()
            .putString(K_THEME, next.theme.name)
            .putString(K_ACCENT, next.accent.name)
            .putString(K_TEXT, next.textSize.name)
            .putBoolean(K_WRAP, next.wrapCode)
            .putString(K_WIDTH, next.readingWidth.name)
            .putString(K_BACKGROUND, next.backgroundPlay.name)
            .putBoolean(K_PLAY_ON_OPEN, next.playOnOpen)
            .apply()
    }

    private fun load(): EuviewSettings {
        val d = EuviewSettings()
        return EuviewSettings(
            theme = enumOr(sp.getString(K_THEME, null), d.theme),
            accent = enumOr(sp.getString(K_ACCENT, null), d.accent),
            textSize = enumOr(sp.getString(K_TEXT, null), d.textSize),
            wrapCode = sp.getBoolean(K_WRAP, d.wrapCode),
            readingWidth = enumOr(sp.getString(K_WIDTH, null), d.readingWidth),
            backgroundPlay = enumOr(sp.getString(K_BACKGROUND, null), d.backgroundPlay),
            playOnOpen = sp.getBoolean(K_PLAY_ON_OPEN, d.playOnOpen),
        )
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: fallback

    private companion object {
        const val K_THEME = "theme"
        const val K_ACCENT = "accent"
        const val K_TEXT = "text_size"
        const val K_WRAP = "wrap_code"
        const val K_WIDTH = "reading_width"
        const val K_BACKGROUND = "background_play"
        const val K_PLAY_ON_OPEN = "play_on_open"
    }
}

/**
 * euview's settings, reachable from inside a viewer: the book's gear changes the text size and theme
 * where the reading is (the same settings as the start screen's gear and the Settings page).
 */
class EuviewControls(
    val settings: SettingsStore,
    val openSettings: () -> Unit,
    /** The system's "save as" for [bytes] named [name]; [done] hears whether a copy was written (false: cancelled or failed). */
    val saveCopy: (name: String, mime: String, bytes: ByteArray, done: (Boolean) -> Unit) -> Unit = { _, _, _, done -> done(false) },
)

val LocalEuview = androidx.compose.runtime.staticCompositionLocalOf<EuviewControls?> { null }

/** The quick reading settings, in the family's gear: what the start screen's gear and a book's gear both hold. */
@Composable
fun EuviewGear(controls: EuviewControls, withWrap: Boolean) {
    val s = controls.settings.current
    com.eumeter.look.EuGearMenu(onOpenSettings = controls.openSettings) {
        if (withWrap) Switch("Wrap code and data", s.wrapCode) { v -> controls.settings.update { it.copy(wrapCode = v) } }
        Choice("Text size", TextSize.entries.map { it.label }, s.textSize.ordinal) { i -> controls.settings.update { it.copy(textSize = TextSize.entries[i]) } }
        Theme(s.theme.choice) { c -> controls.settings.update { it.copy(theme = ThemeMode.valueOf(c.name)) } }
    }
}

/**
 * SETTINGS, ORGANISED (FAM-6, eu-look EuSettings; 2026-12-06): three groups
 * under a search, each its own page, as euweather and eufiles have them.
 * Every section and row is the one that stood in the single column before:
 * none removed, none renamed, none with another default. Back steps out of
 * a group's page (or a search) first, then leaves the settings.
 */
@Composable
fun SettingsScreen(store: SettingsStore, dark: Boolean, onBack: () -> Unit, modifier: Modifier = Modifier, library: Library? = null) {
    val s = store.current
    val pages = com.eumeter.look.rememberEuSettingsState()
    // composed inside the settings, so it is asked before the Back that closes them (ViewActivity)
    androidx.activity.compose.BackHandler(enabled = pages.open != null || pages.query.isNotEmpty()) { pages.back() }
    val gap = @Composable { androidx.compose.foundation.layout.Spacer(Modifier.height(20.dp)) }
    val groups = listOf(
        com.eumeter.look.EuSettingsGroup(
            "look", "Look", "Dark or light, tones, the accent colour.", SettingsGlyphs.Look,
            listOf(
                com.eumeter.look.EuSetting("Theme", "dark light system appearance tones"),
                com.eumeter.look.EuSetting("Accent", "colour color amber"),
            ),
        ) {
            com.eumeter.look.EuSettingAnchor("Theme") {
                // the family's one theme control (eu-look): its own heading "Theme", Dark, Light, As the device
                com.eumeter.look.EuThemeRow(s.theme.choice, { c -> store.update { it.copy(theme = ThemeMode.valueOf(c.name)) } })
                com.eumeter.look.EuTonesRow()
            }
            gap()
            com.eumeter.look.EuSettingAnchor("Accent") {
                Section("Accent") {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Accent.entries.forEach { a ->
                            val chosen = a == s.accent
                            Box(
                                Modifier.size(36.dp)
                                    .then(if (chosen) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                    .padding(4.dp)
                                    .background(if (dark) a.dark else a.light, CircleShape)
                                    .selectable(selected = chosen, role = androidx.compose.ui.semantics.Role.RadioButton) { store.update { it.copy(accent = a) } }
                                    .semantics { contentDescription = a.label + " accent" },
                            )
                        }
                    }
                }
            }
        },
        com.eumeter.look.EuSettingsGroup(
            "reading", "Reading", "Text size, wrapping long lines, how wide a page reads.", Icons.AutoMirrored.Outlined.List,
            listOf(
                com.eumeter.look.EuSetting("Text size", "font bigger smaller large small"),
                com.eumeter.look.EuSetting("Wrap long lines in code and data", "wrap code csv json"),
                com.eumeter.look.EuSetting("Reading width (markdown)", "narrow wide column notes"),
            ),
        ) {
            com.eumeter.look.EuSettingAnchor("Text size") {
                Section("Text size") {
                    Chips(TextSize.entries, s.textSize, { it.label }) { v -> store.update { it.copy(textSize = v) } }
                    Text(
                        // the sample line is euview's own (eumeter's is "know thyself"; Jim, 2026-11-26)
                        com.eumeter.common.EuApps.EUVIEW.motto.replaceFirstChar { it.uppercase() } + ".",
                        style = MaterialTheme.typography.bodyLarge.let { st -> st.copy(fontSize = st.fontSize * s.textSize.scale) },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            gap()
            com.eumeter.look.EuSettingAnchor("Wrap long lines in code and data") {
                EuSwitchRow(
                    "Wrap long lines in code and data", s.wrapCode, { v -> store.update { it.copy(wrapCode = v) } },
                    Modifier.widthIn(max = 720.dp), about = "Plain text always opens wrapped.",
                )
            }
            gap()
            com.eumeter.look.EuSettingAnchor("Reading width (markdown)") {
                Section("Reading width (markdown)") {
                    Chips(ReadingWidth.entries, s.readingWidth, { it.label }) { v -> store.update { it.copy(readingWidth = v) } }
                }
            }
        },
        com.eumeter.look.EuSettingsGroup(
            "opening", "Opening and playing", "What plays by itself, playing in the background" + (if (library != null) ", recent files." else "."), PlayerGlyphs.Play,
            listOfNotNull(
                com.eumeter.look.EuSetting("Play as soon as it opens", "autoplay sound video start"),
                com.eumeter.look.EuSetting("Keep playing in the background", "audio lock screen leave pause"),
                if (library != null) com.eumeter.look.EuSetting("Remember recent files", "recents history start screen forget") else null,
            ),
        ) {
            com.eumeter.look.EuSettingAnchor("Play as soon as it opens") {
                EuSwitchRow(
                    "Play as soon as it opens", s.playOnOpen, { v -> store.update { it.copy(playOnOpen = v) } },
                    Modifier.widthIn(max = 720.dp), about = "A sound or video you open starts by itself. Off: it waits for Play.",
                )
            }
            gap()
            // asked once, the first time something played as euview was left; changed here at any time after
            com.eumeter.look.EuSettingAnchor("Keep playing in the background") {
                EuSwitchRow(
                    "Keep playing in the background", s.backgroundPlay == BackgroundPlay.ON,
                    { v -> store.update { it.copy(backgroundPlay = if (v) BackgroundPlay.ON else BackgroundPlay.OFF) } },
                    Modifier.widthIn(max = 720.dp),
                    about = "Sound, and a video's sound, go on when you leave euview or lock the phone, with play, pause and " +
                        "10-second skips on the lock screen. Off: a video pauses when you leave, as before.",
                )
            }
            if (library != null) {
                gap()
                com.eumeter.look.EuSettingAnchor("Remember recent files") {
                    EuSwitchRow(
                        "Remember recent files", library.keepRecents, { v -> library.changeKeepRecents(v) },
                        Modifier.widthIn(max = 720.dp), about = "On the start screen, with small pictures, on this phone only. Off forgets them.",
                    )
                }
            }
        },
        com.eumeter.look.EuSettingsGroup(
            "pdf", "PDFs", "The signatures you kept for signing.", EngineGlyphs.Sign,
            listOf(com.eumeter.look.EuSetting("Kept signatures", "sign signature pdf delete remove forget")),
        ) {
            com.eumeter.look.EuSettingAnchor("Kept signatures") { Section("Kept signatures") { KeptSignatures() } }
        },
    )
    com.eumeter.look.EuSettingsPages(groups, pages, onBack, modifier)
}

/**
 * The signatures kept for signing PDFs ([PdfSignatures]): how many, where they are, and all of them deleted (asked
 * first: a kept thing going always asks). One alone is removed where it is used, in the Sign dialog.
 */
@Composable
private fun KeptSignatures() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val store = androidx.compose.runtime.remember { PdfSignatures.of(ctx.applicationContext) }
    var count by androidx.compose.runtime.remember { mutableStateOf(store.count()) }
    var ask by androidx.compose.runtime.remember { mutableStateOf(false) }
    Text(
        when (count) {
            0 -> "None kept. When you sign a PDF (Annotate, then Sign), \"Keep it on this phone\" keeps the signature here for next time."
            1 -> "1 signature is kept, in a file of euview's own on this phone. It goes into a PDF only when you place it there."
            else -> "$count signatures are kept, in a file of euview's own on this phone. They go into a PDF only when you place them there."
        },
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    androidx.compose.material3.TextButton(onClick = { ask = true }, enabled = count > 0) { EuLabel(if (count == 1) "Delete it…" else "Delete them all…") }
    if (ask) androidx.compose.material3.AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text(if (count == 1) "Delete the kept signature?" else "Delete all $count kept signatures?") },
        text = { Text("PDFs you have signed keep their signatures. To sign again you draw, type or pick one anew.") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { ask = false; store.deleteAll(); count = store.count() }) { EuLabel("Delete") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { ask = false }) { EuLabel("Cancel") } },
    )
}

/** The settings groups' icons that Material's core set lacks (euview carries no icon library, as [PlayerGlyphs]). */
private object SettingsGlyphs {
    /** Look: a disc, half light and half dark. */
    val Look: androidx.compose.ui.graphics.vector.ImageVector by lazy {
        androidx.compose.ui.graphics.vector.ImageVector.Builder("Look", 24.dp, 24.dp, 24f, 24f).addPath(
            androidx.compose.ui.graphics.vector.addPathNodes("M12,2a10,10 0,1 0,0 20a10,10 0,1 0,0 -20zM12,4a8,8 0,0 1,0 16z"),
            fill = androidx.compose.ui.graphics.SolidColor(Color.Black),
        ).build()
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        EuSection(title)
        content()
    }
}

@Composable
private fun <T> Chips(options: List<T>, chosen: T, label: (T) -> String, pick: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> FilterChip(selected = o == chosen, onClick = { pick(o) }, label = { EuLabel(label(o)) }) }
    }
}
