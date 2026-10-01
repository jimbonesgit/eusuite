package com.eumeter.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import org.junit.Test

/** What the layout answers about per-line paragraphs with a zero-width newline stand-in. */
class ParagraphLayoutProbeTest {
    @Test
    fun probe() {
        val long = "• " + "word ".repeat(60).trim()
        val text = long + "​" + "• beta"
        val annotated: AnnotatedString = buildAnnotatedString {
            append(text)
            addStyle(ParagraphStyle(textIndent = TextIndent(0.sp, 14.sp)), 0, long.length + 1)
            addStyle(ParagraphStyle(textIndent = TextIndent(0.sp, 14.sp)), long.length + 1, text.length)
        }
        val measurer = TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)
        val layout = measurer.measure(annotated, TextStyle(fontSize = 15.sp), constraints = Constraints(maxWidth = 700))
        val t = long.length + 1
        println("PROBE lines=${layout.lineCount} t=$t lineFor(t)=${layout.getLineForOffset(t)} lineFor(t-1)=${layout.getLineForOffset(t - 1)}")
        for (l in 0 until layout.lineCount) println("PROBE line $l: start=${layout.getLineStart(l)} end=${layout.getLineEnd(l)} left=${layout.getLineLeft(l)} top=${layout.getLineTop(l)} bottom=${layout.getLineBottom(l)}")
        println("PROBE x(t)=${layout.getHorizontalPosition(t, true)} x(t-1)=${layout.getHorizontalPosition(t - 1, true)}")
        val prev = layout.getLineForOffset(t) - 1
        val y = (layout.getLineTop(prev) + layout.getLineBottom(prev)) / 2f
        println("PROBE offsetAt(0,prevMid)=${layout.getOffsetForPosition(Offset(0f, y))} offsetAt(5,prevMid)=${layout.getOffsetForPosition(Offset(5f, y))} offsetAt(650,prevMid)=${layout.getOffsetForPosition(Offset(650f, y))}")
        println("PROBE offsetAt(690, line0)=${layout.getOffsetForPosition(Offset(690f, (layout.getLineTop(0) + layout.getLineBottom(0)) / 2f))}")
    }
}
