package com.eumeter.eureferences

import java.io.File

// A library kept as a file (the JVM's side of Library.kt, which is also compiled to JavaScript for the add-ons).

/**
 * Writes the library to [file] by its ending: .bib or .bibtex as BibTeX, anything else as CSL-JSON (the file
 * [load] reads back work for work, and the one Zotero and most reference managers import).
 */
fun ListLibrary.save(file: File) = file.writeText(ListLibrary.write(file.name, works()))

/** Reads a library file by what it holds: .bib, .json (CSL-JSON), .ris; an unknown ending is tried by its content. */
fun ListLibrary.Companion.load(file: File): ListLibrary = of(file.name, file.readText())
