package com.eumeter.euview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuLabel
import com.eumeter.look.EuTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * CROP (docs/EUVIEW.md "Pictures"; beside Rotate in a picture's ⋮). The
 * picture fitted to the screen with a frame over it: a corner or an edge is
 * dragged, or the frame as a whole (Crop.kt holds the maths). Nothing is
 * written until asked: "Save a copy…" puts the cut where the person chooses
 * and leaves the original alone; "Save…" writes over the original, where
 * euview may, and ASKS first (the rest of the picture is then gone).
 *
 * [onSave]: the frame, and whether over the original; [done] hears whether
 * it was kept (the screen closes then, and stays as it is otherwise).
 */
@Composable
fun PictureCropScreen(
    src: UriSource,
    onSave: (frame: Crop.Frame, overOriginal: Boolean, done: (Boolean) -> Unit) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var look by remember(src) { mutableStateOf<PictureActs.CropLook?>(null) }
    var failed by remember(src) { mutableStateOf<String?>(null) }
    // the frame is four numbers: kept through turning the phone
    var l by rememberSaveable(src.uri.toString()) { mutableStateOf(0f) }
    var t by rememberSaveable(src.uri.toString()) { mutableStateOf(0f) }
    var r by rememberSaveable(src.uri.toString()) { mutableStateOf(1f) }
    var b by rememberSaveable(src.uri.toString()) { mutableStateOf(1f) }
    val frame = Crop.Frame(l, t, r, b)
    fun set(f: Crop.Frame) { l = f.l; t = f.t; r = f.r; b = f.b }
    var saving by remember { mutableStateOf(false) }
    var askOver by remember { mutableStateOf(false) }
    LaunchedEffect(src) {
        runCatching { withContext(Dispatchers.IO) { PictureActs.cropLook(src) } }
            .onSuccess { look = it }.onFailure { failed = it.message?.takeIf { m -> m.isNotBlank() } ?: "This picture can't be cropped here." }
    }
    BackHandler { if (!saving) onClose() }
    fun save(over: Boolean) { saving = true; onSave(frame, over) { ok -> saving = false; if (ok) onClose() } }
    Column(modifier.fillMaxSize()) {
        EuTopBar("Crop", onBack = { if (!saving) onClose() })
        val pic = look
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                failed != null -> Text(failed!!, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
                pic == null -> CircularProgressIndicator()
                else -> CropCanvas(pic, frame, enabled = !saving, onFrame = ::set)
            }
        }
        if (pic != null) {
            SelectionContainer(Modifier.align(Alignment.CenterHorizontally)) {
                Text(
                    (if (frame.whole) "The whole picture: " else "Kept: ") + Crop.words(Crop.pixels(frame, pic.width, pic.height)) +
                        if (frame.whole) ". Drag a corner or an edge." else " of ${pic.width} × ${pic.height}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (!src.writable) Text(
                "This picture was lent to euview to look at: the crop is kept as a copy, in a place you choose.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            // (a narrow phone in large type: the row scrolls rather than push a button off the screen)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically,
            ) {
                if (saving) CircularProgressIndicator(Modifier.padding(end = 8.dp), strokeWidth = 2.dp)
                TextButton(onClick = { set(Crop.WHOLE) }, enabled = !saving && !frame.whole) { EuLabel("Whole picture") }
                FilledTonalButton(onClick = { save(over = false) }, enabled = !saving && !frame.whole) { EuLabel("Save a copy…") }
                if (src.writable) FilledTonalButton(onClick = { askOver = true }, enabled = !saving && !frame.whole) { EuLabel("Save…") }
            }
        } else if (failed != null) Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.End) {
            FilledTonalButton(onClick = onClose) { EuLabel("Back") }
        }
    }
    if (askOver && look != null) EuConfirm(
        title = "Write the crop over “${src.name}”?",
        text = "The file itself is changed: what lies outside the frame is gone for good, and euview can't bring it back. " +
            "“Save a copy” keeps the original as it is.",
        confirm = "Write over it", destructive = true,
        onConfirm = { askOver = false; save(over = true) },
        onDismiss = { askOver = false },
        dismiss = "Cancel",
    )
}

