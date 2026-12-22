package com.eumeter.ui.files

/**
 * WHAT KIND OF FILE IS THIS? (docs/FILES_ROADMAP.md, element V0.)
 *
 * One answer for every surface that shows a file — phone, desktop and any
 * future eu viewer — from its name and, when the platform knows it, its
 * mime type. The mime type wins when it is specific; the extension decides
 * when the mime is missing or generic (`application/octet-stream`, which
 * SAF and Drive hand out freely). Pure, no platform types.
 */
enum class FileKind(
    /** Shown on a file's card/row when it has no better label. */
    val label: String,
    /** Which viewer element (FILES_ROADMAP §3) opens it inside eu apps;
     *  null = no built-in viewer, "Open with…" only. */
    val viewer: String?,
) {
    TEXT("Text", "V2"),
    CODE("Code", "V2"),
    JSON("Data", "V2"),
    MARKDOWN("Note", "V3"),
    IMAGE("Image", "V4"),
    TABLE("Table", "V5"),
    PDF("PDF", "V6"),
    AUDIO("Audio", "V7"),
    VIDEO("Video", "V8"),
    /** Word-processor files and e-books: docx, odt, rtf, doc, epub (V11, read as a document). */
    DOCUMENT("Document", "V11"),
    /** pptx, odp: the slides' words and pictures (V11). */
    SLIDES("Slides", "V11"),
    /** xlsx, ods: sheets as tables (V12). */
    SPREADSHEET("Spreadsheet", "V12"),
    /** zip, tar, tar.gz, gz: listed, an entry opened (V15). */
    ARCHIVE("Archive", "V15"),
    /** A page: rendered offline with scripts off, or its source (V10). */
    WEB("Web page", "V10"),
    /** A saved e-mail (V13). */
    MAIL("Email", "V13"),
    /** Calendar files and contact cards, as readable cards (V14). */
    CALENDAR("Calendar", "V14"),
    CONTACT("Contact", "V14"),
    /** Anything else: text when it reads as text, else its kind by its first bytes, a hex view and its strings (V9). */
    OTHER("File", "V9");

    /** Can its bytes be shown as text (a search can read it, a text viewer can open it)? */
    val isTextLike: Boolean get() = this == TEXT || this == CODE || this == JSON || this == MARKDOWN || this == TABLE ||
        this == WEB || this == CALENDAR || this == CONTACT
}

object FileKinds {

    private val byExtension: Map<String, FileKind> = buildMap {
        fun put(kind: FileKind, vararg exts: String) = exts.forEach { put(it, kind) }
        put(FileKind.TEXT, "txt", "text", "log", "nfo", "srt", "vtt", "sub", "lrc", "asc", "rst", "adoc", "tex", "diff", "patch")
        put(FileKind.MARKDOWN, "md", "markdown", "mdown", "mkd")
        put(FileKind.JSON, "json", "jsonl", "ndjson", "geojson", "yaml", "yml", "toml", "xml", "plist", "opml", "rss", "atom", "kml", "gpx", "xsd", "xsl", "xslt")
        put(FileKind.CODE, "kt", "kts", "java", "py", "js", "mjs", "ts", "tsx", "jsx", "c", "h", "cpp", "hpp",
            "cs", "go", "rs", "rb", "php", "swift", "sh", "bash", "zsh", "sql", "css", "scss", "less", "sass",
            "gradle", "properties", "ini", "conf", "cfg", "lua", "r", "dart", "vue", "svelte", "bat", "cmd", "ps1", "pl", "pm",
            "ex", "exs", "erl", "hs", "clj", "scala", "groovy", "m", "mm", "asm", "s", "vb", "fs", "nim", "zig", "cmake", "mk", "env",
            "lock", "editorconfig", "gitignore", "gitattributes", "desktop", "service", "reg", "awk", "sed", "fish", "tf", "proto", "graphql")
        put(FileKind.WEB, "html", "htm", "xhtml")
        put(FileKind.MAIL, "eml")
        put(FileKind.CALENDAR, "ics", "ical", "ifb", "vcs")
        put(FileKind.CONTACT, "vcf", "vcard")
        put(FileKind.TABLE, "csv", "tsv", "tab")
        put(FileKind.IMAGE, "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif", "svg", "ico", "tif", "tiff")
        put(FileKind.PDF, "pdf")
        put(FileKind.AUDIO, "mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac", "amr", "3gp", "mid", "midi", "weba")
        put(FileKind.VIDEO, "mp4", "m4v", "mkv", "webm", "mov", "avi", "wmv", "mpg", "mpeg", "3g2")
        put(FileKind.DOCUMENT, "doc", "dot", "docx", "docm", "dotx", "odt", "ott", "rtf", "pages", "epub")
        put(FileKind.SLIDES, "ppt", "pps", "pptx", "ppsx", "pptm", "odp", "key")
        put(FileKind.SPREADSHEET, "xls", "xlsx", "xlsm", "ods", "numbers")
        put(FileKind.ARCHIVE, "zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar", "zst")
    }

