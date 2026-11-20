package com.eumeter.euview

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.BoldHighlight
import dev.snipme.highlights.model.ColorHighlight
import dev.snipme.highlights.model.SyntaxLanguage
import dev.snipme.highlights.model.SyntaxTheme

/**
 * CODE IN COLOUR (docs/EUVIEW.md, "Text, code and Markdown"): Highlights
 * (SnipMe, Apache-2.0) finds the keywords, strings, numbers and comments; the
 * colours are the family's — amber keywords, muted comments — never a
 * foreign editor theme. Handed to the shared text viewer as
 * FilePlatform.highlight, so code inside an archive is coloured too.
 */
object CodeColours {

    /** The language a file is written in, by its extension; DEFAULT colours strings, numbers and comments only. */
    fun languageOf(ext: String): SyntaxLanguage = when (ext.lowercase()) {
        "kt", "kts", "gradle" -> SyntaxLanguage.KOTLIN
        "java", "groovy", "scala" -> SyntaxLanguage.JAVA
        "c", "h" -> SyntaxLanguage.C
        "cpp", "cc", "cxx", "hpp", "hh", "mm", "m" -> SyntaxLanguage.CPP
        "cs" -> SyntaxLanguage.CSHARP
        "rs" -> SyntaxLanguage.RUST
        "go" -> SyntaxLanguage.GO
        "swift" -> SyntaxLanguage.SWIFT
        "dart" -> SyntaxLanguage.DART
        "py", "pyw" -> SyntaxLanguage.PYTHON
        "rb" -> SyntaxLanguage.RUBY
        "php" -> SyntaxLanguage.PHP
        "js", "mjs", "cjs", "jsx", "vue", "svelte" -> SyntaxLanguage.JAVASCRIPT
        "ts", "tsx" -> SyntaxLanguage.TYPESCRIPT
        "pl", "pm" -> SyntaxLanguage.PERL
        "sh", "bash", "zsh", "fish", "env" -> SyntaxLanguage.SHELL
        "coffee" -> SyntaxLanguage.COFFEESCRIPT
        else -> SyntaxLanguage.DEFAULT
    }

    /** The family's syntax colours: text in onSurface, keywords in the accent, the rest from the palette's quiet tones. */
    fun theme(dark: Boolean): SyntaxTheme = if (dark) SyntaxTheme(
        key = "eu-dark",
        code = 0xE4DACD, keyword = 0xD4860A, string = 0x9DBF7A, literal = 0xE0A15A,
        comment = 0x8A7A6B, metadata = 0xC9A26B, multilineComment = 0x8A7A6B, punctuation = 0xB8AC9F, mark = 0xE4DACD,
    ) else SyntaxTheme(
        key = "eu-light",
        code = 0x1A130A, keyword = 0x8A5500, string = 0x4F6B2A, literal = 0x9A4F12,
        comment = 0x7A6E62, metadata = 0x7A5A2A, multilineComment = 0x7A6E62, punctuation = 0x5E544A, mark = 0x1A130A,
    )

    /** [code] with its syntax coloured; null when there is nothing to colour (or the highlighter gave up). */
    fun colour(code: String, ext: String, dark: Boolean): AnnotatedString? {
        if (code.isEmpty()) return null
        val found = runCatching {
            Highlights.Builder().code(code).language(languageOf(ext)).theme(theme(dark)).build().getHighlights()
        }.getOrNull() ?: return null
        if (found.isEmpty()) return null
        return buildAnnotatedString {
            append(code)
            for (h in found) {
                val start = h.location.start.coerceIn(0, code.length)
                val end = h.location.end.coerceIn(start, code.length)
                if (start == end) continue
                when (h) {
                    is ColorHighlight -> addStyle(SpanStyle(color = Color(0xFF000000.toInt() or h.rgb)), start, end)
                    is BoldHighlight -> addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), start, end)
                }
            }
        }
    }
}
