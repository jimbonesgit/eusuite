package com.eumeter.look

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import com.eumeter.common.EuLink

/**
 * CROSSLINKS (docs/FAMILY_UI.md, "One thing named in another app"): where a
 * screen names a thing that lives in another family app, the name opens it.
 * The app's start says how ([LocalEuOpen]: eu-seam's EuSeam.open on the
 * phone, eu-desk's FamilyOpen.openAsync on a computer).
 */
val LocalEuOpen = staticCompositionLocalOf<(EuLink) -> Unit> { {} }

private val ADDRESS = Regex("""https?://[^\s<>"]+|\bwww\.[^\s<>"]+|\beu://[^\s<>"]+""", RegexOption.IGNORE_CASE)

/** Where the addresses in [text] stand: a closing bracket or the sentence's own full stop is not part of one. */
fun euAddresses(text: String): List<IntRange> = ADDRESS.findAll(text).mapNotNull { m ->
    var s = m.value.trimEnd('.', ',', '!', '?', ';', ':', '\'')
    while (s.endsWith(')') && s.count { it == ')' } > s.count { it == '(' }) s = s.dropLast(1).trimEnd('.', ',', '!', '?', ';', ':', '\'')
    if (s.substringAfter("://", s).removePrefix("www.").isBlank()) null else m.range.first until m.range.first + s.length
}.toList()

/** [text] with its web addresses (the person's own browser) and family links ([open]) made pressable; the words stay as written. */
fun euLinked(text: String, color: Color, open: (EuLink) -> Unit): AnnotatedString = buildAnnotatedString {
    append(text)
    val look = TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))
    for (r in euAddresses(text)) {
        val at = text.substring(r)
        if (EuLink.looksLike(at)) {
            val link = EuLink.parse(at) ?: continue
            addLink(LinkAnnotation.Clickable("eu", look) { open(link) }, r.first, r.last + 1)
        } else addLink(LinkAnnotation.Url(if (at.startsWith("www.", ignoreCase = true)) "https://$at" else at, look), r.first, r.last + 1)
    }
}

/** Words the person (or a file of theirs) wrote, with the addresses in them pressable. */
@Composable
fun EuLinkedText(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyMedium, color: Color = Color.Unspecified) {
    val open = LocalEuOpen.current
    val accent = MaterialTheme.colorScheme.primary
    Text(remember(text, accent, open) { euLinked(text, accent, open) }, modifier, style = style, color = color)
}
