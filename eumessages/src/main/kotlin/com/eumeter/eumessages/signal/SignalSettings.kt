package com.eumeter.eumessages.signal

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.eumeter.eumessages.Store
import com.eumeter.eumessages.loaded
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

/**
 * Settings › Signal: link eumessages as one of the person's Signal devices
 * (a code scanned with Signal on their phone), see how the link stands,
 * unlink. Offered, never pressed.
 */
@Composable
fun SignalSettings(store: Store) {
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val linked = loaded(store, initial = false) { SignalLink.linked(context) }
    val state by SignalLink.state.collectAsState()
    val url by SignalLink.linkUrl.collectAsState()
    var askUnlink by remember { mutableStateOf(false) }
    EuSection("Signal", null)
    Text(
        if (linked) "Linked: eumessages is one of your Signal devices. Messages arrive here directly and what you write goes from here, at any time."
        else "Signal's messages reach eumessages through its notifications. Linked as one of your Signal devices (as Signal Desktop is), they arrive and go from here directly. eumessages then goes online for Signal.",
        style = MaterialTheme.typography.bodySmall, color = muted,
    )
    if (!linked && url == null) TextButton(onClick = { SignalLink.startLink(context) }, contentPadding = PaddingValues(0.dp)) { EuLabel("Link with Signal") }
    url?.let { u ->
        val qr = remember(u) { qr(u, 640) }
        Image(qr, "Code to scan with Signal", Modifier.padding(vertical = 8.dp).size(240.dp).background(Color.White).padding(8.dp))
        TextButton(onClick = { SignalLink.cancelLink() }, contentPadding = PaddingValues(0.dp)) { EuLabel("Cancel") }
    }
    if (linked) TextButton(onClick = { askUnlink = true }, contentPadding = PaddingValues(0.dp)) { EuLabel("Unlink", color = MaterialTheme.colorScheme.error) }
    if (state.isNotBlank()) SelectionContainer { Text(state, style = MaterialTheme.typography.bodySmall, color = muted) }
    Spacer(Modifier.height(20.dp))
    if (askUnlink) AlertDialog(
        onDismissRequest = { askUnlink = false },
        title = { Text("Unlink Signal?") },
        text = { Text("eumessages stops being one of your Signal devices here. What it already kept stays. Remove it from your phone's list too: Signal › Settings › Linked devices.") },
        confirmButton = { TextButton({ askUnlink = false; SignalLink.unlink(context); store.bump() }) { EuLabel("Unlink", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ askUnlink = false }) { EuLabel("Cancel") } },
    )
}

private fun qr(text: String, size: Int): ImageBitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val px = IntArray(size * size) { i -> if (m[i % size, i / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
}
