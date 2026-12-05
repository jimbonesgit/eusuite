package com.eumeter.eustudio

import java.io.File

/**
 * THE TOOLS WITHOUT THE WINDOW, for whoever edits a project's files by hand
 * (a helper such as Claude Code, or a person): check the files, read back
 * what they say, hear the result as a WAV.
 *
 *     validate <project folder>             every problem, with its file and field
 *     describe <project folder>             the project in plain words
 *     render   <project folder> <out.wav>   the whole piece as sound
 *     new      <project folder> [name]      a starting project in an empty folder
 */
object Tool {
    const val USAGE = "usage:\n" +
        "  validate <project folder>            check the files; says each problem with its file and field\n" +
        "  describe <project folder>            the project in plain words: tracks, patterns, what plays when\n" +
        "  render <project folder> <out.wav>    the whole piece as a WAV file (16-bit stereo, 44100 Hz)\n" +
        "  new <project folder> [name]          a starting project in a new or empty folder\n"

    /** Runs one command, writing to [out]; 0 when all is well, 1 when the project has errors, 2 when the command was not understood. */
    fun run(args: List<String>, out: Appendable): Int {
        val cmd = args.getOrNull(0)
        val folder = args.getOrNull(1)?.let(::File)
        if (cmd == null || folder == null || cmd !in setOf("validate", "describe", "render", "new")) { out.append(USAGE); return 2 }
        if (cmd == "new") {
            if (File(folder, ProjectFiles.PROJECT).exists()) { out.append("${folder.path} already holds a project\n"); return 1 }
            ProjectFiles.write(folder, Starter.project(args.getOrNull(2) ?: folder.absoluteFile.name))
            ProjectFiles.layFormatDoc(folder)
            out.append("a new project in ${folder.path}\n")
            return 0
        }
        if (!folder.isDirectory) { out.append("${folder.path} is not a folder\n"); return 1 }
        val loaded = ProjectFiles.read(folder)
        val errors = loaded.errors
        when (cmd) {
            "validate" -> {
                for (p in loaded.problems) out.append(p.toString()).append('\n')
                out.append(if (errors.isEmpty()) "ok: nothing wrong" + (if (loaded.problems.isEmpty()) "" else " (${loaded.problems.size} to note)") + "\n"
                    else "${errors.size} ${if (errors.size == 1) "problem" else "problems"}\n")
            }
            "describe" -> {
                val p = loaded.project
                if (p != null) out.append(Describe.project(p))
                if (errors.isNotEmpty()) {
                    out.append("\nProblems (${errors.size}):\n")
                    for (e in errors) out.append("  ").append(e.toString()).append('\n')
                }
            }
            "render" -> {
                val target = args.getOrNull(2)?.let(::File) ?: run { out.append(USAGE); return 2 }
                val p = loaded.project ?: run { for (e in errors) out.append(e.toString()).append('\n'); return 1 }
                val r = Render.toWav(p, folder, target)
                out.append("${target.path}: ${Json.number(Math.round(r.seconds * 100.0) / 100.0)} seconds, loudest sample ${Json.number(Math.round(r.peak * 1000.0) / 1000.0)}")
                // said so that a helper turns something down instead of leaving the ceiling to squash it
                out.append(when {
                    r.peak > 1f -> " (too loud: the master's ceiling is squashing it; lower a gain)\n"
                    r.peak > Engine.CEILING_KNEE -> " (loud: the peaks are being rounded off by the master's ceiling)\n"
                    r.peak == 0f -> " (silent)\n"
                    else -> "\n"
                })
                for (e in errors) out.append(e.toString()).append('\n')
            }
        }
        return if (errors.isEmpty()) 0 else 1
    }
}

fun main(args: Array<String>) {
    val b = StringBuilder()
    val code = Tool.run(args.toList(), b)
    print(b)
    System.exit(code)
}
