package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.app.domain.sync.TextPieces
import com.eumeter.desktop.ui.EumeterColors
import com.eumeter.desktop.ui.EumeterTypography
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * VISUAL MOCKUPS of the inline merge review — the real composable rendered
 * headlessly, so what is looked at before deploying is what will ship.
 * Writes PNGs when MOCKUP_DIR is set; otherwise just checks it renders.
 */
class MergeReviewMockupTest {

    private val base = listOf(
        "# Tuesday",
        "",
        "Slept badly, up at 5. Coffee on the balcony, cold.",
        "Long call with M about the flat. Nothing decided.",
        "",
        "## To carry",
        "- ring the dentist",
        "- draft the reply to the landlord",
        "- book the train for the 3rd",
        "- return the library books",
        "",
        "Evening: read two chapters, gave up on the film.",
    ).joinToString("\n")

    // Phone: deleted the carry list entries that are done, rewrote one line.
    private val phone = listOf(
        "# Tuesday",
        "",
        "Slept badly, up at 5. Coffee on the balcony, cold.",
        "Long call with M about the flat. Nothing decided, again.",
        "",
        "## To carry",
        "- draft the reply to the landlord",
        "- book the train for the 3rd",
        "",
        "Evening: read two chapters, gave up on the film.",
    ).joinToString("\n")

    // Desktop: appended, and rewrote the same line differently.
    private val desktop = listOf(
        "# Tuesday",
        "",
        "Slept badly, up at 5. Coffee on the balcony, cold.",
        "Long call with M about the flat — she wants to sell.",
        "",
        "## To carry",
        "- ring the dentist",
        "- draft the reply to the landlord",
        "- book the train for the 3rd",
        "- return the library books",
        "",
        "Evening: read two chapters, gave up on the film.",
        "Wrote to Dad. Bed by eleven for once.",
    ).joinToString("\n")

    private fun render(name: String, w: Int, h: Int, pieces: List<TextPieces.Piece>, density: Float) {
        val scene = ImageComposeScene(width = w, height = h, density = Density(density)) {
            MaterialTheme(colorScheme = EumeterColors, typography = EumeterTypography) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    com.eumeter.ui.note.MergeReviewView(
                        pieces = pieces,
                        threeWay = true,
                        labels = com.eumeter.ui.note.VersionSides.of(
                            com.eumeter.ui.note.VersionSides.Side("this device", 1_795_000_000_000L),
                            com.eumeter.ui.note.VersionSides.Side("Pixel", 1_794_990_000_000L),
                            1_795_000_100_000L, java.time.ZoneId.of("UTC"),
                        ),
                        textStyle = MaterialTheme.typography.bodyLarge,
                        mineIsSelf = true,
                        theirsIsSelf = false,
                        onAccept = {}, onReject = {}, onReopen = {}, onEdit = { _, _ -> },
                        onAcceptAll = {}, onKeepEverything = {},
                        onOnlyMine = {}, onOnlyTheirs = {}, onDone = {}, onCancel = {},
                    )
                }
            }
        }
        try {
            scene.render(16_000_000L).close()
            val img = scene.render(32_000_000L)
            val dir = System.getenv("MOCKUP_DIR") ?: return
            val bytes = img.encodeToData(EncodedImageFormat.PNG)!!.bytes
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 1000)
        } finally {
            scene.close()
        }
    }

    @Test
    fun mockups() {
        // Seen on the desktop: mine = desktop text, theirs = phone's.
        val pieces = TextPieces.threeWay(base, mine = desktop, theirs = phone)
        render("desktop-review", 960, 640, pieces, 1f)
        // Seen on the phone (mine = phone text), at phone density.
        val phonePieces = TextPieces.threeWay(base, mine = phone, theirs = desktop)
        render("phone-review", 1080, 2000, phonePieces, 2.625f)
        // Half-way through: the first removal accepted, the second rejected
        // (lines restored), one rewrite kept and the other dropped, the
        // addition still waiting.
        var ruled = phonePieces
        var seenRemoved = 0
        var seenConflict = 0
        phonePieces.forEachIndexed { i, p ->
            when (p.kind) {
                TextPieces.Kind.REMOVED -> {
                    ruled = if (seenRemoved++ == 0) TextPieces.accept(ruled, i) else TextPieces.reject(ruled, i)
                }
                TextPieces.Kind.CONFLICT -> {
                    ruled = if (seenConflict++ == 0) TextPieces.accept(ruled, i) else TextPieces.reject(ruled, i)
                }
                else -> Unit
            }
        }
        render("phone-review-ruled", 1080, 2000, ruled, 2.625f)
    }
}
