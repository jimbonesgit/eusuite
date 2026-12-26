package com.eumeter.desktop.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.eumeter.common.EuApps
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/**
 * A FAMILY APP'S TILE drawn as the phone draws it (Jim, 2026-12-19: "the same app, so same logo, in same size, as in
 * same grid, is totally different in desktop and mobile … on desktop a lot of them dont even fit in the square they
 * have. should be nearly identical in principle really same logos same grid same all that").
 *
 * Until now the desktop used each program's menu icon: a rounded dark square of its own, drawn by each app's
 * installer at its own size, scaled into the tile. The phone's eumeter draws a family app as its adaptive icon's
 * foreground alone, the middle 72 of 108 units, on nothing (AndroidWidgets.iconOf). These are those same drawings,
 * from the same phone vectors, at the same 216 px: `python3 scripts/family_icons.py tiles` writes
 * ui-core/src/marks/family-marks/<app>.png (run it whenever a mark changes); the phone app carries the same files, for
 * the apps that are not on it.
 */
object FamilyMarks {
    private val cache = ConcurrentHashMap<String, Optional<ImageBitmap>>()

    fun of(app: EuApps.App): ImageBitmap? = cache.getOrPut(app.name) {
        Optional.ofNullable(runCatching {
            FamilyMarks::class.java.getResourceAsStream("/family-marks/${app.name}.png")?.use {
                org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap()
            }
        }.getOrNull())
    }.orElse(null)

    /** [of], when it was read already. */
    fun read(app: EuApps.App): ImageBitmap? = cache[app.name]?.orElse(null)

    /** The family app a menu entry or program belongs to (its .desktop id or Exec's program name), if any. */
    fun appOf(program: DesktopApp?): EuApps.App? {
        program ?: return null
        return EuApps.forTarget(program.exec) ?: program.id.removeSuffix(".desktop").takeIf { it.isNotBlank() }?.let { EuApps.byProgram(it) ?: EuApps.byName(it) }
    }
}
