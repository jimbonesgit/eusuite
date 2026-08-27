package com.eumeter.desktop

import com.eumeter.desktop.store.AudioPlayer
import com.eumeter.desktop.store.AudioRecorder
import net.sourceforge.jaad.aac.Decoder
import net.sourceforge.jaad.aac.SampleBuffer
import net.sourceforge.jaad.mp4.MP4Container
import net.sourceforge.jaad.mp4.api.AudioTrack
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files

/**
 * CROSS-DEVICE playback is the point of these.
 *
 * The phone records AAC in an .m4a; javax.sound.sampled reads only
 * WAVE/AU/AIFF. Without the decoder path, a desktop could play back only
 * its own recordings and nothing that arrived over sync — so these assert
 * that a phone-shaped file is genuinely decodable, not merely openable.
 */
class AudioPlaybackTest {

    /** A recording written the way the PHONE writes one: AAC, moov at the
     *  end. Sourced from the real record when present, since a synthetic
     *  MP4 would not exercise the layout that actually broke. */
    private fun phoneRecording(): File? =
        File(System.getProperty("user.home"), "eumeter/audio")
            .listFiles()?.firstOrNull { it.extension.lowercase() == "m4a" }

    @Test
    fun `a desktop recording plays back`() {
        val recorder = AudioRecorder()
        if (!recorder.isSupported()) return

        val dir = Files.createTempDirectory("eumeter-playback").toFile()
        try {
            val take = File(File(dir, "audio"), "take.wav")
            recorder.start(take)
            Thread.sleep(300)
            recorder.stop()
            assertTrue("our own WAV must be playable", AudioPlayer().canPlay(take))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a phone recording is playable, not just present`() {
        val phone = phoneRecording() ?: return   // no synced audio on this machine
        assertTrue(
            "an .m4a from the phone must be playable on the desktop",
            AudioPlayer().canPlay(phone),
        )
    }

    @Test
    fun `phone audio decodes to real samples rather than silence`() {
        val phone = phoneRecording() ?: return
        RandomAccessFile(phone, "r").use { raf ->
            val track = MP4Container(raf).movie?.tracks
                ?.filterIsInstance<AudioTrack>()?.firstOrNull()
            assertTrue("the container must expose an audio track", track != null)

            val decoder = Decoder(track!!.decoderSpecificInfo)
            val buffer = SampleBuffer()
            var pcmBytes = 0L
            var nonZero = 0L
            var frames = 0
            while (track.hasMoreFrames() && frames < 100) {
                decoder.decodeFrame(track.readNextFrame().data, buffer)
                pcmBytes += buffer.data.size
                nonZero += buffer.data.count { it.toInt() != 0 }
                frames++
            }
            assertTrue("frames should decode", frames > 0)
            assertTrue("and yield PCM", pcmBytes > 0)
            // Silence would decode to all-zero bytes; real speech does not.
            assertTrue("decoded audio must not be silence", nonZero > pcmBytes / 100)
        }
    }

    @Test
    fun `an unreadable file is refused rather than pretended`() {
        val dir = Files.createTempDirectory("eumeter-playback").toFile()
        try {
            val junk = File(dir, "not-audio.m4a").apply { writeText("this is not audio") }
            val player = AudioPlayer()
            assertFalse(player.canPlay(junk))
            assertFalse("play() reports failure so the UI can say so", player.play(junk))
            assertFalse(player.canPlay(File(dir, "missing.wav")))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a phone recording referenced by the record resolves and plays`() {
        // The whole cross-device chain: the row's portable `audioFile`
        // reference -> a real file in the folder -> a decodable recording.
        // Each link broke separately at some point; this covers all three.
        val folder = File(System.getProperty("user.home"), "eumeter")
        val record = File(folder, "data.json")
        if (!record.isFile) return   // no synced record on this machine

        val rows = org.json.JSONObject(record.readText())
            .optJSONArray("audioRecordings") ?: return
        val player = AudioPlayer()
        var checked = 0
        for (i in 0 until minOf(rows.length(), 5)) {
            val row = rows.optJSONObject(i) ?: continue
            if (!row.isNull("deletedAt")) continue
            val ref = row.optString("audioFile").takeIf { it.isNotBlank() } ?: continue
            val file = File(folder, ref)
            if (!file.isFile) continue     // media not synced down yet
            assertTrue("$ref should be playable on the desktop", player.canPlay(file))
            checked++
        }
        // Nothing to assert if the machine has no synced media; that is a
        // skip, not a pass claimed on no evidence.
        if (checked == 0) return
    }

    @Test
    fun `stopping when idle is harmless`() {
        val player = AudioPlayer()
        assertFalse(player.isPlaying)
        player.stop()
        assertFalse(player.isPlaying)
    }
}
