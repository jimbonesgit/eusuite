package com.eumeter.desk

import com.sun.jna.Library
import com.sun.jna.Native
import java.io.File
import java.nio.file.Files

/**
 * AN APP THAT WAS CLOSED IS GONE (docs/FAMILY_UI.md §22; Jim, 2026-12-25: euinstaller closed two days before, and its
 * update still "waiting for the app to be closed").
 *
 * WHAT FROZE (read from the threads of the released package, 2026-12-25; one close in about 160). A window has just closed.
 * Java's X11 thread asks the X server about it, the answer is an error (no such window), and libX11 calls Java's error
 * handler WITH THE DISPLAY'S LOCK HELD. The program is leaving at that moment: Java stops every thread for good, that
 * one inside the handler. Then the C library runs what each library asked to be run last, and libGLX's part
 * (XESetCloseDisplay) waits for that same lock, for ever. The window is gone, the leaving work is done, and the process
 * stays. Nothing inside it can help any more: `Runtime.halt` goes through the same door, a plain `kill` is answered by
 * a thread that stands still too.
 *
 * MENDED TWICE ([arm], by every program's [FamilySocket]):
 *  1. The last thing before Java's exit is to take the window kit's own lock (every word to the X server is said under
 *     it) and keep it: whoever was speaking to the X server has finished, and nobody begins again, so nothing holds the display's
 *     lock when the machine stops ([atTheVeryEnd], after every shutdown hook; the window kit's own hook needs that lock).
 *  2. For whatever else may never finish, the end is asked of the KERNEL beforehand (alarm(2)): it ends the process
 *     where the exit does not. THE LEAVING WORK COMES FIRST: while any shutdown hook still runs (eumeter's record being
 *     written, drafts parked), the alarm is put off again and again; only [HOOKS_MS] of a hook that never ends lets it ring.
 *
 *  - [leaving]: a program that has begun its own Quit and is still there [LEAVING_MS] later leaves through Java's exit
 *    (hooks and all): a step that waits for ever, a window that never lets go.
 *  - [clearLeftovers]: copies from before this, frozen as above, ended by the next start and by euinstaller.
 */
object EndSure {
    /** The seconds the exit itself may take once the leaving work is done. It takes under one. */
    const val EXIT_S = 10
    /** How long the leaving work may take in all before it counts as never ending. */
    const val HOOKS_MS = 120_000L
    /** How long a Quit may take from its own beginning to Java's exit. */
    const val LEAVING_MS = 15_000L

    internal interface C : Library { fun alarm(seconds: Int): Int }
    private val c: C? by lazy { runCatching { Native.load("c", C::class.java) }.getOrNull() }
    @Volatile private var armed = false

    /** From now on this process ends when it leaves. Once is enough. */
    @Synchronized fun arm() {
        if (armed || !File("/proc/self").exists()) return
        armed = true
        // (the play's word for a copy from before this: eushell/tests/closesall.py)
        if (System.getenv("EU_END_UNSURE") == "1") return
        val c = c ?: return   // (loaded now: at the end there may be no time or no class to load)
        Leaving.hooksRunning(); Leaving.next(0, true)
        Runtime.getRuntime().addShutdownHook(Thread({
            c.alarm(EXIT_S)
            // off this thread: this hook must itself be over for the leaving work to be over
            Thread({
                val began = System.currentTimeMillis()
                while (Leaving.next(System.currentTimeMillis() - began, Leaving.hooksRunning())) { c.alarm(EXIT_S); Thread.sleep(500) }
            }, "eu-end-sure").apply { isDaemon = true }.start()
        }, "eu-end-arm"))
        atTheVeryEnd { c.alarm(EXIT_S); stillDisplay() }
    }

    /**
     * After every shutdown hook, on the thread that leaves, just before the machine stops. Java keeps a short list of its
     * own for that (java.lang.Shutdown: the console, the hooks, files to delete, and room behind them), opened to the
     * packages by the root build file. False where it is closed (a run from the source): the alarm alone is left.
     */
    private fun atTheVeryEnd(run: () -> Unit): Boolean = runCatching {
        Class.forName("java.lang.Shutdown").getDeclaredMethod("add", Int::class.java, Boolean::class.java, Runnable::class.java)
            .apply { isAccessible = true }.invoke(null, 6, false, Runnable { runCatching(run).onFailure { System.err.println("eu family: the last step before the exit failed: ${it.cause ?: it}") } })
    }.isSuccess

