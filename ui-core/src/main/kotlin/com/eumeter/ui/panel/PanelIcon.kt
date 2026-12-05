package com.eumeter.ui.panel

import com.eumeter.look.EuLabel
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.graphics.isSpecified
import com.eumeter.ui.widget.WidgetKind
import org.json.JSONObject

/**
 * A PANEL'S ICON (Jim, 2026-10-26: "in panel settings should be able to
 * turn it into icon or upload tiny image for icon as desired. full custom").
 *
 * Any panel can wear a glyph beside its name, or instead of it: one of
 * eumeter's own icons (the themed Material set in [PanelIcons], drawn in
 * the panel's content colour so it always sits in the theme) or a tiny
 * picture of the person's own (a PNG a few KB big, stored inline so it
 * follows the panel to every device). Widgets have a default glyph of
 * their kind; a chosen one replaces it.
 *
 * Stored under "icon" in the panel's displayConfig, and absent until
 * something was chosen — an untouched panel's config is exactly what it
 * was, and a device that has never heard of icons reads it as the default.
 *
 *   "icon": {"name":"Brush", "show":"both"}
 *   "icon": {"image":"<base64 PNG>", "show":"icon"}
 */
data class PanelIcon(
    /** A name from [PanelIcons]. */
    val name: String? = null,
    /** A tiny PNG, base64. Wins over [name] when both are set. */
    val image: String? = null,
    val show: Show = Show.NAME,
) {
    enum class Show(val key: String, val title: String) {
        NAME("name", "Name"), ICON("icon", "Icon"), BOTH("both", "Icon and name");
        companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: NAME }
    }

    val hasGlyph: Boolean get() = !image.isNullOrBlank() || PanelIcons.byName(name) != null
    val isDefault: Boolean get() = !hasGlyph && show == Show.NAME

    /** What is actually drawn: a glyph-less panel always shows its name. */
    val effectiveShow: Show get() = if (hasGlyph) show else Show.NAME

    fun toJson(): JSONObject = JSONObject().apply {
        name?.takeIf { it.isNotBlank() }?.let { put("name", it) }
        image?.takeIf { it.isNotBlank() }?.let { put("image", it) }
        if (show != Show.NAME) put("show", show.key)
    }

    companion object {
        val NONE = PanelIcon()

        fun of(displayConfig: String?): PanelIcon {
            if (displayConfig.isNullOrBlank()) return NONE
            val obj = runCatching { JSONObject(displayConfig) }.getOrNull() ?: return NONE
            return of(obj)
        }

        fun of(obj: JSONObject): PanelIcon {
            val o = obj.optJSONObject("icon") ?: return NONE
            return PanelIcon(
                name = o.optString("name").takeIf { it.isNotBlank() },
                image = o.optString("image").takeIf { it.isNotBlank() },
                show = Show.of(o.optString("show")),
            )
        }

        /**
         * A drawer's displayConfig as handed to what is INSIDE it: everything
         * but the drawer's own icon. The icon names the drawer, never its
         * contents (2026-10-31: an icon set on a drawer appeared on every
         * thing inside it).
         */
        fun forContents(displayConfig: String?): String {
            if (displayConfig.isNullOrBlank() || !displayConfig.contains("\"icon\"")) return displayConfig ?: ""
            val obj = runCatching { JSONObject(displayConfig) }.getOrNull() ?: return displayConfig
            obj.remove("icon")
            return obj.toString()
        }

        /** [displayConfig] with this icon written in (or the key removed for the default). */
        fun write(displayConfig: String?, icon: PanelIcon): String {
            val obj = runCatching { JSONObject(displayConfig ?: "{}") }.getOrDefault(JSONObject())
            if (icon.isDefault) obj.remove("icon") else obj.put("icon", icon.toJson())
            return obj.toString()
        }
    }
}

/**
 * Turns encoded image bytes (PNG/JPEG) into a bitmap — each platform
 * supplies its own decoder at its root (BitmapFactory on the phone, Skia
 * on the desktop); the shared panels never know which they are on.
 */
val LocalImageDecoder = staticCompositionLocalOf<(ByteArray) -> ImageBitmap?> { { null } }

/** Decodes a stored base64 image once per value. */
@Composable
fun rememberIconBitmap(image: String?): ImageBitmap? {
    val decoder = LocalImageDecoder.current
    return remember(image, decoder) {
        if (image.isNullOrBlank()) null
        else runCatching { decoder(java.util.Base64.getDecoder().decode(image)) }.getOrNull()
    }
}

