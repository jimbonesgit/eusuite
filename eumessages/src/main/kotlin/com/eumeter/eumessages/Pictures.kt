package com.eumeter.eumessages

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.material.icons.outlined.Close
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import com.eumeter.ui.files.ZoomMath
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.eumeter.look.EuLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A RECEIVED PICTURE, LOOKED AT (docs/USABILITY_2026-11-21.md U17). It was
 * one image and tap-to-close, and the file sat in eumessages' private
 * storage: a photo somebody sent could be seen and nothing else. Now it
 * can be pinched and dragged (a double tap goes in and back out), SAVED to
 * the phone's Pictures (through Android's media store: no permission is
 * asked or needed) and SHARED to any app.
 *
 * What an act did is said in the viewer itself: it is a window over the
 * app, so the family's chip (under it) would not be seen.
 */
@Composable
internal fun PictureView(file: File, close: () -> Unit) {
    val context = LocalContext.current
    PictureView(file, { decode(file, 2560) }, { file.exists() }, { Pictures.save(context, file) }, { Pictures.share(context, file) }, close)
}

/**
 * A picture from WhatsApp's own folder (a backup's message, wabackup/WaMedia), full size, read from where it lies.
 * Share lends it on as it is; Save is not offered: it is already a file on this phone, in WhatsApp's folder.
 */
@Composable
internal fun PictureView(uri: Uri, close: () -> Unit) {
    val context = LocalContext.current
    PictureView(uri, { com.eumeter.eumessages.wabackup.WaMedia.picture(context, uri, 2560)?.asImageBitmap() }, { true }, null, {
        val send = Intent(Intent.ACTION_SEND).setType(context.contentResolver.getType(uri) ?: "image/*").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, uri) }
        if (runCatching { context.startActivity(Intent.createChooser(send, null)) }.isSuccess) null else "No app on this phone took the picture."
    }, close)
}

/** The viewer itself: [load] reads the picture (off the main thread), [exists] whether it is still there; [save] null = no Save. */
@Composable
private fun PictureView(key: Any, load: () -> ImageBitmap?, exists: () -> Boolean, save: (() -> String)?, share: () -> String?, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val file = key
    var said by remember(file) { mutableStateOf("") }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val bmp by produceState<ImageBitmap?>(null, file) { value = withContext(Dispatchers.IO) { load() } }
        var loaded by remember(file) { mutableStateOf(false) }
        var scale by remember(file) { mutableStateOf(1f) }
        var offset by remember(file) { mutableStateOf(Offset.Zero) }
        Column(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.94f)).safeDrawingPadding()) {
            // ANY SIZE, WHERE THE FINGERS ARE (Jim, 2026-11-23: zoom is continuous, not steps): two fingers
            // enlarge the picture about the point between them, to any size from fitted to ZoomMath.MAX, and move
            // it; one finger moves it once it is larger; an edge never comes away from its side. The arithmetic is
            // the family's (ui-core ZoomMath: euview's pictures, video and PDF pages zoom by the same).
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
                val b = bmp
                val vw = constraints.maxWidth.toFloat()
                val vh = constraints.maxHeight.toFloat()
                val pad = with(LocalDensity.current) { 16.dp.toPx() }      // the picture's 8 dp margin, both sides
                val (fw, fh) = if (b == null) vw to vh else ZoomMath.fit(b.width.toFloat(), b.height.toFloat(), (vw - pad).coerceAtLeast(1f), (vh - pad).coerceAtLeast(1f))
                fun settle(s: Float, x: Float, y: Float) {
                    scale = s.coerceIn(ZoomMath.MIN, ZoomMath.MAX)
                    offset = if (scale <= 1f) Offset.Zero else Offset(ZoomMath.clamp(x, fw, scale, vw), ZoomMath.clamp(y, fh, scale, vh))
                }
                Box(
                    Modifier.fillMaxSize()
                        .pointerInput(file, fw, fh, vw, vh) {
                            detectTransformGestures { centroid, pan, zoom, _ ->
                                val s = (scale * zoom).coerceIn(ZoomMath.MIN, ZoomMath.MAX)
                                val z = s / scale
                                settle(s, ZoomMath.zoomAbout(offset.x, centroid.x - vw / 2f, z) + pan.x, ZoomMath.zoomAbout(offset.y, centroid.y - vh / 2f, z) + pan.y)
                            }
                        }
                        .pointerInput(file, fw, fh, vw, vh) {
                            // a double tap still jumps: in where the finger is, or back to the whole picture; it glides there
                            detectTapGestures(onDoubleTap = { p ->
                                val from = scale; val at = offset
                                val to = if (from > 1.01f) 1f else ZoomMath.DOUBLE_TAP
                                val fx = p.x - vw / 2f; val fy = p.y - vh / 2f
                                scope.launch {
                                    androidx.compose.animation.core.animate(0f, 1f, animationSpec = androidx.compose.animation.core.tween(220)) { v, _ ->
                                        val s = from + (to - from) * v
                                        val z = s / from
                                        if (to <= 1f) { scale = s; offset = at * (1f - v) } else settle(s, ZoomMath.zoomAbout(at.x, fx, z), ZoomMath.zoomAbout(at.y, fy, z))
                                    }
                                    if (to <= 1f) settle(1f, 0f, 0f)
                                }
                            })
                        },
                )
                if (b != null) Image(
                    b, "Picture", contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(8.dp).graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                ).also { loaded = true }
                // a file that is gone or can't be read says so, instead of a black screen
                else if (!exists()) Text("This picture is no longer kept here.", color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
            if (said.isNotEmpty()) SelectionContainer(Modifier.padding(horizontal = 16.dp)) { Text(said, color = Color.White, style = MaterialTheme.typography.bodySmall) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // the family's Close (docs/FAMILY_UI.md §4: the icon, at the start); Save and Share keep their words,
                // ghosted when the picture is gone (the white used to stay bright on a button that did nothing)
                androidx.compose.material3.IconButton(onClick = close) { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Outlined.Close, "Close", tint = Color.White) }
                Box(Modifier.weight(1f))
                val there = exists()
                val ink = if (there) Color.White else Color.White.copy(alpha = 0.38f)
                if (save != null) TextButton(enabled = there, onClick = {
                    scope.launch { said = withContext(Dispatchers.IO) { save() } }
                }) { EuLabel("Save", color = ink) }
                TextButton(enabled = there, onClick = { share()?.let { said = it } }) { EuLabel("Share", color = ink) }
            }
        }
    }
}

