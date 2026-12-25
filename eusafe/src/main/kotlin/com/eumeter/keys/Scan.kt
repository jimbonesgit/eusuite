package com.eumeter.keys

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.QrCodeScanner
import com.eumeter.keys.ui.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.FileProvider
import com.eumeter.keys.ui.Hint
import com.eumeter.keys.ui.IconLabel
import com.eumeter.keys.ui.Label
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Reading a one-time-code key's QR code on the phone, with no camera
 * permission and no internet. The ways, as eumeter's "Scan QR" basic orders
 * them (the phone's own scanner → a scanner app → the camera), each offered
 * only if this phone has it:
 *
 *  - THE PHONE'S OWN SCANNER (Android 13+ records the activity its
 *    quick-settings tile opens). It gives nothing back to the app that opened
 *    it; it reads the code and offers to open the otpauth:// link — which
 *    eusafe takes (MainActivity's VIEW filter). So does any other scanner.
 *  - A SCANNER APP that answers the ZXing "SCAN" action hands the text
 *    straight back.
 *  - THE CAMERA APP takes one picture into eusafe's private cache (a file
 *    lent to it for that one shot); eusafe finds the code in it and deletes
 *    the picture at once. The camera app holds the camera permission; eusafe
 *    never does.
 *  - A PICTURE already on the phone (a screenshot of the code), read the same way.
 *
 * The choice is always the person's: nothing is launched unasked.
 */
@Composable
fun rememberCodeScanner(ctx: Context, errand: () -> Unit, say: (String) -> Unit, onScanned: (String) -> Unit, handedOver: (text: String, from: String) -> Unit = { t, _ -> onScanned(t) }): () -> Unit {
    var asking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun readPicture(uri: Uri, ours: File?) {
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                try { QrPicture.read(ctx, uri) } finally { ours?.delete() }
            }
            if (text == null) say("No QR code could be read in that picture. Fill the frame with the code, in good light, and try again.")
            else onScanned(text)
        }
    }

    val shot = remember { File(File(ctx.cacheDir, SCAN_DIR), "code.jpg") }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        if (taken) readPicture(Uri.fromFile(shot), shot) else shot.delete()
    }
    val picture = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) readPicture(uri, null) }
    val zxing = remember { Intent("com.google.zxing.client.android.SCAN").putExtra("SCAN_MODE", "QR_CODE_MODE") }
    // (who answers the scan request: named only when it is one app; with several Android asks the person, and does not say whom they chose)
    val answers = remember {
        runCatching {
            ctx.packageManager.queryIntentActivities(zxing, 0).singleOrNull()?.activityInfo?.let { a ->
                (runCatching { a.loadLabel(ctx.packageManager).toString() }.getOrNull() to a.packageName)
            }
        }.getOrNull()
    }
    val scannerApp = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        // WHAT A SCANNER APP ANSWERS IS THAT APP'S WORD, NOT THE PERSON'S OWN SCAN (2026-12-25, docs/EUSAFE.md §14.47):
        // "the scanner app" is whichever app on the phone answers the scan request, and what it returns it chose.
        // It is offered like a key from a link, naming the app that answered ([CodeDoor.scanner]), never put in unasked.
        if (r.resultCode == Activity.RESULT_OK) r.data?.getStringExtra("SCAN_RESULT")?.take(CodeDoor.MAX)?.let { handedOver(it, CodeDoor.scanner(answers)) }
    }

    val hasScannerApp = remember { zxing.resolveActivity(ctx.packageManager) != null }
    val own = remember {
        runCatching { Settings.Secure.getString(ctx.contentResolver, "show_qr_code_scanner_setting") }.getOrNull()
            ?.let { ComponentName.unflattenFromString(it) }
    }

    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Scan an authenticator code") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (hasScannerApp) TextButton(onClick = {
                    asking = false; errand()
                    runCatching { scannerApp.launch(zxing) }.onFailure { say("The scanner app didn't open.") }
                }) { IconLabel(Icons.Outlined.QrCodeScanner, "Scanner app") }
                TextButton(onClick = {
                    asking = false; errand()
                    runCatching {
                        shot.parentFile?.mkdirs(); shot.delete()
                        camera.launch(FileProvider.getUriForFile(ctx, ctx.packageName + SCAN_AUTHORITY, shot))
                    }.onFailure { say("The camera didn't open.") }
                }) { IconLabel(Icons.Outlined.PhotoCamera, "Take a picture of the code") }
                TextButton(onClick = {
                    asking = false; errand()
                    runCatching { picture.launch(arrayOf("image/*")) }.onFailure { say("The picture chooser didn't open.") }
                }) { IconLabel(Icons.Outlined.Image, "Choose a picture of it") }
                if (own != null) TextButton(onClick = {
                    asking = false; errand()
                    runCatching { ctx.startActivity(Intent().setComponent(own).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { say("The phone's scanner didn't open.") }
                }) { IconLabel(Icons.Outlined.QrCodeScanner, "The phone's scanner") }
                Hint("The QR code a site shows when you switch on two-step sign-in, or an authenticator app's export code (Google Authenticator: Transfer accounts).")
                // 2026-12-14: the same reader takes a network's "join" code (the camera, a picture, a scanner app; the
                // phone's own scanner joins the network itself and hands eusafe nothing)
                Hint("A Wi-Fi network's join code is read too, from the camera, a picture or a scanner app: it becomes a new Wi-Fi entry. eusafe never reads the networks this phone has saved.")
                Hint("A picture is read on this phone and deleted at once; eusafe has no camera access of its own and no internet." +
                    (if (own != null) " The phone's scanner shows the code's link: open it with eusafe." else ""))
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { asking = false }) { Label("Cancel") } },
    )
    return { asking = true }
}

