package com.eumeter.desktop.ui

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/** The desktop's half of a panel's picture icon: pick a file, shrink it to a tiny PNG, base64. */
fun pickTinyIconFile(): File? {
    val chooser = javax.swing.JFileChooser().apply {
        dialogTitle = "Choose a picture for the icon"
        fileFilter = javax.swing.filechooser.FileNameExtensionFilter("Pictures", "png", "jpg", "jpeg", "gif", "bmp", "webp")
        preferredSize = java.awt.Dimension(820, 540)
    }
    return if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

/** Pick a picture file for a place's background (the phone's photo picker, here). */
fun pickPictureFile(title: String = "Choose a background picture"): File? {
    val chooser = javax.swing.JFileChooser().apply {
        dialogTitle = title
        fileFilter = javax.swing.filechooser.FileNameExtensionFilter("Pictures", "png", "jpg", "jpeg", "gif", "bmp", "webp")
        preferredSize = java.awt.Dimension(820, 540)
    }
    return if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

fun encodeTinyIcon(file: File, maxPx: Int = 80): String? = runCatching {
    val src = ImageIO.read(file) ?: return@runCatching null
    val scale = maxPx.toFloat() / maxOf(src.width, src.height).coerceAtLeast(1)
    val w = (src.width * minOf(scale, 1f)).toInt().coerceAtLeast(1)
    val h = (src.height * minOf(scale, 1f)).toInt().coerceAtLeast(1)
    val small = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
    val g = small.createGraphics()
    g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    g.drawImage(src, 0, 0, w, h, null)
    g.dispose()
    val out = ByteArrayOutputStream()
    ImageIO.write(small, "png", out)
    java.util.Base64.getEncoder().encodeToString(out.toByteArray())
}.getOrNull()