    /** The window kit's lock, taken for good: no thread is inside the X library, and none goes in. Nothing where there is no window kit. */
    private fun stillDisplay() {
        if (Thread.getAllStackTraces().keys.none { it.name == "AWT-XAWT" }) return
        Class.forName("sun.awt.SunToolkit").getMethod("awtLock").apply { isAccessible = true }.invoke(null)
    }

    internal object Leaving {
        /** Is a shutdown hook (another than ours) still at work? Java's own runner of them stands in this class until all are over. */
        fun hooksRunning(all: Collection<Array<StackTraceElement>> = Thread.getAllStackTraces().values): Boolean =
            all.any { s -> s.any { it.className == "java.lang.ApplicationShutdownHooks" } }

        /** Put the alarm off once more? */
        fun next(sinceMs: Long, hooks: Boolean): Boolean = hooks && sinceMs < HOOKS_MS
    }

    /** The program's own Quit begins its last steps (no question is open any more): Java's exit follows, whatever they do. */
    fun leaving(afterMs: Long = LEAVING_MS, exit: () -> Unit = { System.exit(0) }) {
        Thread({ Thread.sleep(afterMs); exit() }, "eu-leaving").apply { isDaemon = true }.start()
    }

    // ── copies from before, frozen in their exit ─────────────────────────────────────────────────────────────────────

    /** One process as /proc tells it. */
    class Proc(val pid: Long, val exe: String, val began: String, val own: Boolean, val threads: Set<String>)

    /**
     * Frozen in Java's exit: its machine is there ("VM Thread") and the timer thread Java stops first when it exits is not.
     * Java stops that one only after every shutdown hook has ended, so nothing of the person's is still being saved, and no
     * window of it can answer. A program starting has both within a moment, one at work always.
     */
    internal fun frozen(p: Proc, program: String): Boolean = p.own && p.exe.removeSuffix(" (deleted)") == program &&
        "VM Thread" in p.threads && "VM Periodic Tas" !in p.threads && "G1 Service" !in p.threads

    /** The folder this very program was installed into, beside its siblings (/opt; elsewhere in the plays); null: not a package. */
    private val installed: File? by lazy {
        runCatching { File("/proc/self/exe").canonicalFile }.getOrNull()
            ?.takeIf { it.parentFile?.name == "bin" && it.parentFile.parentFile?.name == it.name }?.parentFile?.parentFile?.parentFile
    }

    /** [pid] as the kernel tells it ([FamilyProgram]: one living in mounts or accounts of its own, a sandbox or a container, is never ours); null: not to be looked at. */
    fun read(pid: Long): Proc? = runCatching {
        val seen = FamilyProgram.look(pid)
        val d = File("/proc/$pid")
        val own = seen.place == FamilyProgram.Place.HERE && Files.getOwner(d.toPath()).name == System.getProperty("user.name")
        val t = File(d, "task").list().orEmpty().mapNotNull { runCatching { File(d, "task/$it/comm").readText().trim() }.getOrNull() }.toSet()
        Proc(pid, seen.exe ?: return null, seen.started ?: return null, own, t)
    }.getOrNull()

    /**
     * Ends what is left of [app] frozen in its exit: this account's own, that app's own program file, its leaving work over
     * and its machine stopped, seen so twice [apartMs] apart. Blocking. How many were ended.
     */
    fun clearLeftovers(
        app: String, apartMs: Long = 4_000, folder: File? = installed,
        pids: () -> List<Long> = { File("/proc").list().orEmpty().mapNotNull { it.toLongOrNull() } },
        look: (Long) -> Proc? = { read(it) },
        end: (Long) -> Boolean = { ProcessHandle.of(it).map { h -> h.destroyForcibly() }.orElse(false) },
    ): Int {
        // (only a program that is itself an installed package clears anything: never a run from the source, never a test)
        val program = File(folder ?: return 0, "$app/bin/$app").path
        val me = ProcessHandle.current().pid()
        val first = pids().filter { it != me }.mapNotNull(look).filter { frozen(it, program) }
        if (first.isEmpty()) return 0
        Thread.sleep(apartMs)
        return first.count { p -> look(p.pid)?.let { it.began == p.began && frozen(it, program) } == true && end(p.pid) }
    }
}
