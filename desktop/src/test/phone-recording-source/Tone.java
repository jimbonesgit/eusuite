import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import java.nio.ByteBuffer;

/**
 * WHERE THE TWO MADE-UP PHONE RECORDINGS CAME FROM (../resources/phone-recording/, read by AudioPlaybackTest).
 *
 * A tone worked out here, sample by sample (eight notes, one a second; no microphone, nobody's voice or room),
 * encoded by Android's own AAC encoder and wrapped by Android's own MPEG-4 writer: the writer the phone's
 * MediaRecorder uses (app/…/data/audio/AudioRecorderController.kt: MPEG_4 + AAC, whose defaults are 44100 Hz,
 * one channel, 12200 bits a second). That writer keeps 3 KB free at the front for the index (moov) and puts it
 * there when it fits; a recording of about 14 seconds or more outgrows it and the index goes to the END, after
 * the sound. Both shapes are kept: tone-short.m4a (1 s, index first) and tone-long.m4a (16 s, index last, the
 * layout that once broke the desktop's decoder).
 *
 * Not compiled by the build. Made on the emulator (Android 17, 2026-12-22), never on a phone:
 *   javac -source 11 -target 11 -cp $SDK/platforms/android-35/android.jar -d out Tone.java
 *   d8 --lib $SDK/platforms/android-35/android.jar --output . out/Tone.class
 *   adb push classes.dex /data/local/tmp/tone.dex
 *   adb shell "CLASSPATH=/data/local/tmp/tone.dex app_process / Tone /data/local/tmp/tone.m4a 12200 16"
 */
public class Tone {
    public static void main(String[] a) throws Exception {
        final int rate = 44100; final int secs = Integer.parseInt(a[2]); final int n = rate * secs;
        byte[] pcm = new byte[n * 2];
        for (int i = 0; i < n; i++) {
            double t = i / (double) rate;
            double[] notes = {440, 494, 554, 587, 659, 587, 554, 494};
            double in = t - Math.floor(t);
            double env = Math.min(1.0, Math.min(in / 0.05, (1.0 - in) / 0.05));
            double hz = notes[((int) t) % notes.length];
            double v = 0.35 * Math.sin(2 * Math.PI * hz * in) + 0.2 * Math.sin(2 * Math.PI * hz * 1.5 * in);
            short s = (short) Math.round(env * v * 32767);
            pcm[2 * i] = (byte) s; pcm[2 * i + 1] = (byte) (s >> 8);
        }
        MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1);
        f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        f.setInteger(MediaFormat.KEY_BIT_RATE, Integer.parseInt(a[1]));
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
        MediaCodec c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        c.start();
        MediaMuxer m = new MediaMuxer(a[0], MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        int track = -1; int off = 0; boolean inDone = false, outDone = false; int frames = 0;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (!outDone) {
            if (!inDone) {
                int ix = c.dequeueInputBuffer(10000);
                if (ix >= 0) {
                    ByteBuffer b = c.getInputBuffer(ix);
                    int len = Math.min(b.remaining(), pcm.length - off);
                    long pts = (off / 2) * 1000000L / rate;
                    if (len <= 0) { c.queueInputBuffer(ix, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true; }
                    else { b.put(pcm, off, len); c.queueInputBuffer(ix, 0, len, pts, 0); off += len; }
                }
            }
            int ox = c.dequeueOutputBuffer(info, 10000);
            if (ox == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = m.addTrack(c.getOutputFormat()); m.start(); }
            else if (ox >= 0) {
                if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                    m.writeSampleData(track, c.getOutputBuffer(ox), info); frames++;
                }
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                c.releaseOutputBuffer(ox, false);
            }
        }
        m.stop(); m.release(); c.stop(); c.release();
        System.out.println("wrote " + a[0] + " frames=" + frames + " codec=" + "aac");
    }
}
