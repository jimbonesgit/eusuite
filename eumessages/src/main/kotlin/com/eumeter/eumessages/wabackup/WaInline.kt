package com.eumeter.eumessages.wabackup

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/** What a backup's file looks like in its bubble, once read ([waInline]); null = gone or out of reach: the named line stays. */
class WaShown(val kind: WaMedia.Kind, val thumb: ImageBitmap?, val length: Long?)

/** Reads, when the bubble is drawn, what a message's file ([ref]) shows as. Off the main thread; cached by [WaMedia]. */
@Composable
fun waInline(ref: String?): WaShown? {
    val context = LocalContext.current
    val shown by produceState<WaShown?>(null, ref) {
        if (ref == null) return@produceState
        val kind = WaMedia.kind(ref)
        value = withContext(Dispatchers.IO) {
            when (kind) {
                WaMedia.Kind.PICTURE, WaMedia.Kind.VIDEO -> WaMedia.thumb(context, ref, THUMB_PX)?.let { WaShown(kind, it, null) }
                WaMedia.Kind.AUDIO -> WaMedia.duration(context, ref)?.let { WaShown(kind, null, it) }
                WaMedia.Kind.OTHER -> null
            }
        }
    }
    return shown
}

private const val THUMB_PX = 720

/**
 * The file in the bubble: a picture (tap: full size in the viewer), a video's poster frame (tap: played by the
 * phone's own video player, chosen by the person), a voice message with play and pause here.
 */
@Composable
fun WaInlineMedia(ref: String, shown: WaShown, showPicture: (Uri) -> Unit, say: (String) -> Unit) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    when (shown.kind) {
        WaMedia.Kind.PICTURE, WaMedia.Kind.VIDEO -> Box(Modifier.padding(bottom = 4.dp), contentAlignment = Alignment.Center) {
            Image(
                shown.thumb!!, if (shown.kind == WaMedia.Kind.VIDEO) "Video" else "Picture",
                Modifier.widthIn(max = 296.dp).heightIn(max = 360.dp).clip(RoundedCornerShape(8.dp)).clickable {
                    val uri = WaMedia.uri(context, ref) ?: return@clickable say("That file is out of reach now.")
                    if (shown.kind == WaMedia.Kind.PICTURE) showPicture(uri) else if (!play(context, uri, "video/*")) say("No app on this phone plays videos.")
                },
                contentScale = ContentScale.Fit,
            )
            if (shown.kind == WaMedia.Kind.VIDEO) Box(Modifier.size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.PlayArrow, null, tint = Color.White)
            }
        }
        WaMedia.Kind.AUDIO -> {
            val playing by Voice.playing.collectAsState()
            val on = playing == ref
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (on) Voice.stop() else if (!Voice.play(context, ref)) say("That voice message couldn't be played.") }) {
                    Icon(if (on) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (on) "Pause" else "Play", tint = c.primary)
                }
                Spacer(Modifier.width(4.dp))
                Text("Voice message · " + length(shown.length ?: 0), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            }
        }
        WaMedia.Kind.OTHER -> Unit
    }
}

private fun length(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

private fun play(context: Context, uri: Uri, type: String): Boolean {
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        .apply { clipData = ClipData.newRawUri(null, uri) }
    return runCatching { context.startActivity(Intent.createChooser(view, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
}

/** One voice message playing at a time, from WhatsApp's folder; stops by itself at its end. */
object Voice {
    val playing = MutableStateFlow<String?>(null)
    private var player: MediaPlayer? = null

    fun play(context: Context, ref: String): Boolean {
        stop()
        val uri = WaMedia.uri(context, ref) ?: return false
        return runCatching {
            player = MediaPlayer().apply {
                setDataSource(context.applicationContext, uri)
                setOnCompletionListener { stop() }
                prepare(); start()
            }
            playing.value = ref
        }.onFailure { stop() }.isSuccess
    }

    fun stop() {
        runCatching { player?.release() }
        player = null
        playing.value = null
    }
}
