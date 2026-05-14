package com.eumeter.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val EumeterShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),   // chips, badges
    small       = RoundedCornerShape(8.dp),
    medium      = RoundedCornerShape(12.dp), // panels, cards
    large       = RoundedCornerShape(20.dp), // bottom sheets, overlays
    extraLarge  = RoundedCornerShape(28.dp), // full-screen sheets
)