/** The glyph itself: the picture as it is, or the themed icon in [tint]. */
@Composable
fun PanelGlyph(icon: PanelIcon, size: Dp, tint: Color, modifier: Modifier = Modifier, contentDescription: String? = null) {
    val bitmap = rememberIconBitmap(icon.image)
    if (bitmap != null) {
        Image(bitmap, contentDescription = contentDescription, modifier = modifier.size(size).clip(MaterialTheme.shapes.extraSmall))
        return
    }
    val vector = PanelIcons.byName(icon.name) ?: return
    Icon(vector, contentDescription = contentDescription, tint = tint, modifier = modifier.size(size))
}

/**
 * A panel's name, drawn the way the panel asked — the plain name (the
 * default, exactly as before icons existed), the glyph beside it, or the
 * glyph alone. Every panel face draws its name through here so one setting
 * works on all of them.
 *
 * [alone]: this panel shows nothing but its name (a boolean, a survey), so
 * "icon only" can fill the face with one big glyph rather than tuck a
 * small one where the name was.
 */
@Composable
fun PanelName(
    text: String,
    style: TextStyle,
    displayConfig: String?,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    maxLines: Int = 2,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    textAlign: TextAlign? = null,
    alone: Boolean = false,
) {
    val icon = remember(displayConfig) { PanelIcon.of(displayConfig) }
    val tint = if (color.isSpecified) color else style.color
    val fontDp = with(LocalDensity.current) {
        if (style.fontSize.isSpecified && style.fontSize.isSp) style.fontSize.toDp() else 12.dp
    }
    when (icon.effectiveShow) {
        PanelIcon.Show.NAME -> Text(
            text = text, style = style, color = color, maxLines = maxLines, overflow = overflow,
            textAlign = textAlign, modifier = modifier,
        )
        PanelIcon.Show.BOTH -> Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (textAlign == TextAlign.Center) Arrangement.Center else Arrangement.Start,
        ) {
            PanelGlyph(icon, size = fontDp * 1.5f, tint = tint)
            Spacer(Modifier.width(5.dp))
            Text(
                text = text, style = style, color = color, maxLines = maxLines, overflow = overflow,
                textAlign = textAlign, modifier = Modifier.weight(1f, fill = false),
            )
        }
        PanelIcon.Show.ICON ->
            if (alone) Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                PanelGlyph(icon, size = 44.dp, tint = tint, contentDescription = text)
            } else Box(modifier) {
                PanelGlyph(icon, size = fontDp * 2.2f, tint = tint, contentDescription = text)
            }
    }
}

/** The default glyph of a widget's kind — a themed icon, so the basics sit in eumeter's clothes. */
fun widgetKindIcon(kind: WidgetKind?, on: Boolean = false): ImageVector = when (kind) {
    WidgetKind.FLASHLIGHT -> if (on) Icons.Outlined.FlashlightOn else Icons.Outlined.FlashlightOff
    WidgetKind.CAMERA -> Icons.Outlined.PhotoCamera
    WidgetKind.GALLERY -> Icons.Outlined.Collections
    WidgetKind.PHONE -> Icons.Outlined.Call
    WidgetKind.MESSAGES -> Icons.Outlined.ChatBubbleOutline
    WidgetKind.BROWSER -> Icons.Outlined.Public
    WidgetKind.CLOCK -> Icons.Outlined.Schedule
    WidgetKind.CALENDAR -> Icons.Outlined.CalendarMonth
    WidgetKind.CONTACTS -> Icons.Outlined.Contacts
    WidgetKind.EMAIL -> Icons.Outlined.MailOutline
    WidgetKind.MAPS -> Icons.Outlined.Map
    WidgetKind.MUSIC -> Icons.Outlined.MusicNote
    WidgetKind.CALCULATOR -> Icons.Outlined.Calculate
    WidgetKind.FILES -> Icons.Outlined.Folder
    WidgetKind.SETTINGS -> Icons.Outlined.Settings
    WidgetKind.APPS -> Icons.Outlined.Apps
    WidgetKind.WEB -> Icons.Outlined.Language
    WidgetKind.LINK -> Icons.Outlined.Link
    WidgetKind.SHORTCUT -> Icons.Outlined.Shortcut
    WidgetKind.PROGRAM -> Icons.Outlined.Computer
    // A CLOUD, not a sun (Jim, 2026-10-28: "I literally said weather as cloud").
    WidgetKind.WEATHER -> Icons.Outlined.Cloud
    WidgetKind.QR_SCANNER -> Icons.Outlined.QrCodeScanner
    WidgetKind.SCREEN_OFF -> Icons.Outlined.ScreenLockPortrait
    WidgetKind.POWER -> Icons.Outlined.PowerSettingsNew
    WidgetKind.SLEEP -> Icons.Outlined.Bedtime
    WidgetKind.RESTART -> Icons.Outlined.RestartAlt
    WidgetKind.SHUTDOWN -> Icons.Outlined.PowerOff
    WidgetKind.NOTIFICATIONS -> Icons.Outlined.Notifications
    WidgetKind.HOSTED -> Icons.Outlined.Widgets
    WidgetKind.WIFI -> Icons.Outlined.Wifi
    WidgetKind.BLUETOOTH -> Icons.Outlined.Bluetooth
    WidgetKind.MOBILE_DATA -> Icons.Outlined.SignalCellularAlt
    WidgetKind.AIRPLANE -> Icons.Outlined.AirplanemodeActive
    WidgetKind.LOCATION -> Icons.Outlined.LocationOn
    WidgetKind.HOTSPOT -> Icons.Outlined.WifiTethering
    WidgetKind.DND -> Icons.Outlined.DoNotDisturbOn
    WidgetKind.SOUND -> Icons.Outlined.VolumeUp
    WidgetKind.DISPLAY -> Icons.Outlined.BrightnessMedium
    WidgetKind.BATTERY -> Icons.Outlined.BatterySaver
    WidgetKind.NFC -> Icons.Outlined.Nfc
    WidgetKind.FILE -> Icons.Outlined.Description
    WidgetKind.ROUTINE -> Icons.Outlined.Autorenew
    WidgetKind.INFO -> Icons.Outlined.Info
    WidgetKind.APP, null -> Icons.AutoMirrored.Outlined.OpenInNew
}

