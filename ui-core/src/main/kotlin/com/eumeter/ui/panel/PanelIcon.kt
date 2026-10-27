package com.eumeter.ui.panel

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
    WidgetKind.PROGRAM -> Icons.Outlined.Computer
    WidgetKind.WEATHER -> Icons.Outlined.WbSunny
    WidgetKind.SCREEN_OFF -> Icons.Outlined.PowerSettingsNew
    WidgetKind.APP, null -> Icons.Outlined.OpenInNew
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
                        label = { Text(s.title) },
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
                Text(if (choosing) "Hide icons" else if (icon.hasGlyph) "Change icon…" else "Choose an icon…")
            }
            if (onPickImage != null) TextButton(onClick = onPickImage) { Text("Picture…") }
            if (icon.hasGlyph) TextButton(onClick = {
                onChange(icon.copy(name = null, image = null, show = PanelIcon.Show.NAME)); choosing = false
            }) { Text("None") }
        }
        if (choosing) {
            OutlinedTextField(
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

/**
 * AN ICON WASHED IN A COLOUR, not painted over (Jim, 2026-10-27: "should
 * be an overlay hue, not like nothing but solid colour"). The logo stays
 * legible under a translucent coat of [color]; a plain tint made every
 * app the same flat silhouette.
 */
fun iconWashFilter(color: Color): androidx.compose.ui.graphics.ColorFilter =
    androidx.compose.ui.graphics.ColorFilter.tint(color.copy(alpha = 0.55f), androidx.compose.ui.graphics.BlendMode.SrcAtop)