object Pictures {
    private const val AUTHORITY = "com.eumeter.eumessages.files"

    /** A kept file's kind, read from its first bytes (kept pictures carry no extension): (mime type, extension). */
    internal fun kind(file: File): Pair<String, String> {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(file.path, o) }
        val mime = o.outMimeType ?: "image/jpeg"
        return mime to extensionOf(mime)
    }

    /** "image/png" → "png"; anything unexpected is saved as a jpg, which every viewer opens by content anyway. */
    internal fun extensionOf(mime: String): String = when (mime.substringAfter('/').lowercase()) {
        "png" -> "png"; "gif" -> "gif"; "webp" -> "webp"; "heic", "heif" -> "heic"; else -> "jpg"
    }

    /**
     * Copies a kept picture into the phone's Pictures/eumessages, where the gallery shows it. Returns the sentence
     * for the viewer: where it went, or plainly that it didn't. (Android 10 and later: an app may add its own
     * pictures to the media store without any permission. Before that it took the storage permission, which
     * eumessages does not ask for: there, Share is the way.)
     */
    fun save(context: Context, file: File): String {
        if (Build.VERSION.SDK_INT < 29) return "This Android version lets eumessages save only with the storage permission, which it doesn't ask for. Use Share, and save it from there."
        val (mime, ext) = kind(file)
        val name = "eumessages-" + android.text.format.DateFormat.format("yyyyMMdd-HHmmss", file.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis()) + "." + ext
        val resolver = context.contentResolver
        val row = runCatching {
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/eumessages"); put(MediaStore.MediaColumns.IS_PENDING, 1)
            })
        }.getOrNull() ?: return "Not saved: the phone's picture store didn't take it."
        val ok = runCatching {
            resolver.openOutputStream(row)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            resolver.update(row, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }.isSuccess
        if (!ok) { runCatching { resolver.delete(row, null, null) }; return "Not saved: the picture couldn't be written (is the phone's storage full?)." }
        return "Saved to Pictures › eumessages as $name"
    }

    /** Android's share sheet for a kept picture, lent by address for that one share. Null = it opened; else why not. */
    fun share(context: Context, file: File): String? {
        val uri = runCatching { FileProvider.getUriForFile(context, AUTHORITY, file) }.getOrNull() ?: return "This picture can't be shared from here."
        val send = Intent(Intent.ACTION_SEND).setType(kind(file).first).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, uri) }
        return if (runCatching { context.startActivity(Intent.createChooser(send, null)) }.isSuccess) null else "No app on this phone took the picture."
    }

    // ── a file on its way to a conversation's own app ───────────────────────

    /** A file picked or shared in, copied to eumessages' cache so it can be lent on: [name] as its source called it. */
    class Held(val uri: Uri, val name: String, val mime: String)

    /**
     * Copies what [uris] point at into the cache (the access a picker or a share gives ends with it, and cannot
     * be passed on as it is). Off the main thread. Files that could not be read are left out.
     */
    fun hold(context: Context, uris: List<Uri>): List<Held> {
        val dir = File(context.cacheDir, "handoff").apply { mkdirs() }
        // what was held for an earlier hand-off has been read by its app long since
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L }?.forEach { it.delete() }
        return uris.mapNotNull { u ->
            runCatching {
                val name = (context.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                    ?: u.lastPathSegment ?: "file").substringAfterLast('/').ifBlank { "file" }
                val mime = context.contentResolver.getType(u) ?: "application/octet-stream"
                val f = File(dir, System.currentTimeMillis().toString(36) + "-" + name)
                context.contentResolver.openInputStream(u)!!.use { input -> f.outputStream().use { input.copyTo(it) } }
                Held(FileProvider.getUriForFile(context, AUTHORITY, f), name, mime)
            }.getOrNull()
        }
    }

    /**
     * WHERE A FILE FOR [conv] CAN GO. eumessages' own routes (a notification's reply door, texts as the SMS
     * app, a linked Signal) carry words only, so a file is handed to the conversation's own app, attached, for
     * the person to send there. Null = there is no such app to hand it to (eumessages is the SMS app: picture
     * texts are not built yet), and the screen says that instead.
     */
    fun targetOf(context: Context, conv: Conv): String? = when {
        conv.pkg != Sms.PKG -> conv.pkg
        else -> runCatching { android.provider.Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()?.takeIf { it != context.packageName }
    }

    /** One mime type for several files: theirs if they agree, else their family ("image/…"), else anything. */
    internal fun commonType(mimes: List<String>): String = when {
        mimes.isEmpty() -> "*/*"
        mimes.distinct().size == 1 -> mimes[0]
        mimes.map { it.substringBefore('/') }.distinct().size == 1 -> mimes[0].substringBefore('/') + "/*"
        else -> "*/*"
    }

    /**
     * Opens [conv]'s own app with [files] attached (and [text] with them), on that chat where the app takes the
     * address. True = the app opened; the person presses send there.
     */
    fun handOff(context: Context, conv: Conv, files: List<Held>, text: String = ""): Boolean {
        val pkg = targetOf(context, conv) ?: return false
        if (files.isEmpty()) return false
        val send = (if (files.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, files[0].uri)
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files.map { it.uri })))
            .setType(commonType(files.map { it.mime })).setPackage(pkg).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        send.clipData = ClipData.newRawUri(null, files[0].uri).apply { for (f in files.drop(1)) addItem(ClipData.Item(f.uri)) }
        if (text.isNotBlank()) send.putExtra(Intent.EXTRA_TEXT, text)
        // the chat itself, where the app takes it: its sharing shortcut (the id its notification carried), or the number for a text
        if (conv.pkg == Sms.PKG) { if (conv.addr.isNotBlank()) send.putExtra("address", conv.addr) }
        else if (!conv.key.startsWith("t:")) send.putExtra(Intent.EXTRA_SHORTCUT_ID, conv.key)
        return runCatching { context.startActivity(send) }.isSuccess
    }

    /** The line a hand-off leaves in the thread: what was handed, by name. */
    fun handedLine(files: List<Held>, text: String): String =
        (if (files.size == 1) "[file: ${files[0].name}]" else "[${files.size} files]") + (if (text.isBlank()) "" else "\n$text")
}