/**
 * EUMETER'S ICON SET: the themed glyphs a panel can wear. Curated, not
 * the whole Material library — enough to name most of what people track,
 * searchable by name and by a few plain words each.
 */
object PanelIcons {
    class Entry(val name: String, val vector: ImageVector, val words: String)

    private fun e(name: String, v: ImageVector, words: String = "") = Entry(name, v, (name + " " + words).lowercase())

    val all: List<Entry> by lazy {
        listOf(
            // Body, health, rest
            e("Favorite", Icons.Outlined.FavoriteBorder, "heart love health"),
            e("MonitorHeart", Icons.Outlined.MonitorHeart, "pulse heart rate"),
            e("FitnessCenter", Icons.Outlined.FitnessCenter, "gym weights workout"),
            e("DirectionsRun", Icons.Outlined.DirectionsRun, "run jog exercise"),
            e("DirectionsWalk", Icons.Outlined.DirectionsWalk, "walk steps"),
            e("DirectionsBike", Icons.Outlined.DirectionsBike, "bike cycle"),
            e("Pool", Icons.Outlined.Pool, "swim"),
            e("Hiking", Icons.Outlined.Hiking, "hike mountain"),
            e("SelfImprovement", Icons.Outlined.SelfImprovement, "meditate yoga calm"),
            e("Spa", Icons.Outlined.Spa, "wellness leaf"),
            e("Bedtime", Icons.Outlined.Bedtime, "sleep moon night"),
            e("Bed", Icons.Outlined.Bed, "sleep rest"),
            e("Medication", Icons.Outlined.Medication, "pills medicine"),
            e("Vaccines", Icons.Outlined.Vaccines, "injection"),
            e("Healing", Icons.Outlined.Healing, "bandage injury"),
            e("Psychology", Icons.Outlined.Psychology, "mind brain therapy"),
            e("MonitorWeight", Icons.Outlined.MonitorWeight, "scale weight"),
            e("Shower", Icons.Outlined.Shower, "wash"),
            e("Bathtub", Icons.Outlined.Bathtub, "bath"),
            // Mood
            e("SentimentVerySatisfied", Icons.Outlined.SentimentVerySatisfied, "happy mood smile"),
            e("SentimentSatisfied", Icons.Outlined.SentimentSatisfied, "ok mood"),
            e("SentimentNeutral", Icons.Outlined.SentimentNeutral, "neutral mood"),
            e("SentimentDissatisfied", Icons.Outlined.SentimentDissatisfied, "sad mood"),
            e("SentimentVeryDissatisfied", Icons.Outlined.SentimentVeryDissatisfied, "bad mood"),
            e("Mood", Icons.Outlined.Mood, "smile face"),
            e("Face", Icons.Outlined.Face, "person"),
            // Food and drink
            e("Coffee", Icons.Outlined.Coffee, "caffeine cup"),
            e("LocalCafe", Icons.Outlined.LocalCafe, "tea cafe cup"),
            e("Restaurant", Icons.Outlined.Restaurant, "food meal eat"),
            e("Fastfood", Icons.Outlined.Fastfood, "burger junk"),
            e("LocalPizza", Icons.Outlined.LocalPizza, "pizza"),
            e("Cake", Icons.Outlined.Cake, "sweet dessert birthday"),
            e("Icecream", Icons.Outlined.Icecream, "sweet"),
            e("Egg", Icons.Outlined.Egg, "breakfast"),
            e("LocalBar", Icons.Outlined.LocalBar, "alcohol drink cocktail"),
            e("WineBar", Icons.Outlined.WineBar, "wine"),
            e("SportsBar", Icons.Outlined.SportsBar, "beer"),
            e("NoDrinks", Icons.Outlined.NoDrinks, "sober no alcohol"),
            e("WaterDrop", Icons.Outlined.WaterDrop, "water hydrate"),
            e("SmokingRooms", Icons.Outlined.SmokingRooms, "smoke cigarette"),
            e("SmokeFree", Icons.Outlined.SmokeFree, "quit smoking"),
            // Mind, work, study
            e("MenuBook", Icons.Outlined.MenuBook, "read book"),
            e("AutoStories", Icons.Outlined.AutoStories, "book story read"),
            e("School", Icons.Outlined.School, "study learn"),
            e("Science", Icons.Outlined.Science, "lab experiment"),
            e("Code", Icons.Outlined.Code, "program"),
            e("Terminal", Icons.Outlined.Terminal, "shell"),
            e("Laptop", Icons.Outlined.Laptop, "computer"),
            e("Work", Icons.Outlined.Work, "job briefcase"),
            e("Lightbulb", Icons.Outlined.Lightbulb, "idea"),
            e("EditNote", Icons.Outlined.EditNote, "write journal"),
            e("Edit", Icons.Outlined.Edit, "pencil write"),
            e("Draw", Icons.Outlined.Draw, "sketch"),
            e("Description", Icons.Outlined.Description, "document page"),
            e("Checklist", Icons.Outlined.Checklist, "todo tasks"),
            e("CheckCircle", Icons.Outlined.CheckCircle, "done tick"),
            e("Flag", Icons.Outlined.Flag, "goal milestone"),
            e("Bookmark", Icons.Outlined.BookmarkBorder, "save"),
            e("Label", Icons.Outlined.Label, "tag"),
            // Creative, leisure
            e("Brush", Icons.Outlined.Brush, "paint art"),
            e("Palette", Icons.Outlined.Palette, "colour art"),
            e("MusicNote", Icons.Outlined.MusicNote, "song"),
            e("Piano", Icons.Outlined.Piano, "keys practice"),
            e("Headphones", Icons.Outlined.Headphones, "listen"),
            e("Mic", Icons.Outlined.Mic, "record voice"),
            e("Movie", Icons.Outlined.Movie, "film"),
            e("Tv", Icons.Outlined.Tv, "television watch"),
            e("SportsEsports", Icons.Outlined.SportsEsports, "games controller"),
            e("PhotoCamera", Icons.Outlined.PhotoCamera, "photo picture"),
            e("Celebration", Icons.Outlined.Celebration, "party"),
            e("SportsSoccer", Icons.Outlined.SportsSoccer, "football"),
            e("SportsBasketball", Icons.Outlined.SportsBasketball, "ball"),
            e("SportsTennis", Icons.Outlined.SportsTennis, "racket"),
            // Home, nature, weather
            e("Home", Icons.Outlined.Home, "house"),
            e("CleaningServices", Icons.Outlined.CleaningServices, "clean tidy"),
            e("LocalLaundryService", Icons.Outlined.LocalLaundryService, "laundry wash"),
            e("Kitchen", Icons.Outlined.Kitchen, "fridge cook"),
            e("Pets", Icons.Outlined.Pets, "dog cat paw"),
            e("Grass", Icons.Outlined.Grass, "garden lawn"),
            e("LocalFlorist", Icons.Outlined.LocalFlorist, "flower"),
            e("Park", Icons.Outlined.Park, "tree outside"),
            e("Forest", Icons.Outlined.Forest, "trees"),
            e("WbSunny", Icons.Outlined.WbSunny, "sun day"),
            e("NightsStay", Icons.Outlined.NightsStay, "night moon"),
            e("Cloud", Icons.Outlined.Cloud, "weather"),
            e("Umbrella", Icons.Outlined.Umbrella, "rain"),
            e("AcUnit", Icons.Outlined.AcUnit, "snow cold"),
            e("Air", Icons.Outlined.Air, "wind breath"),
            e("Thermostat", Icons.Outlined.Thermostat, "temperature"),
            e("Fireplace", Icons.Outlined.Fireplace, "fire warm"),
            e("LocalFireDepartment", Icons.Outlined.LocalFireDepartment, "fire streak hot"),
            e("Bolt", Icons.Outlined.Bolt, "energy lightning"),
            e("Waves", Icons.Outlined.Waves, "sea water"),
            // Money, shopping
            e("AttachMoney", Icons.Outlined.AttachMoney, "dollar spend"),
            e("Savings", Icons.Outlined.Savings, "piggy bank save"),
            e("ShoppingCart", Icons.Outlined.ShoppingCart, "buy groceries"),
            e("ShoppingBag", Icons.Outlined.ShoppingBag, "shop"),
            e("CreditCard", Icons.Outlined.CreditCard, "pay"),
            e("Receipt", Icons.Outlined.Receipt, "bill"),
            // Travel, places
            e("DirectionsCar", Icons.Outlined.DirectionsCar, "drive"),
            e("Flight", Icons.Outlined.Flight, "plane travel"),
            e("Train", Icons.Outlined.Train, "rail commute"),
            e("Map", Icons.Outlined.Map, "place"),
            e("Place", Icons.Outlined.Place, "pin location"),
            e("Explore", Icons.Outlined.Explore, "compass"),
            e("Public", Icons.Outlined.Public, "world globe"),
            e("Luggage", Icons.Outlined.Luggage, "trip"),
            // People, talk
            e("Person", Icons.Outlined.Person, "me"),
            e("People", Icons.Outlined.People, "friends"),
            e("Groups", Icons.Outlined.Groups, "family team"),
            e("Call", Icons.Outlined.Call, "phone"),
            e("ChatBubble", Icons.Outlined.ChatBubbleOutline, "message talk"),
            e("Forum", Icons.Outlined.Forum, "conversation"),
            e("MailOutline", Icons.Outlined.MailOutline, "email letter"),
            e("Send", Icons.Outlined.Send, "post"),
            // Time
            e("Alarm", Icons.Outlined.Alarm, "wake"),
            e("Timer", Icons.Outlined.Timer, "stopwatch"),
            e("Schedule", Icons.Outlined.Schedule, "clock time"),
            e("HourglassEmpty", Icons.Outlined.HourglassEmpty, "wait"),
            e("Today", Icons.Outlined.Today, "date"),
            e("CalendarMonth", Icons.Outlined.CalendarMonth, "month"),
            e("Event", Icons.Outlined.Event, "appointment"),
            // Tools, tech, misc
            e("Build", Icons.Outlined.Build, "tool fix"),
            e("Handyman", Icons.Outlined.Handyman, "repair"),
            e("Settings", Icons.Outlined.Settings, "gear"),
            e("Tune", Icons.Outlined.Tune, "adjust"),
            e("Smartphone", Icons.Outlined.Smartphone, "phone screen time"),
            e("Apps", Icons.Outlined.Apps, "grid"),
            e("Widgets", Icons.Outlined.Widgets, "blocks"),
            e("Folder", Icons.Outlined.Folder, "files"),
            e("Lock", Icons.Outlined.Lock, "private"),
            e("Key", Icons.Outlined.Key, "access"),
            e("Shield", Icons.Outlined.Shield, "protect"),
            e("Visibility", Icons.Outlined.Visibility, "eye see"),
            e("Warning", Icons.Outlined.Warning, "caution"),
            e("Info", Icons.Outlined.Info, "about"),
            e("Star", Icons.Outlined.StarBorder, "favourite rate"),
            e("AutoAwesome", Icons.Outlined.AutoAwesome, "sparkle magic"),
            e("Diamond", Icons.Outlined.Diamond, "gem"),
            e("Circle", Icons.Outlined.Circle, "dot"),
            e("Square", Icons.Outlined.Square, "block"),
            e("Hexagon", Icons.Outlined.Hexagon, "shape"),
            e("ChangeHistory", Icons.Outlined.ChangeHistory, "triangle"),
        )
    }