/** The picture fitted, the part outside the frame dimmed, the frame with its corners; a drag takes the nearest handle. */
@Composable
private fun CropCanvas(pic: PictureActs.CropLook, frame: Crop.Frame, enabled: Boolean, onFrame: (Crop.Frame) -> Unit) {
    val image = remember(pic) { pic.bitmap.asImageBitmap() }
    val accent = MaterialTheme.colorScheme.primary
    val now by androidx.compose.runtime.rememberUpdatedState(frame)
    val put by androidx.compose.runtime.rememberUpdatedState(onFrame)
    /** Where the fitted picture lies in a box of [size] (px): centred, whole, never enlarged past the box. */
    fun fitted(size: Size): Rect {
        val s = minOf(size.width / pic.width, size.height / pic.height)
        val w = pic.width * s; val h = pic.height * s
        return Rect(Offset((size.width - w) / 2f, (size.height - h) / 2f), Size(w, h))
    }
    Canvas(
        Modifier.fillMaxSize().padding(20.dp)
            .semantics { contentDescription = "Crop frame: drag a corner, an edge, or the frame" }
            .pointerInput(pic, enabled) {
                if (!enabled) return@pointerInput
                var held: Crop.Handle? = null
                // a finger's reach round a line, as a finger is wide, not as the picture is
                val reach = 22.dp.toPx()
                detectDragGestures(
                    onDragStart = { at ->
                        val box = fitted(Size(size.width.toFloat(), size.height.toFloat()))
                        held = if (box.width <= 0f || box.height <= 0f) null else Crop.handleAt(
                            now, (at.x - box.left) / box.width, (at.y - box.top) / box.height, reach / box.width, reach / box.height,
                        )
                    },
                    onDragEnd = { held = null }, onDragCancel = { held = null },
                ) { change, by ->
                    val h = held ?: return@detectDragGestures
                    val box = fitted(Size(size.width.toFloat(), size.height.toFloat()))
                    change.consume()
                    // never smaller than a finger can take hold of again, nor than the maths' own least
                    val min = maxOf(Crop.MIN, 2 * reach / minOf(box.width, box.height)).coerceAtMost(0.5f)
                    put(Crop.drag(now, h, by.x / box.width, by.y / box.height, min))
                }
            },
    ) {
        val box = fitted(size)
        drawImage(
            image, srcOffset = IntOffset.Zero, srcSize = IntSize(image.width, image.height),
            dstOffset = IntOffset(box.left.toInt(), box.top.toInt()), dstSize = IntSize(box.width.toInt(), box.height.toInt()),
        )
        val f = Rect(box.left + frame.l * box.width, box.top + frame.t * box.height, box.left + frame.r * box.width, box.top + frame.b * box.height)
        val dim = Color.Black.copy(alpha = 0.55f)
        // what goes: dimmed, in four bands round the frame
        drawRect(dim, Offset(box.left, box.top), Size(box.width, f.top - box.top))
        drawRect(dim, Offset(box.left, f.bottom), Size(box.width, box.bottom - f.bottom))
        drawRect(dim, Offset(box.left, f.top), Size(f.left - box.left, f.height))
        drawRect(dim, Offset(f.right, f.top), Size(box.right - f.right, f.height))
        // the frame: a hairline, thirds inside it, and a short thick stroke at each corner and mid-edge to take hold of
        val thin = 1.dp.toPx(); val thick = 3.dp.toPx(); val arm = minOf(18.dp.toPx(), f.width / 3f, f.height / 3f)
        drawRect(Color.White.copy(alpha = 0.9f), f.topLeft, f.size, style = Stroke(thin))
        for (i in 1..2) {
            drawLine(Color.White.copy(alpha = 0.35f), Offset(f.left + f.width * i / 3f, f.top), Offset(f.left + f.width * i / 3f, f.bottom), thin)
            drawLine(Color.White.copy(alpha = 0.35f), Offset(f.left, f.top + f.height * i / 3f), Offset(f.right, f.top + f.height * i / 3f), thin)
        }
        for ((x, sx) in listOf(f.left to 1f, f.right to -1f)) for ((y, sy) in listOf(f.top to 1f, f.bottom to -1f)) {
            drawLine(accent, Offset(x, y), Offset(x + sx * arm, y), thick)
            drawLine(accent, Offset(x, y), Offset(x, y + sy * arm), thick)
        }
        val cx = f.left + f.width / 2f; val cy = f.top + f.height / 2f
        drawLine(accent, Offset(cx - arm / 2f, f.top), Offset(cx + arm / 2f, f.top), thick)
        drawLine(accent, Offset(cx - arm / 2f, f.bottom), Offset(cx + arm / 2f, f.bottom), thick)
        drawLine(accent, Offset(f.left, cy - arm / 2f), Offset(f.left, cy + arm / 2f), thick)
        drawLine(accent, Offset(f.right, cy - arm / 2f), Offset(f.right, cy + arm / 2f), thick)
    }
}
