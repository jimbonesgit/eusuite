package com.eumeter.ui.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.panelGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.eumeter.ui.theme.BoolFalseDefault
import com.eumeter.ui.util.parseColorOrDefault
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * Decorative spacer panel — no data, no logging.
 *
 * Displays a solid block of the configured colour.  Tap triggers a brief
 * brightness flash (easter egg).  Long-press passes through to the grid's
 * edit-mode handler exactly like any other panel.
 *
 * Colour is read from [displayConfig] key "spacerColor" (CSS hex string).
 * Falls back to [BoolFalseDefault] warm grey when absent.
 */
@Composable
fun SpacerPanelContent(
    displayConfig: String,
    onLongPress: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val unlit = com.eumeter.ui.theme.TileGround.unlit
    val baseColor = remember(displayConfig, unlit) {
        runCatching {
            val hex = JSONObject(displayConfig).optString("spacerColor", "")
            parseColorOrDefault(hex, unlit)
        }.getOrDefault(unlit)
    }

    // Easter-egg: tap flashes the panel to a lighter version then fades back.
    var glowing by remember { mutableStateOf(false) }
    val flashColor = lerp(baseColor, Color.White, 0.45f)
    val displayColor by animateColorAsState(
        targetValue    = if (glowing) flashColor else baseColor,
        animationSpec  = tween(durationMillis = if (glowing) 80 else 600),
        label          = "spacerGlow",
    )

    LaunchedEffect(glowing) {
        if (glowing) {
            delay(120)
            glowing = false
        }
    }

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = displayColor,
        modifier = modifier
            .fillMaxSize()
            .panelGestures(key = displayConfig) { event ->
                when (event) {
                    is PanelGestureEvent.Tap      -> glowing = true
                    is PanelGestureEvent.EditMode -> onLongPress()
                    else                          -> Unit
                }
            },
    ) {
        Box(modifier = Modifier.fillMaxSize())
    }
}