    private val byName: Map<String, ImageVector> by lazy { all.associate { it.name to it.vector } }

    fun byName(name: String?): ImageVector? = if (name.isNullOrBlank()) null else byName[name]

    fun search(query: String): List<Entry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return all
        return all.filter { it.words.contains(q) }
    }
}

/**
 * THE ICON SECTION of a panel's settings, the same on both devices: how
 * the name shows (when [showChoice]), the glyph — eumeter's set, searched
 * inline, or a tiny picture via [onPickImage], which each device supplies
 * (the phone's photo picker, the desktop's file chooser) — and a way back
 * to none.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PanelIconSection(
    icon: PanelIcon,
    onChange: (PanelIcon) -> Unit,
    showChoice: Boolean = true,
    onPickImage: (() -> Unit)? = null,
) {
    var choosing by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val tint = MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth()) {
        if (showChoice) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PanelIcon.Show.entries.forEach { s ->
                    FilterChip(
                        selected = icon.show == s,
                        onClick = {
                            onChange(icon.copy(show = s))
                            if (s != PanelIcon.Show.NAME && !icon.hasGlyph) choosing = true
                        },
                        label = { EuLabel(s.title) },
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (icon.hasGlyph) PanelGlyph(icon, size = 24.dp, tint = tint)
                else Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { choosing = !choosing }) {
                EuLabel(if (choosing) "Hide icons" else if (icon.hasGlyph) "Change icon…" else "Choose an icon…")
            }
            if (onPickImage != null) TextButton(onClick = onPickImage) { EuLabel("Picture…") }
            if (icon.hasGlyph) TextButton(onClick = {
                onChange(icon.copy(name = null, image = null, show = PanelIcon.Show.NAME)); choosing = false
            }) { EuLabel("None") }
        }
        if (choosing) {
            com.eumeter.look.EuOutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Search icons") },
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            )
            val shown = remember(query) { PanelIcons.search(query) }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(44.dp),
                modifier = Modifier.fillMaxWidth().height(220.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(shown, key = { it.name }) { entry ->
                    val selected = icon.image.isNullOrBlank() && icon.name == entry.name
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else Color.Transparent)
                            .then(if (selected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                            .clickable {
                                onChange(icon.copy(
                                    name = entry.name, image = null,
                                    show = if (icon.show == PanelIcon.Show.NAME) PanelIcon.Show.BOTH else icon.show,
                                ))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(entry.vector, contentDescription = entry.name, tint = tint, modifier = Modifier.size(24.dp))
                    }
                }
            }
        }
    }
}

/** Pixels (ARGB, row-major) → an image; each platform provides its own
 *  (android.graphics.Bitmap / Skia). Styled app icons are made this way. */
