package com.eumeter.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.dp
import com.eumeter.ui.grid.freeRightClick
import com.eumeter.ui.cabinet.mouseButtons
import org.junit.Assert.assertEquals
import org.junit.Test

/** ONE PRESS IS ONE THING (Jim, 2026-12-17): a row's right click is its menu, and never the home's "arrange" under it too. */
@OptIn(ExperimentalComposeUiApi::class)
class OnePressOneThingTest {
    @Test fun `a right click on a row is the row's alone, one on empty space is the home's`() {
        val did = ArrayList<String>()
        val scene = ImageComposeScene(200, 200) {
            Box(Modifier.fillMaxSize().freeRightClick { did += "arrange" }) {
                Box(Modifier.fillMaxWidth().height(50.dp).mouseButtons(onSecondary = { did += "menu" }))
            }
        }
        try {
            fun press(y: Float) {
                scene.render()
                scene.sendPointerEvent(PointerEventType.Press, Offset(100f, y), button = PointerButton.Secondary, buttons = PointerButtons(isSecondaryPressed = true))
                scene.sendPointerEvent(PointerEventType.Release, Offset(100f, y), button = PointerButton.Secondary)
                scene.render()
            }
            press(20f); assertEquals(listOf("menu"), did)
            press(150f); assertEquals(listOf("menu", "arrange"), did)
        } finally { scene.close() }
    }
}
