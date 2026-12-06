package com.nameengine.android

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/** Reference adapter, not compiled here. Records one enrollment take (needs RECORD_AUDIO permission). */
class AudioRecorder(private val sampleRate: Int = 16000) {
    @SuppressLint("MissingPermission")
    fun recordTake(seconds: Float = 2.5f): FloatArray {
        val total = (sampleRate * seconds).toInt()
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, sampleRate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, 4096))
        val pcm = ShortArray(total)
        rec.startRecording()
        var read = 0
        while (read < total) {
            val n = rec.read(pcm, read, minOf(2048, total - read))
            if (n <= 0) break
            read += n
        }
        rec.stop(); rec.release()
        return FloatArray(read) { pcm[it] / 32768f }
    }
}
