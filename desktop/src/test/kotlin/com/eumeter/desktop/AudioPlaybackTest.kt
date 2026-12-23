package com.eumeter.desktop

import com.eumeter.desktop.store.AudioPlayer
import com.eumeter.desktop.store.AudioRecorder
import net.sourceforge.jaad.aac.Decoder
import net.sourceforge.jaad.aac.SampleBuffer
import net.sourceforge.jaad.mp4.MP4Container
import net.sourceforge.jaad.mp4.api.AudioTrack
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.ui.LogAdapter
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem

/**
 * CROSS-DEVICE playback is the point of these.
 *
 * The phone records AAC in an .m4a; javax.sound.sampled reads only
 * WAVE/AU/AIFF. Without the decoder path, a desktop could play back only
 * its own recordings and nothing that arrived over sync — so these assert
 * that a phone-shaped file is genuinely decodable, not merely openable.
 *
 * Everything here is made up and lives in a folder of the test's own.
 */
class AudioPlaybackTest {

    /**
     * Recordings written the way the PHONE writes one, and MADE UP: a tone worked out sample by sample, encoded
     * by Android's AAC encoder and wrapped by Android's MPEG-4 writer on the emulator
     * (src/test/phone-recording-source/Tone.java says how). Two, because the phone writes two layouts: a short
     * take has its index (moov) at the front, a take of about 14 seconds or more has it at the END, after the
     * sound, which is the layout that once broke the decoder here.
     *
     * Until 2026-12-22 these tests opened the first .m4a of the real record in ~/eumeter instead, and its
     * data.json. No test reads the person's record: docs/TESTS.md.
     */
    private val phoneRecordings = listOf("tone-short.m4a", "tone-long.m4a")

    private lateinit var folder: File

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("eumeter-phone-audio").toFile()
        File(folder, "audio").mkdirs()
        for (name in phoneRecordings) {
            val bytes = javaClass.getResourceAsStream("/phone-recording/$name")?.use { it.readBytes() }
            assertNotNull("the made-up recording $name is a test resource", bytes)
            File(folder, "audio/$name").writeBytes(bytes!!)
        }
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun phone(name: String) = File(folder, "audio/$name")

    /** The top-level boxes of an MPEG-4 file, in the order they stand. */
    private fun boxes(file: File): List<String> = RandomAccessFile(file, "r").use { raf ->
        val out = ArrayList<String>()
        var at = 0L
        while (at + 8 <= raf.length()) {
            raf.seek(at)
            var size = raf.readInt().toLong() and 0xFFFFFFFFL
            val name = ByteArray(4).also { raf.readFully(it) }.toString(Charsets.ISO_8859_1)
            if (size == 1L) size = raf.readLong()
            if (size == 0L) size = raf.length() - at
            out += name
            if (size < 8) break
            at += size
        }
        out
    }

    @Test
    fun `the made-up recordings have the two layouts a phone writes`() {
        val short = boxes(phone("tone-short.m4a"))
        val long = boxes(phone("tone-long.m4a"))
        assertEquals("ftyp", short.first())
        assertEquals("ftyp", long.first())
        assertTrue("a short take: the index before the sound, $short", short.indexOf("moov") < short.indexOf("mdat"))
        assertTrue("a long take: the index after the sound, $long", long.indexOf("moov") > long.indexOf("mdat"))
    }

    @Test
    fun `a recording as the desktop writes one plays back`() {
        // The desktop's own takes are WAVE, 16 bits (AudioRecorder). This one is a made-up tone written by Java's
        // own writer, with no sound device asked for anything.
        val rate = 44_100
        val pcm = ByteArray(rate / 2 * 2)
        for (i in 0 until rate / 2) {
            val v = (0.3 * Math.sin(2 * Math.PI * 440 * i / rate) * Short.MAX_VALUE).toInt()
            pcm[2 * i] = v.toByte(); pcm[2 * i + 1] = (v shr 8).toByte()
        }
        val take = File(folder, "audio/take.wav")
        AudioSystem.write(
            AudioInputStream(pcm.inputStream(), AudioFormat(rate.toFloat(), 16, 1, true, false), (rate / 2).toLong()),
            AudioFileFormat.Type.WAVE, take,
        )
        assertTrue("a WAV must be playable", AudioPlayer().canPlay(take))
    }

