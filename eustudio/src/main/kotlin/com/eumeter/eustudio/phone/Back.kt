package com.eumeter.eustudio.phone

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

/** The phone's Back. (In a file of its own: it is Android's, and the tests that draw these screens on a computer have their own.) */
@Composable
internal fun OnBack(enabled: Boolean = true, onBack: () -> Unit) = BackHandler(enabled, onBack)
