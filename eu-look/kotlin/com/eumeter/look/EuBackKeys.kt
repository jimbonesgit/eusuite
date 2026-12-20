package com.eumeter.look

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

/**
 * THE KEYS THAT GO BACK ON THE COMPUTER, the same in every family app: Escape (close this) and
 * Alt+Left (what every browser and file manager there answers to). The mouse's back button is
 * `euMouseBack` (eu-look/desktop).
 */
fun euIsBackKey(e: KeyEvent): Boolean =
    e.type == KeyEventType.KeyDown && (e.key == Key.Escape || (e.isAltPressed && e.key == Key.DirectionLeft))
