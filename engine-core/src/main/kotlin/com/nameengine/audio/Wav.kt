package com.nameengine.audio

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Minimal 16-bit PCM WAV reader/writer (mono, any rate). Android code uses AudioRecord instead. */
object Wav {
    data class Audio(val samples: FloatArray, val sampleRate: Int)

    fun read(file: File): Audio = read(file.readBytes())

    fun read(bytes: ByteArray): Audio {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE") { "Not a WAV file" }
        var pos = 12
        var channels = 1; var rate = 16000; var bits = 16
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            var size = bb.getInt(pos + 4)
            if (id == "data" && (size <= 0 || pos + 8 + size > bytes.size)) size = bytes.size - pos - 8  // streamed WAVs
            if (id == "fmt ") {
                channels = bb.getShort(pos + 10).toInt()
                rate = bb.getInt(pos + 12)
                bits = bb.getShort(pos + 22).toInt()
            } else if (id == "data") {
                require(bits == 16) { "Only 16-bit PCM supported" }
                val frames = size / (2 * channels)
                val out = FloatArray(frames)
                for (i in 0 until frames) {
                    var acc = 0f
                    for (c in 0 until channels) acc += bb.getShort(pos + 8 + (i * channels + c) * 2) / 32768f
                    out[i] = acc / channels
                }
                return Audio(out, rate)
            }
            pos += 8 + size + (size and 1)
        }
        error("No data chunk")
    }

    fun write(file: File, samples: FloatArray, sampleRate: Int) {
        val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { data.putShort((it.coerceIn(-1f, 1f) * 32767).toInt().toShort()) }
        val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        hdr.put("RIFF".toByteArray()).putInt(36 + data.capacity()).put("WAVE".toByteArray())
        hdr.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2)
            .putShort(2).putShort(16)
        hdr.put("data".toByteArray()).putInt(data.capacity())
        file.writeBytes(ByteArrayOutputStream().apply { write(hdr.array()); write(data.array()) }.toByteArray())
    }

    /** Linear-interpolation resampler; adequate for 22.05k -> 16k test fixtures. Use a proper filter on device. */
    fun resample(x: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to) return x
        val n = (x.size.toLong() * to / from).toInt()
        val ratio = from.toDouble() / to
        return FloatArray(n) { i ->
            val t = i * ratio
            val k = t.toInt()
            val f = (t - k).toFloat()
            val a = x[k.coerceAtMost(x.lastIndex)]
            val b = x[(k + 1).coerceAtMost(x.lastIndex)]
            a + (b - a) * f
        }
    }
}