val LocalArgbImage = staticCompositionLocalOf<(IntArray, Int, Int) -> ImageBitmap?> { { _, _, _ -> null } }

/**
 * HOW AN APP'S ICON IS COLOURED on a panel whose face is [surface] and
 * whose glyphs are drawn in [content] — made once per icon and mode,
 * pixel by pixel, through the platform's [make].
 *
 * OWN is the icon untouched — "its own colours" means no processing at
 * all, white ground and all (Jim, 2026-10-29).
 *
 * For the other modes a white ground goes first: an icon drawn on a
 * solid white square (Drive, Play) has that square lifted off from its
 * edges inward, so the glyph sits on the panel like any other (Jim,
 * 2026-10-29: "get rid of that white background and treat it as
 * transparent"). Only white joined to the edge goes; white inside a
 * logo stays.
 *
 * Then, by mode, each opaque pixel's brightness picks its colour, so the
 * logo's shapes survive and nothing is painted over it (a flat tint of
 * the opaque part turned every disc logo into a solid disc — 2026-10-29).
 * Brightness is stretched first so a logo of mid-tones still comes out
 * toned, and the dark end sits a quarter of the way up, so a black-on-
 * transparent logo is still a shape on the panel.
 *
 * OWN: the icon as it is.
 * MONO: ONE fixed grey-to-off-white, the same on every face — the icon
 * becomes one of eumeter's own (Jim, 2026-10-29: "the logo part in
 * black and white does not need to change according to background").
 * TONE: eumeter's SPECTRUM, fixed — a warm dark, then the logo's orange
 * up to its amber (Jim, 2026-10-29: "the spectrum of eumeter, orangy
 * to yellowy, not just a single hue"). An eu-family icon is already in
 * those tones and, inside eumeter, wears no ground (each platform's host
 * gives the logo alone): it is left as it is.
 * PANEL: the only mode that depends on the face, because the icon is
 * meant to wear the panel's colour — ONE rule for every face: the
 * panel's colour shaded a third toward black at the dark end, most of
 * the way toward white at the light end (no light-face special case).
 */
