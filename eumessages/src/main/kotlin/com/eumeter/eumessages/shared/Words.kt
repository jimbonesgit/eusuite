package com.eumeter.eumessages

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

/**
 * The end of one message's words, where a whole conversation is one selection (Jim, 2026-12-29: "select text across
 * several messages in a row"). Compose copies the texts of a selection glued together: this draws nothing and puts
 * each message on a line of its own.
 */
@Composable
fun WordsEnd() = Text("\n", Modifier.size(0.dp).clipToBounds().clearAndSetSemantics {})
