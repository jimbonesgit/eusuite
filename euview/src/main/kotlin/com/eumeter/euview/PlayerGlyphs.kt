package com.eumeter.euview

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The player's icons that Material's core set lacks (euview carries no icon
 * library): Material's own paths (Apache 2.0), drawn as vectors so they never
 * turn into emoji the way text glyphs do on some phones (FAMILY_UI §4).
 */
internal object PlayerGlyphs {
    val Play by lazy { glyph("Play", "M8,5v14l11,-7z") }
    val Pause by lazy { glyph("Pause", "M6,19h4V5H6v14zM14,5v14h4V5h-4z") }
    /** Material's Replay; the "10" is written over it. Mirrored for forward. */
    val Replay by lazy {
        glyph("Replay", "M12,5V1L7,6l5,5V7c3.31,0 6,2.69 6,6s-2.69,6 -6,6 -6,-2.69 -6,-6H4c0,4.42 3.58,8 8,8s8,-3.58 8,-8 -3.58,-8 -8,-8z")
    }
    val Fullscreen by lazy {
        glyph("Fullscreen", "M7,14H5v5h5v-2H7v-3zM5,10h2V7h3V5H5v5zM17,17h-3v2h5v-5h-2v3zM14,5v2h3v3h2V5h-5z")
    }
    val FullscreenExit by lazy {
        glyph("FullscreenExit", "M5,16h3v3h2v-5H5v2zM8,8H5v2h5V5H8v3zM14,19h2v-3h3v-2h-5v5zM16,8V5h-2v5h5V8h-3z")
    }
    val Pip by lazy {
        glyph("PictureInPicture", "M19,11h-8v6h8v-6zM23,19V4.98C23,3.88 22.1,3 21,3H3c-1.1,0 -2,0.88 -2,1.98V19c0,1.1 0.9,2 2,2h18c1.1,0 2,-0.9 2,-2zM21,19.02H3V4.97h18v14.05z")
    }
    /** Material's SkipPrevious / SkipNext: the folder's file before, and after. */
    val Previous by lazy { glyph("SkipPrevious", "M6,6h2v12H6zM9.5,12l8.5,6V6z") }
    val Next by lazy { glyph("SkipNext", "M6,18l8.5,-6L6,6v12zM16,6v12h2V6h-2z") }
    val Music by lazy {
        glyph("MusicNote", "M12,3v10.55c-0.59,-0.34 -1.27,-0.55 -2,-0.55 -2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4V7h4V3h-6z")
    }

    private fun glyph(name: String, d: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(addPathNodes(d), fill = SolidColor(Color.Black))
            .build()
}
