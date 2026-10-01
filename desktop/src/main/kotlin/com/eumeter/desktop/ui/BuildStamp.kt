package com.eumeter.desktop.ui

/** What is running: version and build time, from a resource the build writes. */
object BuildStamp {
    val text: String by lazy {
        runCatching {
            BuildStamp::class.java.classLoader.getResourceAsStream("build-stamp.txt")
                ?.bufferedReader()?.readText()?.trim()
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "1.5.30 \u00b7 build time unknown"
    }
}