    /** With the microphone: a probe run by hand (EUMETER_MIC_PROBE; see AudioRecorderTest for why). */
    @Test
    fun `a desktop recording plays back`() {
        assumeTrue("a probe: EUMETER_MIC_PROBE", System.getenv("EUMETER_MIC_PROBE") != null)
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
        for (name in phoneRecordings) {
            assertTrue(
                "an .m4a from the phone must be playable on the desktop: $name",
                AudioPlayer().canPlay(phone(name)),
            )
        }
    }

    @Test
    fun `phone audio decodes to real samples rather than silence`() {
        for (name in phoneRecordings) RandomAccessFile(phone(name), "r").use { raf ->
            val track = MP4Container(raf).movie?.tracks
                ?.filterIsInstance<AudioTrack>()?.firstOrNull()
            assertTrue("$name: the container must expose an audio track", track != null)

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
            assertTrue("$name: frames should decode", frames > 40)
            assertTrue("$name: and yield PCM", pcmBytes > 0)
            // Silence would decode to all-zero bytes; the tone does not.
            assertTrue("$name: decoded audio must not be silence ($nonZero of $pcmBytes)", nonZero > pcmBytes / 2)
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
        // A made-up record in a folder of the test's own: two rows as the phone's export writes them, each with
        // the portable reference; one whose file has not arrived, one deleted.
        fun row(uid: String, ref: String) = JSONObject()
            .put("uid", uid).put("updatedAt", 5L).put("writerId", "phone")
            .put("timestamp", 1_000L).put("durationMs", 1_000L).put("audioFile", ref)
            // the phone's own path, which means nothing on a computer and must not be what is followed
            .put("filePath", "/data/user/0/com.eumeter.app/files/audio/${ref.substringAfterLast('/')}")
        File(folder, "data.json").writeText(
            JSONObject().put("version", 1).put("kind", "eumeter-data").put(
                "audioRecordings",
                JSONArray()
                    .put(row("a-short", "audio/tone-short.m4a"))
                    .put(row("a-long", "audio/tone-long.m4a"))
                    .put(row("a-not-here", "audio/not-arrived-yet.m4a"))
                    .put(row("a-gone", "audio/tone-short.m4a").put("deletedAt", 9L)),
            ).toString(),
        )
        val store = DesktopStore(folder, "desk", deviceName = "desk").also { it.load() }
        val audio = LogAdapter(store).source().audio.associateBy { it.uid }
        assertEquals("the deleted row is not shown", setOf("a-short", "a-long", "a-not-here"), audio.keys)

        val player = AudioPlayer()
        for (uid in listOf("a-short", "a-long")) {
            val shown = audio.getValue(uid)
            assertTrue("the reference followed is the portable one: ${shown.filePath}", shown.filePath.startsWith("audio/"))
            // as the log resolves it (LogScreen: File(store.folder, audio.filePath))
            val file = File(store.folder, shown.filePath)
            assertTrue("${shown.filePath} is a file in the folder", file.isFile)
            assertTrue("${shown.filePath} should be playable on the desktop", player.canPlay(file))
        }
        val missing = File(store.folder, audio.getValue("a-not-here").filePath)
        assertFalse("a recording whose file has not arrived is not pretended", player.canPlay(missing))
    }

    @Test
    fun `stopping when idle is harmless`() {
        val player = AudioPlayer()
        assertFalse(player.isPlaying)
        player.stop()
        assertFalse(player.isPlaying)
    }
}
