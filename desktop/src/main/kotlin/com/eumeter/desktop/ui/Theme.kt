@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.eumeter.desktop.ui

import androidx.compose.foundation.ContextMenuItem
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.foundation.ContextMenuRepresentation
import androidx.compose.foundation.ContextMenuState
import androidx.compose.foundation.LocalContextMenuRepresentation
import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.rememberCursorPositionProvider
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.look.EuPalette
import com.eumeter.ui.DismissHandler
import com.eumeter.ui.LocalDismissHandler
import com.eumeter.ui.gesture.LocalPointerDialect
import androidx.compose.ui.res.painterResource
import com.eumeter.ui.capture.LocalEumeterLogo
import com.eumeter.ui.gesture.PointerDialect

// Mirrors app/src/main/kotlin/com/eumeter/app/ui/theme/Color.kt exactly —
// the desktop should feel like the same instrument, not a port.
val BackgroundDeep = EuPalette.BackgroundDeep
val SurfaceDark = EuPalette.SurfaceDark
val SurfaceElevated = EuPalette.SurfaceElevated
val SurfaceOverlay = EuPalette.SurfaceOverlay
val AmberGlow = EuPalette.AmberGlow
val AmberGlowDim = EuPalette.AmberGlowDim
val GoldBright = EuPalette.GoldBright
val ArcLow = Color(0xFFB84A12)
val ArcMid = Color(0xFFD4A017)
val ArcHigh = EuPalette.ArcHigh
val OnSurfaceWarm = EuPalette.OnSurfaceWarm
val OnSurfaceMuted = EuPalette.OnSurfaceMuted
val GoalSatisfied = Color(0xFF8FD46A)
val WarmError = EuPalette.WarmError
val OutlineSubtle = EuPalette.OutlineSubtle

internal val EumeterColors = darkColorScheme(
    primary = AmberGlow,
    onPrimary = BackgroundDeep,
    secondary = GoldBright,
    onSecondary = BackgroundDeep,
    background = BackgroundDeep,
    onBackground = OnSurfaceWarm,
    surface = SurfaceDark,
    onSurface = OnSurfaceWarm,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = OnSurfaceMuted,
    surfaceContainer = SurfaceElevated,
    surfaceContainerHigh = SurfaceOverlay,
    // The off switch's track and the slider's resting track: the palette's
    // top step, as on the phone (left unset it was Material's cold #36343B).
    surfaceContainerHighest = SurfaceOverlay,
    // and every other role Material draws on, as on the phone; the ones that follow the theme colour are
    // filled in by accentRoles (left unset, every quiet button and menu chip here was Material's stock violet)
    surfaceDim = BackgroundDeep,
    surfaceBright = SurfaceOverlay,
    surfaceContainerLowest = BackgroundDeep,
    surfaceContainerLow = SurfaceDark,
    inverseSurface = OnSurfaceWarm,
    inverseOnSurface = BackgroundDeep,
    errorContainer = Color(0xFF3A1A14),
    onErrorContainer = Color(0xFFF2B8AA),
    primaryContainer = AmberGlowDim,
    onPrimaryContainer = GoldBright,
    error = WarmError,
    onError = OnSurfaceWarm,
    outline = OutlineSubtle,
    outlineVariant = OutlineSubtle,
)

/**
 * Escape is the desktop's "back out of this without committing".
 *
 * The shared surface asks for the gesture by meaning, not by key
 * (com.eumeter.ui.OnDismissRequest); this supplies the desktop's answer.
 * Registered on the window's key handler in Main.kt, which owns the only
 * place a key event can be observed globally.
 */
private object EscapeDismissHandler : DismissHandler {
    /** Innermost-first: the newest overlay of the window owns its Escape ([WindowKeys.onKey]). */
    @Composable
    override fun Register(enabled: Boolean, onDismiss: () -> Unit) {
        val stack = LocalWindowKeys.current.escapes
        DisposableEffect(enabled, onDismiss) {
            if (enabled) stack.addLast(onDismiss)
            onDispose { if (enabled) stack.remove(onDismiss) }
        }
    }
}

