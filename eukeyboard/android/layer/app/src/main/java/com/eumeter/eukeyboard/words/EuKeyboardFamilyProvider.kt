// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import com.eumeter.common.SafeFile
import java.io.File

/**
 * EUKEYBOARD'S DOOR TO THE FAMILY (eu-seam's contract, written out here because the keyboard is built in
 * HeliBoard's tree and has no eu-seam): authority `com.eumeter.eukeyboard.family`, guarded by the family's
 * signature permission FAMILY_SEAM, so only an app signed with the family's key can call at all.
 *
 *  - `hello` → version, app, offers.
 *  - `carryList`, `carryRead`, `carryWrite`, `carryDelete` (eu-seam EuCarry's four, the same answers): the folder
 *    `files/carry/`, which holds the person's words (`words/`), the mistakes they often correct (`mistakes/`,
 *    MistakeStore) and the choices Japanese learnt from (`japanese/`, JapaneseJournal), and nothing else. Answered ONLY to eusync (by the package
 *    Android names as the caller) and ONLY while "Carry with eusync" is on in Your words; otherwise absent, and
 *    not listed in hello. Only `words/<name>.jsonl`, `mistakes/<name>.jsonl` and `japanese/<name>.jsonl` may be written or deleted, never this device's own file,
 *    at most 512 KB a file and [WordStore.MAX_FILES] files: the door cannot be used to put anything else into
 *    the keyboard, or to flood it. What arrives is read under [WordStore.fold]'s checks, and [MistakeStore.fold]'s
 *    for the mistakes (a file speaks only for the device it is named for; a line dated ahead is not believed; a
 *    pair the keyboard would not have counted itself is skipped).
 *
 * This is how the keyboard's words travel without the keyboard ever having an internet permission: eusync, which
 * has the network, carries the folder; the keyboard only ever reads and writes its own files.
 */
class EuKeyboardFamilyProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = runCatching {
        val ctx = context ?: return null
        when (method) {
            "hello" -> Bundle().apply {
                putString("app", "eukeyboard")
                putStringArrayList("offers", ArrayList(if (EuWords.carryOn(ctx)) METHODS else emptyList()))
            }
            in METHODS -> carry(method, arg, extras)
            else -> null
        }?.apply { putInt("version", VERSION) }
    }.getOrNull()

    private fun carry(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        if (!EuWords.carryOn(ctx) || callingPackage != EUSYNC) return null
        // a second lock behind the permission (eu-seam's rule): the caller is signed as this app is, asked of
        // Android by uid, so the door does not rest on the permission's definition alone
        if (ctx.packageManager.checkSignatures(android.os.Binder.getCallingUid(), android.os.Process.myUid()) != android.content.pm.PackageManager.SIGNATURE_MATCH) return null
        val root = EuWords.carryRoot(ctx).apply { mkdirs() }
        return when (method) {
            "carryList" -> Bundle().apply { putString("files", list(root).entries.joinToString("\n") { "${it.key}\t${it.value}" }) }
            "carryRead" -> resolve(root, arg)?.takeIf { it.isFile && it.length() <= MAX_BYTES }?.let { Bundle().apply { putByteArray("bytes", it.readBytes()) } }
            "carryWrite" -> {
                val f = resolve(root, arg)?.takeIf { ours(arg) } ?: return null
                // this device's own file is written by this device alone
                if (f.name == EuWords.device(ctx) + ".jsonl") return null
                val bytes = extras?.getByteArray("bytes")?.takeIf { it.size <= MAX_BYTES } ?: return null
                // a folder of words is small: past this many files nothing new is taken (a flood would starve the keyboard)
                if (!f.exists() && f.parentFile?.listFiles().orEmpty().size >= WordStore.MAX_FILES) return null
                SafeFile.write(f, bytes)
                arrived(ctx, arg)
                Bundle().apply { putBoolean("ok", true) }
            }
            "carryDelete" -> {
                val f = resolve(root, arg)?.takeIf { ours(arg) }
                if (f != null && f.name != EuWords.device(ctx) + ".jsonl") { f.delete(); arrived(ctx, arg) }
                Bundle().apply { putBoolean("ok", true) }
            }
            else -> null
        }
    }

    /** A file of another device came or went: the words are read again, or Mozc is given what Japanese learnt there. */
    private fun arrived(ctx: android.content.Context, relpath: String?) {
        if (relpath?.startsWith(com.eumeter.eukeyboard.japanese.JapaneseJournal.KIND + "/") == true)
            com.eumeter.eukeyboard.japanese.JapaneseCarry.reconcile(ctx)
        else if (relpath?.startsWith(MistakeStore.KIND + "/") == true) EuMistakes.reconcile(ctx)
        else EuWords.reconcile(ctx)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val VERSION = 1
        const val EUSYNC = "com.eumeter.eusync"
        const val MAX_BYTES = 512 * 1024
        val METHODS = listOf("carryList", "carryRead", "carryWrite", "carryDelete")
        private val NAME = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,80}\\.jsonl")

        /** What may be written through the door: a device's file of words, of mistakes or of Japanese choices, nothing else. */
        fun ours(relpath: String?): Boolean {
            val parts = relpath?.split('/') ?: return false
            return parts.size == 2 && (parts[0] == WordStore.KIND || parts[0] == MistakeStore.KIND || parts[0] == com.eumeter.eukeyboard.japanese.JapaneseJournal.KIND) && NAME.matches(parts[1])
        }

        /** The file [relpath] names inside the folder, or null when it would step outside it (EuCarry.resolve). */
        fun resolve(root: File, relpath: String?): File? {
            if (relpath.isNullOrBlank() || relpath.startsWith("/") || relpath.split('/').any { it == ".." || it == "." || it.isEmpty() }) return null
            val f = File(root, relpath)
            return f.takeIf { it.canonicalPath.startsWith(root.canonicalPath + File.separator) }
        }

        /** Every file under [root]: relpath → "size:mtime" (EuCarry.list). */
        fun list(root: File): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            fun walk(dir: File, prefix: String) {
                for (f in dir.listFiles().orEmpty().sortedBy { it.name }) {
                    if (f.name.startsWith(".")) continue   // a write in flight
                    val rel = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
                    if (f.isDirectory) walk(f, rel) else out[rel] = "${f.length()}:${f.lastModified()}"
                }
            }
            walk(root, "")
            return out
        }
    }
}
