package com.eumeter.euview

import com.eumeter.ui.files.FolderRules
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.eumeter.ui.files.FileKind
import com.eumeter.ui.files.FileKinds
import java.io.File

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