fun styledIcon(
    src: ImageBitmap,
    mode: com.eumeter.ui.widget.WidgetIconMode,
    surface: Color,
    content: Color,
    euFamily: Boolean,
    make: (IntArray, Int, Int) -> ImageBitmap?,
    masked: Boolean = false,
): ImageBitmap? {
    if (mode == com.eumeter.ui.widget.WidgetIconMode.OWN) return src
    val w = src.width; val h = src.height
    if (w <= 0 || h <= 0) return null
    val px = IntArray(w * h)
    runCatching { src.readPixels(px, 0, 0, w, h) }.getOrElse { return null }
    val lifted = liftWhiteGround(px, w, h, masked)
    val stops: List<Color>? = when (mode) {
        com.eumeter.ui.widget.WidgetIconMode.OWN -> null
        com.eumeter.ui.widget.WidgetIconMode.MONO -> listOf(MonoDark, com.eumeter.ui.theme.OnSurfaceWarm)
        com.eumeter.ui.widget.WidgetIconMode.TONE ->
            if (euFamily) null else listOf(com.eumeter.ui.theme.BoolFalseDefault, com.eumeter.ui.theme.LogoOrange, com.eumeter.ui.theme.LogoAmber)
        com.eumeter.ui.widget.WidgetIconMode.PANEL -> listOf(lerp(surface, Color.Black, 0.35f), lerp(surface, Color.White, 0.8f))
    }
    if (stops == null) return if (lifted) make(px, w, h) else src
    for (i in px.indices) {
        val c = px[i]
        val a = (c ushr 24) and 0xFF
        if (a == 0) continue
        val r = ((c ushr 16) and 0xFF) / 255f; val gr = ((c ushr 8) and 0xFF) / 255f; val b = (c and 0xFF) / 255f
        val lum = (((0.2126f * r + 0.7152f * gr + 0.0722f * b) - 0.5f) * TONE_CONTRAST + 0.5f).coerceIn(0f, 1f)
        val pos = lum * (stops.size - 1); val k = pos.toInt().coerceAtMost(stops.size - 2)
        val o = lerp(stops[k], stops[k + 1], pos - k)
        px[i] = (a shl 24) or ((o.red * 255f + 0.5f).toInt() shl 16) or ((o.green * 255f + 0.5f).toInt() shl 8) or (o.blue * 255f + 0.5f).toInt()
    }
    return make(px, w, h)
}

