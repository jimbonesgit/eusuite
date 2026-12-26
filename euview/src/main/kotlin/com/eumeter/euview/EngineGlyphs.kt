package com.eumeter.euview

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The few page tools Material's core icons have no glyph for, drawn in the
 * same outlined 24 dp style (2 px strokes) as the family's EuGlyphs: night,
 * and the PDF's annotating tools.
 */
object EngineGlyphs {
    /** Night pages: a crescent moon. */
    val Night: ImageVector by lazy {
        ImageVector.Builder("Night", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(20f, 14.5f)
                arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 9.5f, y1 = 4f)
                arcTo(7f, 7f, 0f, isMoreThanHalf = false, isPositiveArc = false, x1 = 20f, y1 = 14.5f)
                close()
            }
        }.build()
    }

    private fun stroked(name: String, autoMirror: Boolean = false, draw: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = draw)
        }.build()

    private fun filled(name: String, pathData: String, autoMirror: Boolean = false): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror).apply {
            addPath(androidx.compose.ui.graphics.vector.addPathNodes(pathData), fill = SolidColor(Color.Black))
        }.build()

    /** Highlight: a marker, its chisel tip on a line. */
    val Highlight: ImageVector by lazy {
        stroked("Highlight") {
            moveTo(15f, 3.5f); lineTo(20.5f, 9f); lineTo(12f, 17.5f); lineTo(8.5f, 17.5f); lineTo(6.5f, 15.5f); lineTo(6.5f, 12f); close()
            moveTo(6.5f, 15.5f); lineTo(4f, 18f)
            moveTo(3f, 21f); lineTo(21f, 21f)
        }
    }

    /** Text on the page: a T. */
    val TextBox: ImageVector by lazy {
        stroked("TextBox") {
            moveTo(5f, 7f); lineTo(5f, 4.5f); lineTo(19f, 4.5f); lineTo(19f, 7f)
            moveTo(12f, 4.5f); lineTo(12f, 19.5f)
            moveTo(9f, 19.5f); lineTo(15f, 19.5f)
        }
    }

    /** Draw: a line drawn freehand. */
    val Draw: ImageVector by lazy {
        stroked("Draw") {
            moveTo(3f, 16f)
            curveTo(5.5f, 9f, 8f, 8.5f, 9.5f, 12.5f)
            curveTo(11f, 16.5f, 12.5f, 18f, 15f, 13f)
            curveTo(16.5f, 10f, 18.5f, 9f, 21f, 11f)
        }
    }

    /** A picture placed on the page: a frame with a hill and a sun. */
    val Picture: ImageVector by lazy {
        stroked("Picture") {
            moveTo(4f, 5f); lineTo(20f, 5f); lineTo(20f, 19f); lineTo(4f, 19f); close()
            moveTo(4f, 16.5f); lineTo(9f, 11.5f); lineTo(13f, 15.5f); lineTo(15.5f, 13f); lineTo(20f, 17.5f)
            moveTo(16f, 7.5f); arcTo(1.5f, 1.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 16f, y1 = 10.5f)
            arcTo(1.5f, 1.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 16f, y1 = 7.5f)
        }
    }

    /** Sign: a signature's loops over the line it is written on. */
    val Sign: ImageVector by lazy {
        stroked("Sign") {
            moveTo(3f, 14f)
            curveTo(4.5f, 5.5f, 8f, 5.5f, 8f, 10.5f)
            curveTo(8f, 15.5f, 11f, 15.5f, 12f, 11f)
            curveTo(12.8f, 8f, 15f, 8f, 15.5f, 11f)
            curveTo(16f, 13.5f, 18.5f, 13f, 21f, 9.5f)
            moveTo(4f, 19.5f); lineTo(20f, 19.5f)
        }
    }

    /** Undo / Redo: Material's AutoMirrored Undo and Redo (the family's table, docs/FAMILY_UI.md), drawn here
     *  because euview carries only Material's core icons. */
    val Undo: ImageVector by lazy {
        filled("Undo", "M12.5,8c-2.65,0 -5.05,0.99 -6.9,2.6L2,7v9h9l-3.62,-3.62c1.39,-1.16 3.16,-1.88 5.12,-1.88 3.54,0 6.55,2.31 7.6,5.5l2.37,-0.78C21.08,11.03 17.15,8 12.5,8z", autoMirror = true)
    }
    val Redo: ImageVector by lazy {
        filled("Redo", "M18.4,10.6C16.55,8.99 14.15,8 11.5,8c-4.65,0 -8.58,3.03 -9.96,7.22L3.9,16c1.05,-3.19 4.05,-5.5 7.6,-5.5 1.95,0 3.73,0.72 5.12,1.88L13,16h9V7l-3.6,3.6z", autoMirror = true)
    }
}
