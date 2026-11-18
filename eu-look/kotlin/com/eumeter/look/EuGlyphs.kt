package com.eumeter.look

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The glyphs the family's shared parts need that Material's CORE icon set
 * (the one material3 brings by itself) lacks, drawn here from the same
 * outline shapes on the 24-unit grid, so this package — compiled alone into
 * euview — needs no extended icon library. Everything else is in [EuIcons].
 */
internal object EuGlyphs {
    private fun glyph(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()

    /** Open in another app. */
    val OpenWith: ImageVector by lazy {
        glyph("OpenWith", "M19,19H5V5h7V3H5c-1.11,0 -2,0.9 -2,2v14c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2v-7h-2v7zM14,3v2h3.59l-9.83,9.83 1.41,1.41L19,6.41V10h2V3h-7z")
    }

    /** Up to the parent folder (Material's ArrowUpward): never the Back arrow, which is the way you came. */
    val Up: ImageVector by lazy {
        glyph("Up", "M4,12l1.41,1.41L11,7.83V20h2V7.83l5.58,5.59L20,12l-8,-8 -8,8z")
    }

    /** Drag to move (Material's DragHandle): the grip on a row of a list that can be reordered ([EuDragColumn]). */
    val Drag: ImageVector by lazy {
        glyph("Drag", "M20,9H4v2h16V9zM4,15h16v-2H4V15z")
    }

    /** A row that leads somewhere (eumeter's ArrowForwardIos). */
    val Into: ImageVector by lazy {
        ImageVector.Builder("Into", 24.dp, 24.dp, 24f, 24f, autoMirror = true)
            .addPath(addPathNodes("M6.23,20.23L8,22l10,-10L8,2 6.23,3.77 14.46,12z"), fill = SolidColor(Color.Black)).build()
    }
}