// MOBILE'S TYPE SCALE AND SHAPES, verbatim (app/ui/theme/Type.kt and
// Shape.kt) — mobile is the refined reference, and the desktop was silently
// falling back to Material3's stock Typography and Shapes: titles a weight
// lighter, corners a different radius, the same shared panel drawn with
// different rounding on the two machines. The same instrument must set its
// type the same way.
// THE PHONE'S TYPEFACE FAMILY, or the closest thing to it. Android renders
// everything in Roboto; the desktop JVM's default on Linux is usually
// DejaVu Sans — wide, round, and the reason the editor read as "cartoony,
// somehow unprofessional" next to the phone. Noto Sans is Roboto's sibling
// (same design programme, near-identical metrics), ships under the OFL
// (fonts/NOTO-LICENSE.txt), and is bundled so every install looks the
// same rather than inheriting whatever the distro chose.
private val NotoSans = androidx.compose.ui.text.font.FontFamily(
    androidx.compose.ui.text.platform.Font("fonts/NotoSans-Light.ttf", weight = FontWeight.W300),
    androidx.compose.ui.text.platform.Font("fonts/NotoSans-Regular.ttf", weight = FontWeight.W400),
    androidx.compose.ui.text.platform.Font("fonts/NotoSans-Medium.ttf", weight = FontWeight.W500),
    androidx.compose.ui.text.platform.Font("fonts/NotoSans-SemiBold.ttf", weight = FontWeight.W600),
    androidx.compose.ui.text.platform.Font("fonts/NotoSans-Bold.ttf", weight = FontWeight.W700),
)

private fun style(
    weight: FontWeight,
    size: androidx.compose.ui.unit.TextUnit,
    height: androidx.compose.ui.unit.TextUnit,
    spacing: androidx.compose.ui.unit.TextUnit,
) = TextStyle(
    fontFamily = NotoSans, fontWeight = weight,
    fontSize = size, lineHeight = height, letterSpacing = spacing,
)

internal val EumeterTypography = Typography(
    displayMedium = style(FontWeight.W300, 45.sp, 52.sp, 0.sp),
    headlineMedium = style(FontWeight.W400, 28.sp, 36.sp, 0.sp),
    titleLarge = style(FontWeight.W500, 22.sp, 28.sp, 0.sp),
    titleMedium = style(FontWeight.W500, 16.sp, 24.sp, 0.15.sp),
    bodyLarge = style(FontWeight.W400, 16.sp, 24.sp, 0.5.sp),
    bodyMedium = style(FontWeight.W400, 14.sp, 20.sp, 0.25.sp),
    labelLarge = style(FontWeight.W500, 14.sp, 20.sp, 0.1.sp),
    labelSmall = style(FontWeight.W500, 11.sp, 16.sp, 0.5.sp),
    // The rest of the scale keeps Material3's metrics but must carry the
    // same family — half the app in Noto and half in the distro default
    // would be worse than either alone.
    displayLarge = style(FontWeight.W400, 57.sp, 64.sp, 0.sp),
    displaySmall = style(FontWeight.W400, 36.sp, 44.sp, 0.sp),
    headlineLarge = style(FontWeight.W400, 32.sp, 40.sp, 0.sp),
    headlineSmall = style(FontWeight.W400, 24.sp, 32.sp, 0.sp),
    titleSmall = style(FontWeight.W500, 14.sp, 20.sp, 0.1.sp),
    bodySmall = style(FontWeight.W400, 12.sp, 16.sp, 0.4.sp),
    labelMedium = style(FontWeight.W500, 12.sp, 16.sp, 0.5.sp),
)

private val EumeterShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),   // chips, badges
    small       = RoundedCornerShape(8.dp),
    medium      = RoundedCornerShape(12.dp), // panels, cards
    large       = RoundedCornerShape(20.dp), // bottom sheets, overlays
    extraLarge  = RoundedCornerShape(28.dp), // full-screen sheets
)

/**
 * THE RIGHT-CLICK MENU, IN EUMETER'S OWN CLOTHES.
 *
 * Compose Desktop draws the text-field context menu (Copy · Cut · Paste ·
 * Select all) with its stock light representation unless told otherwise:
 * a white box with black system-font text, square corners and a hard
 * shadow, floating over a dark warm surface — every other menu in the app
 * comes from Material in the theme's colours and type, and this one
 * looked pasted in from another program (Jim: "right click menus in
 * general look kinda janky"). Same items, same cursor anchoring, same
 * Escape-to-close as the stock one; only the drawing is ours — theme
 * surface, the outline, the panel radius, the bundled typeface, and a
 * hover wash in the accent.
 */
