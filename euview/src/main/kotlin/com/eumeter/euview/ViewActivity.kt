package com.eumeter.euview

import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.eumeter.ui.files.LocalFileViewerPrefs
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.eumeter.ui.files.FilePlatform
import com.eumeter.ui.files.FileSource
import com.eumeter.ui.files.FileViewer
import com.eumeter.ui.files.LocalFilePlatform

/**
 * euview's one screen: the file another app handed over ("Open with",
 * Share), shown by the shared viewers. Opened by itself, it offers a picker.
 * A file it can't show still gets its name, kind and "Open with…".
 */
class ViewActivity : ComponentActivity() {

    private var current by mutableStateOf<FileSource?>(null)
    private var showSettings by mutableStateOf(false)
    private lateinit var settings: SettingsStore

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        settings = SettingsStore(this)
        current = sourceFrom(intent)
        setContent {
            val s = settings.current
            val dark = when (s.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // Status / navigation bar icons follow euview's theme, not only the system's.
            LaunchedEffect(dark) {
                val style = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            val scheme = if (dark) EuDark.copy(primary = s.accent.dark) else EuLight.copy(primary = s.accent.light)
            MaterialTheme(colorScheme = scheme) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    CompositionLocalProvider(
                        LocalFilePlatform provides remember { platform() },
                        LocalFileViewerPrefs provides s.viewerPrefs(),
                    ) {
                        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                            if (uri != null) current = UriSource(this, uri, contentResolver.getType(uri))
                        }
                        val src = current
                        if (src != null) FileViewer(src, Modifier.safeDrawingPadding())
                        else Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                            TextButton(
                                onClick = { showSettings = true },
                                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                                    .semantics { contentDescription = "Settings" },
                            ) { Text("\u2699\uFE0E", style = MaterialTheme.typography.titleLarge) }
                            Column(
                                Modifier.fillMaxSize().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                            ) {
                                Text("euview", style = MaterialTheme.typography.headlineSmall)
                                Text(
                                    "Opens files from other apps — use Open with or Share.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FilledTonalButton(onClick = { pick.launch(arrayOf("*/*")) }) { Text("Open a file") }
                            }
                        }
                        // Settings lie over the file rather than replacing it, so a
                        // playing track, an open PDF or a find stay as they were.
                        // Composed last, so its Back wins over the viewer's.
                        if (showSettings) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            BackHandler { showSettings = false }
                            SettingsScreen(settings, dark, onBack = { showSettings = false }, Modifier.safeDrawingPadding())
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        sourceFrom(intent)?.let { current = it; showSettings = false }
    }

    private fun sourceFrom(intent: Intent?): FileSource? {
        intent ?: return null
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> if (android.os.Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") (intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            else -> null
        }
        if (uri != null) return UriSource(this, uri, intent.type ?: contentResolver.getType(uri))
        // Shared plain text (no file): show it as a text file.
        if (intent.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return null
            return com.eumeter.ui.files.BytesSource("Shared text.txt", text.toByteArray(), "text/plain")
        }
        return null
    }

    private fun platform() = FilePlatform(
        decodeImage = { bytes -> decodeBounded(bytes)?.asImageBitmap() },
        openPdf = { src -> (src as? UriSource)?.let { AndroidPdf.open(this, it) } },
        renderMarkdown = { src, accent, onSurface, codeBg ->
            com.eumeter.ui.note.renderLiveMarkdown(src, accent, onSurface, codeBg, revealRange = null).text
        },
        openWith = { src -> (src as? UriSource)?.let { openElsewhere(it) } },
        media = { src, video, modifier -> MediaView(src, video, modifier) },
        share = { src -> shareElsewhere(src) },
        onSettings = { showSettings = true },
        backHandler = { enabled, onBack -> BackHandler(enabled, onBack) },
    )

    /** The system share sheet, with a read grant for the file — never back to euview itself. */
    private fun shareElsewhere(src: FileSource) {
        val send = Intent(Intent.ACTION_SEND)
        if (src is UriSource) {
            send.setType(src.mime ?: "*/*")
                .putExtra(Intent.EXTRA_STREAM, src.uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri(src.name, src.uri)
        } else {
            // Shared text that never was a file: send it on as text.
            val text = runCatching { String(src.read(1024 * 1024), Charsets.UTF_8) }.getOrNull() ?: return
            send.setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(send, null)
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, ViewActivity::class.java)))
        runCatching { startActivity(chooser) }
    }

    /** Hand the file on to another app — never back to euview itself. */
    private fun openElsewhere(src: UriSource) {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(src.uri, src.mime ?: "*/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(view, null)
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, ViewActivity::class.java)))
        runCatching { startActivity(chooser) }
    }

    /** Decodes no bigger than ~4096 px on the long side (a 50 MP photo would not fit in memory). */
    private fun decodeBounded(bytes: ByteArray): android.graphics.Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 4096) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

/**
 * V6 on Android: the platform's own PdfRenderer — no library. It needs a
 * seekable file, and many providers hand out pipes, so the PDF is copied to
 * euview's cache first (removed again on close).
 */
class AndroidPdf private constructor(
    private val file: java.io.File,
    private val fd: android.os.ParcelFileDescriptor,
    private val renderer: android.graphics.pdf.PdfRenderer,
) : com.eumeter.ui.files.PdfDoc {
    override val pageCount: Int get() = renderer.pageCount
    override fun aspect(index: Int): Float = renderer.openPage(index).use { it.height.toFloat() / it.width.coerceAtLeast(1) }
    override fun render(index: Int, widthPx: Int): androidx.compose.ui.graphics.ImageBitmap? =
        renderer.openPage(index).use { page ->
            val h = (widthPx.toFloat() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(1, 8192)
            val bmp = android.graphics.Bitmap.createBitmap(widthPx, h, android.graphics.Bitmap.Config.ARGB_8888)
            bmp.eraseColor(android.graphics.Color.WHITE)
            page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp.asImageBitmap()
        }
    override fun close() { runCatching { renderer.close() }; runCatching { fd.close() }; file.delete() }

    companion object {
        fun open(ctx: android.content.Context, src: UriSource): AndroidPdf? = runCatching {
            val f = java.io.File.createTempFile("view", ".pdf", ctx.cacheDir)
            ctx.contentResolver.openInputStream(src.uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
                ?: return null
            val fd = android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            AndroidPdf(f, fd, android.graphics.pdf.PdfRenderer(fd))
        }.getOrNull()
    }
}

/** A file behind a content:// (or file://) URI. */
class UriSource(private val ctx: android.content.Context, val uri: Uri, override val mime: String?) : FileSource {
    private val meta: Pair<String, Long?> by lazy {
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (!c.moveToFirst()) null else {
                    val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { c.getString(it) }
                    val s = c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { c.getLong(it) }
                    (n ?: uri.lastPathSegment ?: "File") to s
                }
            }
        }.getOrNull() ?: ((uri.lastPathSegment ?: "File") to null)
    }
    override val name: String get() = meta.first
    override val size: Long? get() = meta.second
    override fun read(limit: Int): ByteArray =
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0
            while (total < limit) {
                val n = input.read(buf, 0, minOf(buf.size, limit - total))
                if (n < 0) break
                out.write(buf, 0, n); total += n
            }
            out.toByteArray()
        } ?: ByteArray(0)
}

// The family's colours: eumeter's ground and its logo gradient's ends.
private val EuDark = darkColorScheme(
    primary = Color(0xFFFD5F3A), secondary = Color(0xFFFBB82E),
    background = Color(0xFF0D0A08), surface = Color(0xFF14110E),
    surfaceVariant = Color(0xFF2A241F), onSurfaceVariant = Color(0xFFB8AC9F),
)
private val EuLight = lightColorScheme(
    primary = Color(0xFFC8431F), secondary = Color(0xFFB57F0A),
    background = Color(0xFFFBF7F2), surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFEFE7DD), onSurfaceVariant = Color(0xFF5E544A),
)
