package com.eumeter.desk

import java.io.File
import java.nio.channels.SocketChannel
import java.nio.file.Files

/**
 * WHO IS AT THE OTHER END OF A FAMILY SOCKET, AND WHOSE FOLDER IT STANDS IN (2026-12-24).
 *
 * Until this date the family socket rested on its folder being closed to other accounts, and that was only hoped
 * for: the permissions were set and never looked at, nobody asked who owned the folder, and nobody asked the kernel
 * who had connected. Where the folder was another account's (the old fallback under the shared temp folder could be
 * made first by anyone), that account could listen as any family app and answer for it: say "locked" to eusafe's
 * lock key, or be handed an app's carry key.
 *
 * Both are asked now, by whoever listens AND by whoever asks, and "cannot ask" is always "no", as in eusafe's own
 * doors (eusafe-desktop Peer.kt, whose doors ask who connects through [ask] here and look at their folder through
 * [closed]):
 *  - [own]: the process at the other end runs as this account (the kernel's SO_PEERCRED; module jdk.net, which
 *    every desktop app's packed Java must hold: the root build file's `checkPackedJava`);
 *  - [closed]: the folder is this account's own and no other account can enter it.
 */
object FamilyPeer {
    /** The account at the other end, by name. (A test puts another answer here; nothing else does.) */
    @Volatile var ask: (SocketChannel) -> String = { it.getOption(jdk.net.ExtendedSocketOptions.SO_PEERCRED).user.name }

    private val me: String get() = System.getProperty("user.name")

    /** The other end runs as this account. Where that cannot be asked: no. */
    fun own(c: SocketChannel): Boolean = try { ask(c) == me } catch (_: Throwable) { false }

    /** Null: [dir] is this account's own folder and closed to every other. Otherwise why not, in plain words. */
    fun closed(dir: File): String? = looks(dir)

    /** How a folder is looked at. (A test puts another answer here: a folder of another account cannot be made in one.) */
    @Volatile var looks: (File) -> String? = ::look

    private fun look(dir: File): String? = try {
        val p = dir.toPath()
        val perms = Files.getPosixFilePermissions(p)
        when {
            Files.getOwner(p).name != me -> "the folder ${dir.path} belongs to another account"
            perms.any { it.name.startsWith("GROUP_") || it.name.startsWith("OTHERS_") } -> "the folder ${dir.path} is open to other accounts"
            else -> null
        }
    } catch (e: Throwable) { "the folder ${dir.path} cannot be looked at (${e.javaClass.simpleName})" }

    /** Said once per reason, on the program's error output: a door that stays shut is never silent. */
    fun say(app: String, why: String) { if (said.add("$app|$why")) System.err.println("eu family: $app's door stays shut: $why") }
    private val said = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
}
