package com.eumeter.desktop.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.io.File
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/**
 * A PROGRAM'S OWN ICON on a widget linked to it (Jim, 2026-10-28:
 * "update to the local program once picked, so it's not just all the
 * same icon"). The menu entry names an icon — an absolute file, or a
 * theme name looked up the freedesktop way: hicolor first, then any
 * theme, biggest raster first, scalable SVG after; pixmaps last. PNGs
 * decode through Skia; an SVG is rendered at 128 px. Found once per
 * name, misses remembered.
 */
object DesktopIcons {
    private val cache = ConcurrentHashMap<String, Optional<ImageBitmap>>()
    /** The phone caches its panel icons at 216 px; the same here, so a
     *  one-cell full-bleed logo is not an upscaled 128. */
    private const val SIZE = 216

    fun load(icon: String?): ImageBitmap? {
        val key = icon?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return cache.getOrPut(key) { Optional.ofNullable(runCatching { find(key)?.let(::decode) }.getOrNull()) }.orElse(null)
    }

    private fun home() = System.getProperty("user.home")

    private fun iconRoots(): List<File> {
        val dataHome = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "${home()}/.local/share"
        val dataDirs = (System.getenv("XDG_DATA_DIRS")?.takeIf { it.isNotBlank() } ?: "/usr/local/share:/usr/share")
            .split(':').filter { it.isNotBlank() }
        return (listOf(dataHome) + dataDirs + listOf("/var/lib/flatpak/exports/share", "${home()}/.local/share/flatpak/exports/share"))
            .map { File(it, "icons") } + File("/var/lib/snapd/desktop/icons") + File("${home()}/.icons")
    }

    private val sizes = listOf("256x256", "192x192", "128x128", "96x96", "64x64", "48x48", "scalable", "symbolic")
    private val exts = listOf("png", "svg", "xpm")

    /** The file for [name]: an absolute path as given, else a theme lookup. */
    fun find(name: String): File? {
        if (name.startsWith("/")) return File(name).takeIf { it.isFile }
        val bare = name.removeSuffix(".png").removeSuffix(".svg").removeSuffix(".xpm")
        val roots = iconRoots().filter { it.isDirectory }
        // hicolor, then every other theme — the person's theme may be any of them.
        val themes = roots.flatMap { root ->
            val all = root.listFiles { f -> f.isDirectory }?.map { it }.orEmpty()
            (all.filter { it.name == "hicolor" } + all.filter { it.name != "hicolor" })
        }
        for (size in sizes) for (theme in themes) {
            val dir = File(theme, "$size/apps")
            for (ext in exts) File(dir, "$bare.$ext").takeIf { it.isFile }?.let { return it }
            // Some themes nest the size the other way round (apps/48).
            for (ext in exts) File(theme, "apps/${size.substringBefore('x')}/$bare.$ext").takeIf { it.isFile }?.let { return it }
        }
        for (dir in listOf(File("/usr/share/pixmaps"), File("/usr/local/share/pixmaps"))) {
            for (ext in exts) File(dir, "$bare.$ext").takeIf { it.isFile }?.let { return it }
        }
        return null
    }

    private fun decode(f: File): ImageBitmap? = runCatching {
        val bytes = f.readBytes()
        val image = if (f.name.endsWith(".svg", ignoreCase = true)) {
            val dom = org.jetbrains.skia.svg.SVGDOM(org.jetbrains.skia.Data.makeFromBytes(bytes))
            // An SVG with a fixed width/height and no viewBox (Studio's:
            // 128×128) draws at THAT size in the corner of any container;
            // the canvas is scaled from its own size up to the square.
            val root = dom.root
            fun side(len: org.jetbrains.skia.svg.SVGLength?): Float =
                len?.takeIf { it.unit == org.jetbrains.skia.svg.SVGLengthUnit.NUMBER || it.unit == org.jetbrains.skia.svg.SVGLengthUnit.PX }
                    ?.value?.takeIf { it > 0f } ?: SIZE.toFloat()
            val iw = side(root?.width); val ih = side(root?.height)
            dom.setContainerSize(iw, ih)
            val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(SIZE, SIZE)
            surface.canvas.scale(SIZE / iw, SIZE / ih)
            dom.render(surface.canvas)
            surface.makeImageSnapshot()
        } else {
            org.jetbrains.skia.Image.makeFromEncoded(bytes)
        }
        tile(image).toComposeImageBitmap()
    }.getOrNull()

    /**
     * The icon on a transparent square at the phone's own scale (aspect
     * kept). Nothing more (Jim, 2026-10-28: no adaptive ground;
     * 2026-10-29: no inset beyond what the phone's mask gives).
     */
    private fun tile(image: org.jetbrains.skia.Image): org.jetbrains.skia.Image {
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(SIZE, SIZE)
        surface.canvas.clear(0x00000000)
        // THE PHONE'S SCALE: an adaptive icon's art sits in the safe zone of
        // its mask (66 of 72), so a phone logo spans ~92 % of its square; a
        // desktop PNG spans all of it. Drawn at that same share here, so
        // the two match — not the earlier 66 % inset, which made every
        // desktop logo sit small (Jim, 2026-10-29: "some buffer that
        // mobile doesn't"; then "slightly too large, shrink them slightly").
        val inner = SIZE * (66f / 72f)
        val scale = inner / maxOf(image.width, image.height).toFloat()
        val dw = image.width * scale; val dh = image.height * scale
        val dst = org.jetbrains.skia.Rect.makeXYWH((SIZE - dw) / 2f, (SIZE - dh) / 2f, dw, dh)
        surface.canvas.drawImageRect(
            image, org.jetbrains.skia.Rect.makeWH(image.width.toFloat(), image.height.toFloat()), dst,
            org.jetbrains.skia.SamplingMode.LINEAR, null, true,
        )
        return surface.makeImageSnapshot()
    }
}
