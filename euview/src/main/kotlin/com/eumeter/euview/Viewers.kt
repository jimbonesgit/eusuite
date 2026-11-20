package com.eumeter.euview

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.eumeter.ui.files.FileKind
import com.eumeter.ui.files.FileKinds
import com.eumeter.ui.files.FileSource

/**
 * WHICH ENGINE SHOWS WHAT (docs/EUVIEW.md, route C): euview's own viewers
 * for the kinds an upstream engine does better, handed to the shared frame
 * as FilePlatform.bodyFor — so the name line, Open with, Share and the menu
 * stay the family's, and a picture inside an archive zooms the same way.
 * Everything else stays on the shared viewers (ui-core/files).
 */
object Viewers {
    fun bodyFor(source: FileSource, kind: FileKind): (@Composable (Modifier) -> Unit)? {
        val ext = FileKinds.extensionOf(source.name)
        return when {
            // SVG keeps the shared viewer: it can show the picture or edit its source
            ext == "svg" || source.mime?.startsWith("image/svg") == true -> null
            kind == FileKind.IMAGE -> { m -> PictureBody(source, m) }
            else -> null
        }
    }
}