private const val TONE_CONTRAST = 1.6f

/** The dark end of the black-and-white icon: a quarter of the way from a
 *  dark grey toward eumeter's glyph ink, as it looked on the plain face. */
private val MonoDark = lerp(Color(0.21f, 0.21f, 0.21f), com.eumeter.ui.theme.OnSurfaceWarm, 0.25f)

/** Makes a white GROUND transparent: the white joined to the icon's edge,
 *  when the whole edge is white or already clear AND that white is most
 *  of the icon (WHITE_GROUND_MIN of the box) — a plain white square or
 *  masked disc under a glyph (Play, Drive, Wallet). A thin white ring or
 *  a white shape with its own outline (WhatsApp's ring, Studio's blob)
 *  is a meaningful shape and stays (Jim, 2026-10-29: "there should be
 *  a meaningful difference between them"). The flood runs through clear
 *  and white alike, so a ground inside a launcher's soft-edged mask goes
 *  too, fringe included; a coloured fringe stays. True when it changed. */
private fun liftWhiteGround(px: IntArray, w: Int, h: Int, masked: Boolean): Boolean {
    fun white(c: Int) = ((c ushr 16) and 0xFF) >= 228 && ((c ushr 8) and 0xFF) >= 228 && (c and 0xFF) >= 228
    fun clear(c: Int) = ((c ushr 24) and 0xFF) < 10
    fun ground(c: Int) = clear(c) || white(c)
    // THE SHAPE TEST (Jim, 2026-10-29: Studio's splat and WhatsApp's
    // disc are "meaningful shapes"; Play, Drive, Wallet are "really
    // strongly just a white background"): as the artist drew it, a ground
    // fills its square — a white disc or splat does not, and stays. An
    // icon a launcher has already cut to its mask always fills it, so the
    // outline is no evidence there and only the amount of white decides.
    if (!masked) {
        var opaque = 0
        for (c in px) if (!clear(c)) opaque++
        if (opaque < SILHOUETTE_FILL_MIN * w * h) return false
    }
    for (x in 0 until w) for (y in intArrayOf(0, h - 1)) if (!ground(px[y * w + x])) return false
    for (y in 0 until h) for (x in intArrayOf(0, w - 1)) if (!ground(px[y * w + x])) return false
    val seen = BooleanArray(w * h)
    val queue = IntArray(w * h); var head = 0; var tail = 0
    var whites = 0
    fun push(i: Int) {
        if (seen[i]) return
        val c = px[i]
        if (!ground(c)) return
        seen[i] = true
        if (!clear(c)) whites++
        queue[tail++] = i
    }
    for (x in 0 until w) { push(x); push((h - 1) * w + x) }
    for (y in 0 until h) { push(y * w); push(y * w + w - 1) }
    while (head < tail) {
        val i = queue[head++]; val x = i % w; val y = i / w
        if (x > 0) push(i - 1); if (x < w - 1) push(i + 1); if (y > 0) push(i - w); if (y < h - 1) push(i + w)
    }
    if (whites < WHITE_GROUND_MIN * w * h) return false
    for (i in px.indices) if (seen[i] && !clear(px[i])) px[i] = 0
    // THE RIM: the pixels the ground touched are blends of glyph and
    // white (anti-aliasing), and left as they are they make a pale halo
    // on the panel (Jim, 2026-10-29: "rough edges where white met other
    // colours"). Each has its white unmixed into transparency instead:
    // the share of white in it becomes the share it fades by.
    for (i in px.indices) {
        if (seen[i]) continue
        val x = i % w; val y = i / w
        val rim = (x > 0 && seen[i - 1]) || (x < w - 1 && seen[i + 1]) || (y > 0 && seen[i - w]) || (y < h - 1 && seen[i + w])
        if (!rim) continue
        val c = px[i]
        val a = ((c ushr 24) and 0xFF) / 255f
        val r = ((c ushr 16) and 0xFF) / 255f; val g = ((c ushr 8) and 0xFF) / 255f; val b = (c and 0xFF) / 255f
        val keep = 1f - minOf(r, g, b)           // how much of it is not white
        if (keep <= 0.02f) { px[i] = 0; continue }
        fun un(v: Float) = ((v - (1f - keep)) / keep).coerceIn(0f, 1f)
        val na = (a * keep * 255f + 0.5f).toInt()
        px[i] = (na shl 24) or ((un(r) * 255f + 0.5f).toInt() shl 16) or ((un(g) * 255f + 0.5f).toInt() shl 8) or (un(b) * 255f + 0.5f).toInt()
    }
    return true
}