/** The folder in eusafe's cache lent to the camera app for one picture (res/xml/scan_paths.xml). */
const val SCAN_DIR = "scan"
const val SCAN_AUTHORITY = ".scan"

/** Finding a QR code in a picture, on this phone (ZXing's reader; no service, no network). */
object QrPicture {
    private const val LONGEST = 1600

    /** The text of the QR code in the picture at [uri], or null. */
    fun read(ctx: Context, uri: Uri): String? {
        fun open() = if (uri.scheme == "file") File(uri.path!!).inputStream() else ctx.contentResolver.openInputStream(uri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // Asked for the bounds only, decodeStream ALWAYS returns null: only a picture that cannot be opened ends it
        // here. (With the null taken as failure, no picture was ever read: 2026-11-17, emulator.)
        (open() ?: return null).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= LONGEST) sample *= 2
        val bmp = open()?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        // As taken, then smaller: a code that fills a 12-megapixel photo reads better scaled down.
        var b: Bitmap = bmp
        try {
            for (round in 0 until 3) {
                val px = IntArray(b.width * b.height)
                b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
                decode(px, b.width, b.height)?.let { return it }
                if (b.width < 400 || b.height < 400) break
                val smaller = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
                if (b !== bmp) b.recycle()
                b = smaller
            }
            return null
        } finally {
            if (b !== bmp) b.recycle()
            bmp.recycle()
        }
    }

    /** The text of the QR code in [width]×[height] ARGB [pixels], or null. Pure: tested without a phone. */
    fun decode(pixels: IntArray, width: Int, height: Int): String? {
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.CHARACTER_SET to "UTF-8",
        )
        val source = RGBLuminanceSource(width, height, pixels)
        // Two ways of telling dark from light, then the same for a light-on-dark code.
        for (src in listOf(source, source.invert())) {
            for (bits in listOf(BinaryBitmap(HybridBinarizer(src)), BinaryBitmap(GlobalHistogramBinarizer(src)))) {
                try { return QRCodeReader().decode(bits, hints).text } catch (_: Exception) { /* not found this way */ }
            }
        }
        return null
    }
}
