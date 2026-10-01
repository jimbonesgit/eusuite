package com.eumeter.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

// ── The note editor's paper and ink ──
//
// The record's palette is bright warm off-white on near-black — right for
// panels and numbers glanced at, wrong for prose stared at for an hour.
// Obsidian and VS Code both sit the EDITOR a few steps lighter than the
// chrome around it and the text a few steps dimmer than pure white: about
// a 10:1 contrast where ours was 13.6:1 (Jim, 2026-09-22: "bright white
// on pitch black"). These two are that pair, for BOTH apps; the sidebar,
// tab strip and home grid keep the record's own colours, so the writing
// area reads as a lit page inside the instrument, the way those editors do.
/** The editor's page, dark theme: warm, a step above the chrome. */
val NotePaper = Color(0xFF211D19)
/** Body text on [NotePaper]: warm grey, not off-white. */
val NoteInk = Color(0xFFD3CABE)

/** True when the current scheme is the dark one. */
@Composable
private fun schemeIsDark(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** The editor's page colour for the current theme. */
@Composable
fun notePaperColor(): Color =
    if (schemeIsDark()) NotePaper else MaterialTheme.colorScheme.surface

/** The editor's body-text colour for the current theme. */
@Composable
fun noteInkColor(): Color =
    if (schemeIsDark()) NoteInk else MaterialTheme.colorScheme.onSurface
