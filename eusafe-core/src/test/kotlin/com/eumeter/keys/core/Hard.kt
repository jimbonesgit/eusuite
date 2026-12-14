package com.eumeter.keys.core

import com.eumeter.common.SafeFile
import java.io.File
import java.security.SecureRandom

/**
 * What the hardening suite (docs/EUSAFE.md §14.3) shares: its time budget and seeds, a random source that
 * repeats, a vault's state as one comparable text, a folder as one comparable map, and the crash seam.
 *
 * BUDGETS. Every property and fuzz test runs for a few seconds by default so the ordinary test task stays
 * short. `EUSAFE_SOAK=<seconds>` (an environment variable, read by eusafe-core/build.gradle.kts) gives each of
 * them that long instead. Seeds run upward from `EUSAFE_SEED` (default below); a failure names its seed, and
 * `EUSAFE_SEED=<that>` runs it first.
 */
object Hard {
    val soakSeconds: Long? = System.getProperty("eusafe.soak")?.toLongOrNull()
    val seed0: Long = System.getProperty("eusafe.seed")?.toLongOrNull() ?: 20261214L

    /**
     * The random source of one seed. The seed is stirred first: java.util.Random started from neighbouring seeds
     * gives nearly the same first draws, so a suite counting seeds upward would try one kind of case thousands of times.
     */
    fun rng(seed: Long): java.util.Random {
        var z = seed + -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return java.util.Random(z xor (z ushr 31))
    }

    /**
     * A cost of the passphrase's stretching for tests that are not about the stretching: Argon2id as written,
     * 64 KiB and one pass instead of 64 MiB and three (the full cost is 0.2 s a try: Argon2Test pays it).
     */
    val LIGHT = PassphraseWrap.Cost(memoryKiB = 64, passes = 1, lanes = 1)

    fun budgetMs(defaultMs: Long): Long = soakSeconds?.let { it * 1000 } ?: defaultMs

    /**
     * [body] once per seed, from [seed0] upward, until the budget is spent and at least [atLeast] have run.
     * A failure is thrown again with the seed in front. Prints and returns how many ran.
     */
    fun seeds(name: String, defaultMs: Long, atLeast: Int, body: (Long) -> Unit): Int {
        val until = System.currentTimeMillis() + budgetMs(defaultMs)
        var n = 0
        while (n < atLeast || System.currentTimeMillis() < until) {
            val seed = seed0 + n
            try { body(seed) } catch (t: Throwable) {
                throw AssertionError("$name FAILED at seed $seed (run again with EUSAFE_SEED=$seed): ${t.message ?: t.javaClass.simpleName}", t)
            }
            n++
        }
        say(name, "$n cases from seed $seed0")
        return n
    }

    /** One line in the test's output, and in build/hardening-counts.txt for whoever wants the figures. */
    fun say(name: String, what: String) {
        val line = "[hardening] $name: $what"
        println(line)
        runCatching { File("build").mkdirs(); File("build/hardening-counts.txt").appendText(line + "\n") }
    }

    /** A SecureRandom that repeats: the same seed gives the same bytes (nonces, ids), so a run can be replayed. */
    class Seeded(seed: Long) : SecureRandom() {
        private val r = rng(seed)
        override fun nextBytes(bytes: ByteArray) = r.nextBytes(bytes)
    }

    /** A vault's whole state as one text: every entry by id, every version in its order, each as [VaultReader.canon]. */
    fun fingerprint(state: VaultState): String = state.entries.sortedBy { it.uid }.joinToString("\n") { h ->
        h.uid + (if (h.deleted) " (deleted)" else "") + "\n" + h.versions.joinToString("\n") { "  " + VaultReader.canon(it.json) }
    }

    /** Every version in [state], as text, for "is everything of A in B". */
    fun versions(state: VaultState): Set<String> = state.entries.flatMap { h -> h.versions.map { VaultReader.canon(it.json) } }.toSet()

    /** Every file under [dir], by its path below it, as its bytes in hex: two trees are the same when these are. */
    fun tree(dir: File): Map<String, String> = dir.walkTopDown().filter { it.isFile }
        .associate { it.relativeTo(dir).path to it.readBytes().joinToString("") { b -> "%02x".format(b) } }.toSortedMap()

    fun copyTree(from: File, to: File) { from.copyRecursively(to, overwrite = true) }

    /**
     * THE CRASH SEAM (eu-common `SafeFile.faults`). Counts every step of every safe write; with [killAt] set it
     * ends the "process" before that step, or, where that step writes bytes and [cut] is 0 or more, after [cut]
     * of them reached the file. Once dead it stays dead: a caller that swallowed the death and went on writes
     * nothing more, as a killed process writes nothing more.
     */
    class Crash(private val killAt: Int = -1, private val cut: Int = -1) : SafeFile.Faults {
        class Step(val name: String, val file: File, var bytes: Int = -1)
        val steps = ArrayList<Step>()
        @Volatile var dead = false
        /** The file a cut write was writing, and how many of its bytes never arrived. */
        var cutFile: File? = null; var missing = 0

        @Synchronized override fun before(step: String, file: File) {
            if (dead) throw SafeFile.Killed("already dead")
            val i = steps.size
            steps += Step(step, file)
            if (i == killAt && !(step == "write" && cut >= 0)) { dead = true; throw SafeFile.Killed("killed before $step of ${file.name}") }
        }

