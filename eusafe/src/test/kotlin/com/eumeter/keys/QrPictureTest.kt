package com.eumeter.keys

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The picture reader, on pictures drawn here: a code as a site shows it, small in a larger frame, and light-on-dark. */
class QrPictureTest {
    private val link = "otpauth://totp/Example:alice%40example.org?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Example&digits=6&period=30"

    /** [link] as a QR code of [code] pixels a side, placed in a [frame]-pixel square picture. */
    private fun picture(code: Int, frame: Int, dark: Int = 0xFF101010.toInt(), light: Int = 0xFFF4F4F4.toInt()): IntArray {
        val m = QRCodeWriter().encode(link, BarcodeFormat.QR_CODE, code, code)
        val off = (frame - code) / 2
        return IntArray(frame * frame) { i ->
            val x = i % frame - off; val y = i / frame - off
            if (x in 0 until code && y in 0 until code && m.get(x, y)) dark else light
        }
    }

    @Test fun readsACodeThatFillsThePicture() = assertEquals(link, QrPicture.decode(picture(600, 600), 600, 600))

    @Test fun readsASmallCodeInALargePicture() = assertEquals(link, QrPicture.decode(picture(360, 1200), 1200, 1200))

    @Test fun readsALightCodeOnDark() =
        assertEquals(link, QrPicture.decode(picture(600, 700, dark = 0xFFEEEEEE.toInt(), light = 0xFF181818.toInt()), 700, 700))

    @Test fun aPictureWithNoCodeReadsAsNone() = assertNull(QrPicture.decode(IntArray(400 * 400) { 0xFF808080.toInt() }, 400, 400))
}
