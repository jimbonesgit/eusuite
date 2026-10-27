package com.eumeter.app.ui.components.panel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream

/**
 * A picked picture → the tiny PNG a panel's icon stores inline
 * (PanelIcon.image): decoded with a sample size so a camera photo never
 * lands in memory whole, then scaled to [maxPx] on its longer side. A few
 * KB, so it rides in the panel's displayConfig to every device.
 */
fun encodeTinyIcon(context: Context, uri: Uri, maxPx: Int = 80): String? = runCatching {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val longer = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
    var sample = 1
    while (longer / (sample * 2) >= maxPx * 2) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val src = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return@runCatching null
    val scale = maxPx.toFloat() / maxOf(src.width, src.height).coerceAtLeast(1)
    val w = (src.width * scale).toInt().coerceAtLeast(1)
    val h = (src.height * scale).toInt().coerceAtLeast(1)
    val small = if (scale < 1f) Bitmap.createScaledBitmap(src, w, h, true) else src
    val out = ByteArrayOutputStream()
    small.compress(Bitmap.CompressFormat.PNG, 100, out)
    if (small !== src) src.recycle()
    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}.getOrNull()
