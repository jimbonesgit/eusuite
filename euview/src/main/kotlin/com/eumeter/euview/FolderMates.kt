package com.eumeter.euview

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.eumeter.ui.files.FileKind
import com.eumeter.ui.files.FileKinds
import java.io.File

/**
 * THE FILES LYING BESIDE THE OPEN ONE — what makes "next" and "previous"
 * possible (a folder's pictures to swipe through, its sound and video to go
 * on to) and finds a video's subtitle file. The rules are pure
 * ([FolderRules], held by FolderRulesTest); the reading is Android's.
 *
 * euview holds no storage permission, so a folder can be read only where a
 * grant already reaches it: a file:// path, or a file inside a folder the
 * person added to Places. A file another app lent for one look (a mail's
 * attachment, a gallery's share) has no folder euview may see; it stays one
 * file, with no next or previous shown.
 */
object FolderRules {

    /**
     * Names as people number them: "Episode 2" before "Episode 10", capitals
     * and small letters alike. Runs of digits compare as numbers, the rest
     * letter by letter. (A folder's files have no order of the person's own
     * to follow; this is the one a series or an album is in.)
     */
    val natural: Comparator<String> = Comparator { a, b -> compareNatural(a, b) }

    fun compareNatural(a: String, b: String): Int {
        var i = 0; var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]; val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var ei = i; while (ei < a.length && a[ei].isDigit()) ei++
                var ej = j; while (ej < b.length && b[ej].isDigit()) ej++
                val na = a.substring(i, ei).trimStart('0'); val nb = b.substring(j, ej).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return c
                i = ei; j = ej
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++; j++
            }
        }
        val rest = (a.length - i) - (b.length - j)
        return if (rest != 0) rest else a.compareTo(b)
    }

    /** The place one step on (or back) from [index] in a list of [size]; null at either end: a folder does not go round. */
    fun step(size: Int, index: Int, forward: Boolean): Int? {
        if (index !in 0 until size) return null
        val to = if (forward) index + 1 else index - 1
        return to.takeIf { it in 0 until size }
    }

    /** The subtitle kinds the player reads, by file ending, with the type it is told. */
    val SUBTITLE_TYPES = mapOf(
        "srt" to "application/x-subrip",
        "vtt" to "text/vtt",
        "ssa" to "text/x-ssa",
        "ass" to "text/x-ssa",
    )

    /** A subtitle file found beside a video: its name, the player's type for it, the language its name says ("film.en.srt"), if any. */
    data class Subtitle(val name: String, val mime: String, val language: String?)

    /**
     * The subtitle files among [names] that belong to [video]: the same name
     * with a subtitle ending ("film.srt"), or with a word between
     * ("film.en.srt", "film.forced.vtt"). The plain one first, then by name.
     */
    fun subtitlesFor(video: String, names: List<String>): List<Subtitle> {
        val base = video.substringBeforeLast('.', video)
        if (base.isEmpty()) return emptyList()
        return names.mapNotNull { n ->
            val mime = SUBTITLE_TYPES[n.substringAfterLast('.', "").lowercase()] ?: return@mapNotNull null
            val stem = n.substringBeforeLast('.')
            when {
                stem.equals(base, ignoreCase = true) -> Subtitle(n, mime, null)
                stem.startsWith("$base.", ignoreCase = true) -> {
                    val word = stem.substring(base.length + 1)
                    // "en", "eng", "pt-BR" read as a language; anything else ("forced", "sdh") is only part of the name
                    Subtitle(n, mime, word.takeIf { Regex("[A-Za-z]{2,3}([-_][A-Za-z]{2,4})?").matches(it) }?.replace('_', '-'))
                }
                else -> null
            }
        }.sortedWith(
            compareBy<Subtitle>({ !it.name.substringBeforeLast('.').equals(base, ignoreCase = true) }, { it.language != null })
                .thenComparator { x, y -> compareNatural(x.name, y.name) },
        )
    }
}

object FolderMates {

    /** One file of the open file's folder. [self]: it is the open file itself. */
    class Entry(val name: String, val mime: String?, val modified: Long, val uri: Uri, val self: Boolean)

    /**
     * The files of the folder [src] lies in (not its sub-folders), [src]
     * among them; null where euview can't read the folder. Blocking.
     */
    fun entries(ctx: Context, src: UriSource): List<Entry>? = runCatching {
        val uri = src.uri
        when {
            uri.scheme == "file" -> {
                val me = File(uri.path ?: return null)
                me.parentFile?.listFiles()?.filter { it.isFile }?.map { f -> Entry(f.name, null, f.lastModified(), Uri.fromFile(f), f == me) }
            }
            uri.authority == "com.android.externalstorage.documents" && DocumentsContract.isTreeUri(uri) -> {
                val tree = DocumentsContract.buildTreeDocumentUri(uri.authority, DocumentsContract.getTreeDocumentId(uri))
                val id = DocumentsContract.getDocumentId(uri)
                val parent = PictureActs.parentDocId(id) ?: return null
                Tree.list(ctx, tree, parent)?.filter { !it.isDir }?.map { e -> Entry(e.name, e.mime, e.modified ?: 0L, e.uri, e.docId == id) }
            }
            else -> null
        }
    }.getOrNull()

    /**
     * The folder's sound and video in the order of their names
     * ([FolderRules.natural]), with [src] itself among them (the same
     * object); null when the folder can't be read or holds only this one.
     * Blocking.
     */
    fun media(ctx: Context, src: UriSource): List<UriSource>? {
        val found = entries(ctx, src)?.filter { e ->
            e.self || FileKinds.of(e.name, e.mime).let { it == FileKind.AUDIO || it == FileKind.VIDEO }
        } ?: return null
        val list = found.sortedWith { a, b -> FolderRules.compareNatural(a.name, b.name) }
            .map { e -> if (e.self) src else UriSource(ctx, e.uri, e.mime?.takeIf { it != "application/octet-stream" }) }
        return list.takeIf { it.size > 1 && it.any { m -> m === src } }
    }

    /** A subtitle file beside a video, as the player takes it. */
    class SubtitleFile(val uri: Uri, val about: FolderRules.Subtitle)

    /** The subtitle files lying beside the video [src] ("film.srt", "film.en.vtt"); empty when there are none or the folder can't be read. Blocking. */
    fun subtitles(ctx: Context, src: UriSource): List<SubtitleFile> {
        val all = entries(ctx, src) ?: return emptyList()
        val byName = all.filter { !it.self }.associateBy { it.name }
        return FolderRules.subtitlesFor(src.name, byName.keys.toList()).mapNotNull { s -> byName[s.name]?.let { SubtitleFile(it.uri, s) } }
    }
}