    /**
     * Is this a file an office editor edits: a document, a workbook or a deck? What the hosts ask before they offer
     * "Edit in euoffice" ([FilePlatform.editInOffice]). A BOOK IS NOT: an EPUB reads through the document viewer (so
     * its kind is DOCUMENT), and so does a web page where no page view is at hand, and neither is anything euoffice
     * opens to edit. Found 2026-12-22: the computer offered "Edit in euoffice" on both.
     */
    fun forOffice(name: String, mime: String? = null): Boolean {
        if (extensionOf(name) == "epub" || mime?.lowercase()?.substringBefore(';')?.trim() == "application/epub+zip") return false
        return when (of(name, mime)) { FileKind.DOCUMENT, FileKind.SLIDES, FileKind.SPREADSHEET -> true; else -> false }
    }

    /** The extension, lowercased, without the dot; "" when there is none.
     *  A leading dot alone (".bashrc") is a name, not an extension. */
    fun extensionOf(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        val dot = base.lastIndexOf('.')
        return if (dot <= 0 || dot == base.length - 1) "" else base.substring(dot + 1).lowercase()
    }

    /** Mime types too vague to decide anything. */
    private fun isGeneric(mime: String) =
        mime.isBlank() || mime == "application/octet-stream" || mime == "*/*" || mime == "application/unknown"

    private fun fromMime(mime: String): FileKind? {
        val m = mime.substringBefore(';').trim().lowercase()
        if (isGeneric(m)) return null
        return when {
            m == "text/markdown" || m == "text/x-markdown" -> FileKind.MARKDOWN
            m == "text/csv" || m == "text/tab-separated-values" || m == "text/comma-separated-values" -> FileKind.TABLE
            m == "text/html" || m == "application/xhtml+xml" -> FileKind.WEB
            m == "message/rfc822" -> FileKind.MAIL
            m == "text/calendar" -> FileKind.CALENDAR
            m == "text/vcard" || m == "text/x-vcard" || m == "text/directory" -> FileKind.CONTACT
            m == "text/rtf" || m == "text/richtext" -> FileKind.DOCUMENT
            m == "application/json" || m.endsWith("+json") || m == "application/x-ndjson" ||
                m == "application/xml" || m == "text/xml" || m.endsWith("+xml") && !m.startsWith("image/") ||
                m == "application/yaml" || m == "text/yaml" || m == "application/toml" -> FileKind.JSON
            m == "application/pdf" -> FileKind.PDF
            m.startsWith("image/") -> FileKind.IMAGE
            m.startsWith("audio/") -> FileKind.AUDIO
            m.startsWith("video/") -> FileKind.VIDEO
            m == "application/msword" || m.contains("wordprocessingml") || m == "application/vnd.oasis.opendocument.text" ||
                m == "application/rtf" || m == "application/epub+zip" -> FileKind.DOCUMENT
            m == "application/vnd.ms-powerpoint" || m.contains("presentationml") ||
                m == "application/vnd.oasis.opendocument.presentation" -> FileKind.SLIDES
            m == "application/vnd.ms-excel" || m.contains("spreadsheetml") ||
                m == "application/vnd.oasis.opendocument.spreadsheet" -> FileKind.SPREADSHEET
            m == "application/zip" || m == "application/x-tar" || m == "application/x-gtar" || m == "application/x-compressed-tar" || m == "application/gzip" || m == "application/x-gzip" ||
                m == "application/x-7z-compressed" || m == "application/vnd.rar" || m == "application/x-rar-compressed" ||
                m == "application/x-bzip2" || m == "application/x-xz" || m == "application/zstd" -> FileKind.ARCHIVE
            m == "text/css" || m == "text/javascript" || m == "application/javascript" ||
                m.startsWith("text/x-") -> FileKind.CODE
            m.startsWith("text/") -> FileKind.TEXT
            else -> null
        }
    }

    /**
     * The kind of [name], with [mime] when known. A specific mime decides,
     * except where the extension is sharper about a TEXT-family file
     * (".md" served as "text/plain" is still a note; ".kt" as text/plain is code).
     */
    fun of(name: String, mime: String? = null): FileKind {
        val byExt = byExtension[extensionOf(name)]
        val byMime = mime?.let { fromMime(it) }
        return when {
            byMime == null -> byExt ?: FileKind.OTHER
            byMime == FileKind.TEXT && byExt != null && byExt.isTextLike -> byExt
            // a mail or a rich-text file handed over as plain text is still what its name says
            byMime == FileKind.TEXT && (byExt == FileKind.MAIL || extensionOf(name) == "rtf") -> byExt!!
            else -> byMime
        }
    }
}
