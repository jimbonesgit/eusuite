package com.eumeter.ui.panel

import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.eumeter.ui.util.parseColorOrNull
import org.json.JSONObject

/**
 * How a panel's own text is drawn — the power-user knobs, off by default.
 *
 * A panel's type decides its layout and every default about it; this is the
 * small set of overrides for someone who wants one panel to read differently
 * — bigger, quieter, centred, in their own colour. Nothing here changes what
 * a panel MEANS, only how its words sit, which is why it can be applied
 * uniformly at the point each panel draws its name.
 *
 * Stored under "textStyle" in the panel's displayConfig, and absent entirely
 * unless something was actually changed: [NONE] round-trips to no key at
 * all, so an untouched panel's config is exactly what it was before this
 * existed, and a panel synced from a device that has never heard of text
 * styling reads as the default rather than as an override to zero.
 */
data class PanelTextStyle(
    /** Points added to (or taken off) the panel's own size. 0 = as designed. */
    val sizeDelta: Int = 0,
    /** null = the weight the panel's design chose. */
    val bold: Boolean? = null,
    val italic: Boolean = false,
    /** null = the contrast-computed content colour, which is usually right. */
    val colorHex: String? = null,
    /** null = the panel's own alignment. */
    val align: TextAlign? = null,
    /** Monospace for figures that should line up; null = the app's face. */
    val monospace: Boolean = false,
) {
    val isDefault: Boolean
        get() = sizeDelta == 0 && bold == null && !italic &&
            colorHex == null && align == null && !monospace

    /** Applies these overrides to whatever [base] the panel chose. */
    fun applyTo(base: TextStyle, fallbackColor: Color): TextStyle {
        if (isDefault) return base.copy(color = fallbackColor)
        val size: TextUnit =
            if (sizeDelta == 0 || base.fontSize == TextUnit.Unspecified) base.fontSize
            else (base.fontSize.value + sizeDelta).coerceAtLeast(6f).sp
        return base.copy(
            fontSize = size,
            fontWeight = when (bold) {
                true -> FontWeight.Bold
                false -> FontWeight.Normal
                null -> base.fontWeight
            },
            fontStyle = if (italic) androidx.compose.ui.text.font.FontStyle.Italic else base.fontStyle,
            color = colorHex?.let { parseColorOrNull(it) } ?: fallbackColor,
            textAlign = align ?: base.textAlign,
            fontFamily = if (monospace) FontFamily.Monospace else base.fontFamily,
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        if (sizeDelta != 0) put("sizeDelta", sizeDelta)
        bold?.let { put("bold", it) }
        if (italic) put("italic", true)
        colorHex?.let { put("colorHex", it) }
        align?.let { put("align", it.toStoredName()) }
        if (monospace) put("monospace", true)
    }

    companion object {
        val NONE = PanelTextStyle()

        /** Reads the block out of a panel's displayConfig; NONE when absent. */
        fun of(displayConfig: String?): PanelTextStyle {
            if (displayConfig.isNullOrBlank()) return NONE
            val obj = runCatching { JSONObject(displayConfig) }.getOrNull() ?: return NONE
            val ts = obj.optJSONObject("textStyle") ?: return NONE
            return PanelTextStyle(
                sizeDelta = ts.optInt("sizeDelta", 0).coerceIn(-8, 16),
                bold = if (ts.has("bold")) ts.optBoolean("bold") else null,
                italic = ts.optBoolean("italic", false),
                colorHex = ts.optString("colorHex", "").takeIf { it.isNotBlank() },
                align = ts.optString("align", "").takeIf { it.isNotBlank() }?.toTextAlign(),
                monospace = ts.optBoolean("monospace", false),
            )
        }

        /** Writes (or removes) the block on a displayConfig string. */
        fun apply(displayConfig: String?, style: PanelTextStyle): String {
            val obj = runCatching { JSONObject(displayConfig ?: "{}") }.getOrNull() ?: JSONObject()
            if (style.isDefault) obj.remove("textStyle") else obj.put("textStyle", style.toJson())
            return obj.toString()
        }
    }
}

/** Stored as a name, so the value survives a Compose enum changing shape. */
private fun TextAlign.toStoredName(): String = when (this) {
    TextAlign.Center -> "center"
    TextAlign.End -> "end"
    else -> "start"
}

private fun String.toTextAlign(): TextAlign? = when (this) {
    "center" -> TextAlign.Center
    "end" -> TextAlign.End
    "start" -> TextAlign.Start
    else -> null
}

/** A tile's last, least needed line: there when its whole height fits under what stands above it, and not at all when it
 *  would be cut through the letters (Jim, 2026-12-20: "text often cut off at sizes"). */
fun androidx.compose.ui.Modifier.wholeOrNothing(): androidx.compose.ui.Modifier = this.then(
    androidx.compose.ui.Modifier.layout { m, c ->
        val p = m.measure(c.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
        if (c.hasBoundedHeight && p.height > c.maxHeight) layout(0, 0) {} else layout(p.width, p.height) { p.place(0, 0) }
    },
)
