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

    /** Down (Material's ArrowDownward): a list sorted descending ([EuSortButton], [EuSortHead]). */
    val Down: ImageVector by lazy {
        glyph("Down", "M20,12l-1.41,-1.41L13,16.17V4h-2v12.17l-5.58,-5.59L4,12l8,8l8,-8z")
    }

    /** Shown as a list (Material's outlined ViewList, mirrored for right-to-left as Material's is). */
    val ListView: ImageVector by lazy {
        ImageVector.Builder("ListView", 24.dp, 24.dp, 24f, 24f, autoMirror = true)
            .addPath(addPathNodes("M3,5v14h18V5H3zM7,7v2H5V7H7zM5,13v-2h2v2H5zM5,15h2v2H5V15zM19,17H9v-2h10V17zM19,13H9v-2h10V13zM19,9H9V7h10V9z"), fill = SolidColor(Color.Black)).build()
    }

    /** Shown as a grid (Material's outlined GridView). */
    val GridView: ImageVector by lazy {
        glyph("GridView", "M3,3v8h8V3H3zM9,9H5V5h4V9zM3,13v8h8v-8H3zM9,19H5v-4h4V19zM13,3v8h8V3H13zM19,9h-4V5h4V9zM13,13v8h8v-8H13zM19,19h-4v-4h4V19z")
    }

    /** A row that leads somewhere (eumeter's ArrowForwardIos). */
    val Into: ImageVector by lazy {
        ImageVector.Builder("Into", 24.dp, 24.dp, 24f, 24f, autoMirror = true)
            .addPath(addPathNodes("M6.23,20.23L8,22l10,-10L8,2 6.23,3.77 14.46,12z"), fill = SolidColor(Color.Black)).build()
    }
}
