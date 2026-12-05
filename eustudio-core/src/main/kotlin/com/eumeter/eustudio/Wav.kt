package com.eumeter.eustudio

import com.eumeter.common.SafeFile
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A recording as the engine wants it: one channel (several are mixed), samples -1..1. */
class WavData(val sampleRate: Int, val channels: Int, val mono: FloatArray) {
    val seconds: Double get() = mono.size.toDouble() / sampleRate
}

/**
 * WAV files, read and written here so that a recording is an ordinary file
 * any program opens. Read: PCM of 8, 16, 24 or 32 bits and 32-bit float, any
 * number of channels. Written: 16-bit PCM.
 */
object Wav {

    fun read(file: File): WavData = read(file.readBytes())

    fun read(bytes: ByteArray): WavData {
        if (bytes.size < 12 || String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" || String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE")
            throw IOException("not a WAV file")
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var format = 0; var channels = 0; var rate = 0; var bits = 0
        var dataAt = -1; var dataLen = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val len = b.getInt(pos + 4)
            val body = pos + 8
            if (len < 0) throw IOException("a broken WAV file")
            if (id == "fmt " && len >= 16 && body + 16 <= bytes.size) {
                format = b.getShort(body).toInt() and 0xFFFF
                channels = b.getShort(body + 2).toInt() and 0xFFFF
                rate = b.getInt(body + 4)
                bits = b.getShort(body + 14).toInt() and 0xFFFF
                // "extensible": the real format is the first two bytes of the sub-format
                if (format == 0xFFFE && len >= 26 && body + 26 <= bytes.size) format = b.getShort(body + 24).toInt() and 0xFFFF
            } else if (id == "data") {
                dataAt = body
                // a recorder stopped abruptly leaves a length longer than the file: take what is there
                dataLen = minOf(len, bytes.size - body)
                break
            }
            pos = body + len + (len and 1)
        }
        if (channels < 1 || rate < 1 || dataAt < 0) throw IOException("a WAV file without sound in it")
        val width = bits / 8
        if (!((format == 1 && width in 1..4) || (format == 3 && width == 4)))
            throw IOException("a WAV kind this cannot read (format $format, $bits bits); 16-bit PCM always works")
        val frames = dataLen / (width * channels)
        val mono = FloatArray(frames)
        var p = dataAt
        for (f in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) {
                sum += when {
                    format == 3 -> b.getFloat(p)
                    width == 1 -> ((bytes[p].toInt() and 0xFF) - 128) / 128f
                    width == 2 -> b.getShort(p) / 32768f
                    width == 3 -> (((bytes[p].toInt() and 0xFF) or ((bytes[p + 1].toInt() and 0xFF) shl 8) or (bytes[p + 2].toInt() shl 16))) / 8388608f
                    else -> b.getInt(p) / 2147483648f
                }
                p += width
            }
            mono[f] = sum / channels
        }
        return WavData(rate, channels, mono)
    }

    /** 16-bit PCM bytes of [samples] (interleaved when [channels] is 2). */
    fun bytes(samples: FloatArray, channels: Int, sampleRate: Int, count: Int = samples.size): ByteArray {
        val data = count * 2
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(36 + data).put("WAVE".toByteArray(Charsets.US_ASCII))
        b.put("fmt ".toByteArray(Charsets.US_ASCII)).putInt(16).putShort(1).putShort(channels.toShort())
            .putInt(sampleRate).putInt(sampleRate * channels * 2).putShort((channels * 2).toShort()).putShort(16)
        b.put("data".toByteArray(Charsets.US_ASCII)).putInt(data)
        for (i in 0 until count) {
            val v = samples[i].coerceIn(-1f, 1f)
            b.putShort(Math.round(v * 32767f).toShort())
        }
        return b.array()
    }

    /** Written the family's safe way: never half a file where a reader could find it. */
    fun write(file: File, samples: FloatArray, channels: Int, sampleRate: Int, count: Int = samples.size) =
        SafeFile.write(file, bytes(samples, channels, sampleRate, count))
}
