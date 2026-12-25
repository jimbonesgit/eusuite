package com.eumeter.keys.desktop

import java.io.File

/**
 * WHAT KEEPS THE VAULT'S KEY FROM REACHING THE DISK IN CLEAR, as far as eusafe itself can see to it (2026-12-24,
 * docs/EUSAFE.md §2 and §14.35). While eusafe is unlocked the key is in this program's memory. Three ways led from
 * there to a file, and nothing stood in any of them:
 *
 *  - A CORE DUMP. A crash in native code (the drawing library, the desktop's own) or a signal sent by any program of
 *    the account makes the system write the program's whole memory out: a `core` file, or a crash report kept by the
 *    system's collector. [noCore] sets this process's limit for such a file to ONE BYTE, soft and hard: no file is
 *    written, and a collector the dump would be piped to (apport, systemd-coredump) is not started at all for a
 *    process whose limit is exactly 1 (the kernel's own rule, core(5)). Zero would not do: a piped collector ignores
 *    it. The hard limit cannot be raised again by eusafe or by another program of the account. Beside it the Java
 *    machine is started with `-XX:-CreateCoredumpOnCrash`, so that its own crash handler does not ask for one.
 *  - A HEAP DUMP TAKEN THROUGH JAVA'S OWN DOOR (`jcmd`, `jmap`: any program of the account). eusafe is started with
 *    `-XX:+DisableAttachMechanism`: that door is not there. The package's check (`checkPackedFlags`) fails the build
 *    where the launcher does not carry both flags.
 *  - SLEEP TO DISK. See [BeforeSleep]: eusafe locks before the computer sleeps, so the key is not in the picture of
 *    memory that hibernation writes.
 *
 * WHAT THIS DOES NOT DO, said as it is. It does not stop a program of this account that the system lets read
 * another's memory (ptrace, /proc/<pid>/mem): on Ubuntu and most desktops a program may only do that to its own
 * children (`kernel.yama.ptrace_scope` 1); where that is 0, any program of the account can read the unlocked key, as
 * it can read the keys being typed (§2). Making eusafe "not dumpable" would close that too, and was NOT done: the
 * family's shell extension and windows tell a family program by its file (/proc/<pid>/exe), which nobody but the
 * system can read of a program so marked, and eusafe would no longer be known as itself. It does not keep the key
 * out of swap: memory is not pinned (the limit for that is far below what Java needs), so on a computer whose swap
 * is not encrypted a page holding the key can be written there while eusafe is unlocked. And Java options put in
 * the environment by whoever starts eusafe (`_JAVA_OPTIONS`) come after its own and can undo the flags: [envSays]
 * tells of them, in eusafe's window.
 */
internal object Harden {
    private const val RLIMIT_CORE = 4

    /** What was done, in a few words, once [now] ran (the tests; the start says it on the error output where it failed). */
    @Volatile var core: Boolean = false; private set

    /** Called once, first thing, by the eusafe that will hold a vault (never by the short commands). */
    fun now(): Boolean {
        core = runCatching { noCore() }.getOrDefault(false) || runCatching { noCoreByTool() }.getOrDefault(false)
        if (!core) System.err.println("eusafe: the limit that keeps a crash from writing eusafe's memory to a file could not be set on this computer")
        return core
    }

    /** setrlimit(RLIMIT_CORE, {1, 1}) through the C library; true when the kernel then says so. */
    internal fun noCore(): Boolean {
        com.sun.jna.Function.getFunction("c", "setrlimit").invokeInt(arrayOf<Any>(RLIMIT_CORE, longArrayOf(1L, 1L)))
        return limitIsOne()
    }

    /** The same through util-linux's `prlimit`, for where the C library cannot be called. */
    internal fun noCoreByTool(): Boolean {
        val tool = listOf("/usr/bin/prlimit", "/bin/prlimit").firstOrNull { File(it).canExecute() } ?: return false
        val p = ProcessBuilder(tool, "--pid", ProcessHandle.current().pid().toString(), "--core=1:1").redirectErrorStream(true).start()
        p.inputStream.readAllBytes()
        if (!p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); return false }
        return limitIsOne()
    }

    /** The kernel's own word for this process: "Max core file size  1  1  bytes". */
    internal fun limitIsOne(limits: String = File("/proc/self/limits").readText()): Boolean =
        limits.lineSequence().firstOrNull { it.startsWith("Max core file size") }?.trim()?.split(Regex("\\s+"))?.let { it.size >= 6 && it[4] == "1" && it[5] == "1" } == true

    /** The flags the launcher must carry (the build checks the packed launcher for each: eusafe-desktop/build.gradle.kts). */
    val FLAGS = listOf("-XX:+DisableAttachMechanism", "-XX:-CreateCoredumpOnCrash",
        // A CRASH WRITES NO REPORT (2026-12-25). Java's crash report (hs_err_pid<n>.log, in the folder eusafe was started
        // in or the shared temp folder, readable by whoever can read there) holds the command line, the libraries and
        // the words of memory around the place it crashed at, which can be part of anything eusafe held. It is not
        // written at all: a crash of eusafe leaves its exit code and nothing else.
        "-XX:+SuppressFatalErrorMessage",
        // (the door's own means of asking the kernel which process connected: Who.kt)
        "--add-opens=java.base/sun.nio.ch=ALL-UNNAMED")

    /**
     * Java options given from outside eusafe, which the Java machine reads beside eusafe's own: what to say of them,
     * or null where there are none. They are whoever started eusafe's (a line in a login file is enough), and can
     * switch back on what eusafe's own flags switch off.
     */
    fun envSays(env: (String) -> String? = System::getenv): String? {
        val set = listOf("_JAVA_OPTIONS", "JAVA_TOOL_OPTIONS").filter { !env(it).isNullOrBlank() }
        if (set.isEmpty()) return null
        return "eusafe was started with Java options from the environment (${set.joinToString(", ")}). They are not eusafe's and it cannot check them: " +
            "they can undo what keeps other programs from dumping eusafe's memory. If you did not set them, find out what did."
    }
}