private object EumeterContextMenuRepresentation : ContextMenuRepresentation {
    @Composable
    override fun Representation(state: ContextMenuState, items: () -> List<ContextMenuItem>) {
        if (state.status !is ContextMenuState.Status.Open) return
        val close = { state.status = ContextMenuState.Status.Closed }
        Popup(
            popupPositionProvider = rememberCursorPositionProvider(),
            onDismissRequest = close,
            properties = PopupProperties(focusable = true),
            onKeyEvent = { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { close(); true } else false
            },
        ) {
            val shape = MaterialTheme.shapes.small
            Column(
                Modifier
                    .shadow(elevation = 6.dp, shape = shape)
                    .background(SurfaceOverlay, shape)
                    .border(1.dp, OutlineSubtle, shape)
                    .padding(vertical = 4.dp)
                    .width(IntrinsicSize.Max),
            ) {
                items().forEach { item ->
                    val interaction = remember { MutableInteractionSource() }
                    val hovered by interaction.collectIsHoveredAsState()
                    Text(
                        item.label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = OnSurfaceWarm,
                        modifier = Modifier
                            .fillMaxWidth()
                            .hoverable(interaction)
                            .background(if (hovered) AmberGlow.copy(alpha = 0.16f) else Color.Transparent)
                            .clickable(interactionSource = interaction, indication = null) {
                                close()
                                item.onClick()
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

/** The chosen theme colour, live: Settings writes it, the theme reads it. */
object ThemeAccent {
    private val state = androidx.compose.runtime.mutableStateOf(com.eumeter.desktop.store.Prefs.themeColorHex())
    var hex: String?
        get() = state.value
        set(v) { state.value = v }
}

/** Encoded image bytes → a Compose bitmap, via Skia. Null when the bytes are not a picture. */
val DesktopImageDecoder: (ByteArray) -> androidx.compose.ui.graphics.ImageBitmap? = { bytes: ByteArray ->
    runCatching {
        org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
    }.getOrNull()
}

/** ARGB pixels → an image, through Skia (premultiplied BGRA raster). */
val DesktopArgbImage: (IntArray, Int, Int) -> androidx.compose.ui.graphics.ImageBitmap? = { px: IntArray, w: Int, h: Int ->
    runCatching {
        val bytes = ByteArray(w * h * 4)
        for (i in px.indices) {
            val c = px[i]; val a = (c ushr 24) and 0xFF
            val o = i * 4
            bytes[o] = ((c and 0xFF) * a / 255).toByte()
            bytes[o + 1] = (((c ushr 8) and 0xFF) * a / 255).toByte()
            bytes[o + 2] = (((c ushr 16) and 0xFF) * a / 255).toByte()
            bytes[o + 3] = a.toByte()
        }
        org.jetbrains.skia.Image.makeRaster(org.jetbrains.skia.ImageInfo.makeN32Premul(w, h), bytes, w * 4).toComposeImageBitmap()
    }.getOrNull()
}

/** A bring-into-view spec that never scrolls — see [EumeterTheme]. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal val NoAutoScroll = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun EumeterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        // Home treated exactly as a room in the chosen colour would be,
        // except the top bar (surface tones, never the accent) — shared
        // rule with the phone (ui-core withAccent).
        // The grounds follow the day and the seasons (eu-look EuTide;
        // Settings › Appearance, on by default); accent and text never do.
        colorScheme = com.eumeter.ui.theme.accentRoles(com.eumeter.ui.theme.withAccent(com.eumeter.look.EuTide.follow(EumeterColors, true), ThemeAccent.hex), dark = true),
        typography = EumeterTypography,
        shapes = EumeterShapes,
    ) {
        CompositionLocalProvider(
            LocalScrollbarStyle provides defaultScrollbarStyle().copy(
                unhoverColor = OutlineSubtle.copy(alpha = 0.9f),
                hoverColor = AmberGlowDim,
            ),
            // Panel icons that are pictures (PanelIcon.image) decode through
            // Skia here; the shared panels never know which platform draws them.
            com.eumeter.ui.panel.LocalImageDecoder provides DesktopImageDecoder,
            com.eumeter.ui.panel.LocalArgbImage provides DesktopArgbImage,
            // NO SNAP ON CLICK, anywhere. A clickable or focusable thing
            // takes the focus when clicked, and every scrollable above it
            // then "brings it into view" — so starting a text selection in
            // a list jumped the list to wherever it thought you wanted
            // (Jim: "impossible to highlight what one wants"). On a
            // desktop with a mouse the thing you clicked is on screen by
            // definition; nothing is ever brought. The note editor keeps
            // its own caret-follow, which scrolls only when the caret moves.
            androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides NoAutoScroll,
            // This is a mouse, not a thumb: same gesture meanings, timings
            // and slop suited to the device (see PointerDialect).
            LocalPointerDialect provides PointerDialect.Mouse,
            // The pulse button draws the brand logo. Android resolves it
            // from R.drawable; desktop must hand over its own painter, and
            // until it did the button rendered nothing at all — an
            // invisible pulse button, which is what happened.
            LocalEumeterLogo provides painterResource("eumeter-icon.png"),
            LocalDismissHandler provides EscapeDismissHandler,
            LocalContextMenuRepresentation provides EumeterContextMenuRepresentation,
            // a pointer's proportions, not a thumb's: no 48 dp finger padding round buttons and boxes (eu-look EuDesk)
        ) { com.eumeter.look.EuDeskProportions(content) }
    }
}