        @Synchronized override fun cut(file: File, n: Int): Int {
            steps.last().bytes = n
            if (steps.size - 1 != killAt || cut < 0) return n
            dead = true; cutFile = file; missing = n - minOf(cut, n)
            return minOf(cut, n)
        }
    }

    /** The byte counts to cut a write of [n] bytes at: all of them when [every] or it is short, else both ends and a stride between. */
    fun cuts(n: Int, every: Boolean, stride: Int = 37): List<Int> =
        if (every || n <= 160) (0 until n).toList()
        else ((0 until 64) + (64 until n - 64 step stride) + (n - 64 until n)).distinct()

    /**
     * recovery/Recover.java run as a program of its own: compiled once with the JDK's own compiler and NOTHING
     * on its class path, then started with an empty environment, a home folder that holds nothing and that as
     * its working folder. So it is shown to need a JDK and the vault folder, and no file of eusafe's.
     * (RecoverToolTest runs it the way the README says, `java Recover.java`; this way is the same program,
     * quicker to start, for the tests that run it many times.)
     */
    object Recover {
        class Run(val code: Int, val out: String, val err: String)

        private val classes: File by lazy {
            val out = java.nio.file.Files.createTempDirectory("recover-classes").toFile()
            Runtime.getRuntime().addShutdownHook(Thread { out.deleteRecursively() })
            val javac = javax.tools.ToolProvider.getSystemJavaCompiler() ?: error("no Java compiler in this JDK")
            val err = java.io.ByteArrayOutputStream()
            val code = javac.run(null, null, err, "-proc:none", "-classpath", "", "-d", out.path, File("recovery/Recover.java").absolutePath)
            check(code == 0) { "Recover.java does not compile on its own: $err" }
            out
        }

        fun run(folder: File, typed: String, vararg extra: String): Run {
            val home = java.nio.file.Files.createTempDirectory("recover-home").toFile()
            try {
                val pb = ProcessBuilder(listOf(File(System.getProperty("java.home"), "bin/java").path, "-Xmx256m", "-cp", classes.path, "Recover", folder.absolutePath) + extra)
                pb.environment().clear(); pb.environment()["HOME"] = home.path
                pb.directory(home)
                val p = pb.start()
                val out = java.util.concurrent.CompletableFuture.supplyAsync { p.inputStream.readBytes().toString(Charsets.UTF_8) }
                val err = java.util.concurrent.CompletableFuture.supplyAsync { p.errorStream.readBytes().toString(Charsets.UTF_8) }
                p.outputStream.use { it.write((typed + "\n").toByteArray()) }
                if (!p.waitFor(120, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); throw AssertionError("Recover.java did not finish in two minutes") }
                check(home.list().isNullOrEmpty()) { "Recover.java wrote into the home folder: ${home.list()?.toList()}" }
                return Run(p.exitValue(), out.get(), err.get())
            } finally { home.deleteRecursively() }
        }

        /** The entry blocks of its output, by head line ("title   [kind]"). */
        fun blocks(out: String): Map<String, String> = out.split("\n## ").drop(1).associate { b -> b.substringBefore("\n") to b.substringAfter("\n", "") }

        /**
         * What the program printed is the vault [state] holds: the same counts, every entry under its title and
         * kind with its password, user and the value of every extra field, the deleted ones under Deleted.
         */
        fun agrees(at: String, state: VaultState, run: Run) {
            if (state.entries.isEmpty()) { org.junit.Assert.assertEquals("$at: nothing to show\n${run.err}", 2, run.code); return }
            org.junit.Assert.assertEquals("$at: it ends well\n${run.err}", 0, run.code)
            val live = state.live.size; val gone = state.bin.size
            val head = run.out.lineSequence().first()
            org.junit.Assert.assertTrue("$at: the counts ($live, $gone deleted, ${state.versionCount} versions) in \"$head\"",
                head.endsWith("— $live entr${if (live == 1) "y" else "ies"}, $gone deleted, ${state.versionCount} versions in all"))
            val shown = blocks(run.out.substringBefore("=== Lines that could not be read"))
            org.junit.Assert.assertEquals("$at: one block for each entry", state.entries.size, run.out.split("\n## ").size - 1)
            val deletedPart = run.out.substringAfter("=== Deleted", "")
            for (h in state.entries) {
                val cur = if (h.deleted) h.versions.lastOrNull { !it.deleted } ?: h.current else h.current
                val name = (cur.title.ifEmpty { "(untitled)" }) + "   [" + cur.json.optString("kind") + "]"
                val block = (if (h.deleted) blocks(deletedPart) else shown)[name]
                org.junit.Assert.assertNotNull("$at: \"$name\" is ${if (h.deleted) "under Deleted" else "shown"} in:\n${run.out}", block)
                for ((k, v) in listOf("user" to cur.user, "password" to cur.password, "one-time code secret" to cur.totp) + cur.fields.map { it.name to it.value })
                    if (v.isNotEmpty()) org.junit.Assert.assertTrue("$at: \"$name\" with its $k in:\n$block", block!!.contains("  $k: ${v.lines().first()}"))
                for (l in cur.notes.lines().filter { it.isNotEmpty() }) org.junit.Assert.assertTrue("$at: \"$name\" with its notes", block!!.contains("    $l"))
            }
        }
    }
}
