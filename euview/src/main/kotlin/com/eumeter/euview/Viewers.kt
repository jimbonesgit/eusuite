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
    private var app: android.content.Context? = null

    /** Called once from the activity: the engines' presence is read from the APK's assets. */
    fun init(ctx: android.content.Context) { app = ctx.applicationContext }

    private fun has(engine: String) = app?.let { Engines.present(it, engine) } == true

    fun bodyFor(source: FileSource, kind: FileKind): (@Composable (Modifier) -> Unit)? {
        val ext = FileKinds.extensionOf(source.name)
        return when {
            // SVG keeps the shared viewer: it can show the picture or edit its source
            ext == "svg" || source.mime?.startsWith("image/svg") == true -> null
            kind == FileKind.IMAGE -> { m -> PictureBody(source, m) }
            // foliate-js: EPUB, MOBI/AZW3, FB2, CBZ as pages (else EPUB reads as one document in the shared viewer)
            Books.isBook(source) && has("foliate") -> { m -> BookEngineBody(source, m) }
            // OpenDocument.core: documents, sheets, slides as pages, light editing (its "Text" chip keeps the shared reader)
            Office.isOffice(source) && Office.available -> { m -> OfficeEngineBody(source, m) }
            // pdf.js, when fetch.sh's engines were built in (else the shared page viewer, Android's PdfRenderer)
            kind == FileKind.PDF && has("pdfjs") -> { m -> PdfEngineBody(source, m) }
            else -> null
        }
    }
}