/** The share of the icon's box the edge-joined white must cover to count
 *  as a ground rather than a shape. Both devices hand icons over edge to
 *  edge (no inset), so the box means the same on each. */
private const val WHITE_GROUND_MIN = 0.45f

/** How much of its square an unmasked icon's silhouette must fill for a
 *  white ground to be a ground: a square or rounded square passes, a
 *  circle (0.785) or a splat does not. */
private const val SILHOUETTE_FILL_MIN = 0.85f

private fun lerp(a: Color, b: Color, t: Float): Color =
    Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f)

/** [bitmap] as [mode] shows it on a face of [surface] with glyphs in [content],
 *  made once per icon and mode (the icon itself when nothing is to be done). */
@Composable
fun rememberStyledIcon(
    bitmap: ImageBitmap,
    mode: com.eumeter.ui.widget.WidgetIconMode,
    surface: Color,
    content: Color,
    euFamily: Boolean = false,
    masked: Boolean = com.eumeter.ui.widget.LocalWidgetHost.current?.iconsMasked == true,
): ImageBitmap {
    val make = LocalArgbImage.current
    return remember(bitmap, mode, surface, content, euFamily, masked, make) {
        styledIconCaching(bitmap, mode, surface, content, euFamily, make, masked)
    }
}

/** [styledIcon] through the process-wide cache; safe on any thread. */
fun styledIconCaching(
    bitmap: ImageBitmap, mode: com.eumeter.ui.widget.WidgetIconMode, surface: Color, content: Color,
    euFamily: Boolean, make: (IntArray, Int, Int) -> ImageBitmap?, masked: Boolean,
): ImageBitmap = styledIconCached(bitmap, mode, surface, content, euFamily, masked)
    ?: (styledIcon(bitmap, mode, surface, content, euFamily, make, masked) ?: bitmap)
        .also { synchronized(styledCache) { styledCache[StyledKey(bitmap, mode, surface, content, euFamily, masked)] = it } }

/** The cached styled icon, or null — never computes. */
fun styledIconCached(
    bitmap: ImageBitmap, mode: com.eumeter.ui.widget.WidgetIconMode, surface: Color, content: Color,
    euFamily: Boolean, masked: Boolean,
): ImageBitmap? =
    if (mode == com.eumeter.ui.widget.WidgetIconMode.OWN) bitmap
    else synchronized(styledCache) { styledCache[StyledKey(bitmap, mode, surface, content, euFamily, masked)] }

/** Styled icons kept for the life of the process: a home re-entered after
 *  an unlock rebuilt every one pixel by pixel on main (freeze.log,
 *  2026-10-30). Keyed by the source bitmap's identity — the hosts cache
 *  those per app — so a changed icon is a new entry. */
private data class StyledKey(
    val src: ImageBitmap, val mode: com.eumeter.ui.widget.WidgetIconMode,
    val surface: Color, val content: Color, val euFamily: Boolean, val masked: Boolean,
)
private val styledCache = object : LinkedHashMap<StyledKey, ImageBitmap>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<StyledKey, ImageBitmap>?) = size > 96   // ≤ ~18 MB at 216 px
}

/** The ink a THEMED glyph wears: eumeter's core amber in eumeter tone,
 *  the panel's glyph colour otherwise (Jim, 2026-10-29: "when eumeter
 *  tone selected icons can also use the eumeter colour scheme"). */
fun glyphModeInk(mode: com.eumeter.ui.widget.WidgetIconMode, content: Color): Color =
    if (mode == com.eumeter.ui.widget.WidgetIconMode.TONE) com.eumeter.ui.theme.AmberGlow else content
