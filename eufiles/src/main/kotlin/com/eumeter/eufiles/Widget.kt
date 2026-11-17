package com.eumeter.eufiles

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.eumeter.widgetkit.EuFace
import com.eumeter.widgetkit.EuGlyph
import com.eumeter.widgetkit.EuWidgetProvider
import com.eumeter.widgetkit.EuWidgets
import org.json.JSONArray
import java.io.File

/**
 * THE HOME-SCREEN WIDGET — a real Android app widget on the family's shared
 * face (:eu-widget-kit): the folders bookmarked in eufiles, each one tap
 * away; anywhere else opens eufiles (whose first screen leads with what is
 * recent). It reads only the bookmarks eufiles already keeps — no storage
 * is walked, nothing is asked for.
 */
class FilesWidget : EuWidgetProvider() {
    override fun draw(ctx: Context, face: EuFace) {
        face.tap(EuFace.open(ctx, EufilesActivity::class.java) { action = Intent.ACTION_MAIN })
        face.glyph(EuGlyph.FOLDER)
        if (face.tile) { face.title("Files"); return }
        face.title("eufiles")
        val marks = bookmarks(Store(ctx).pref("bookmarks"))
        val room = if (face.size.short) 0 else ((face.size.h - 16 - 16 - 34) / 24).coerceIn(0, 4)
        if (marks.isEmpty()) { face.side("Bookmark a folder to keep it here"); return }
        face.side(if (room == 0) marks.first().first else if (marks.size == 1) "1 bookmark" else "${marks.size} bookmarks")
        face.rows(marks.take(room).mapIndexed { i, (label, path) ->
            (label as CharSequence) to EuFace.open(ctx, EufilesActivity::class.java, key = i + 1) {
                // The same "open this folder" eufiles answers from any app (EufilesActivity.startLoc).
                action = Intent.ACTION_VIEW; setDataAndType(Uri.fromFile(File(path)), "resource/folder")
            }
        })
    }

    companion object {
        /** The bookmarked folders on this phone's own storage, as (name, path), in the order they were made. */
        internal fun bookmarks(json: String?): List<Pair<String, String>> = runCatching {
            val a = JSONArray(json ?: "[]")
            (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                val path = o.optString("path")
                if (o.optString("root") != "fs" || !o.optBoolean("dir", true) || path.isBlank()) null
                else o.optString("label").ifBlank { path.substringAfterLast('/') } to path
            }
        }.getOrDefault(emptyList())

        /** Bookmarks may have changed while eufiles was open. */
        fun refresh(ctx: Context) = EuWidgets.refresh(ctx, FilesWidget::class.java)
    }
}
