package com.nameengine.profile

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Profile sent to the ESP32 over BLE. JSON metadata (small, human-readable) + a binary template
 * blob (see [TemplateCodec]). Both are written to flash on the device.
 */
data class NameProfile(
    val profileVersion: Int = 1,
    val displayName: String,
    val pronunciationId: Int?,
    val phones: String?,          // internal phone string, e.g. "m r i N aa l"
    val ipa: String?,
    val espeak: String?,
    val stressedSyllable: Int?,
    val algorithm: String = "MFCC_DTW",
    val sampleRate: Int = 16000,
    val mfccCoefficients: Int = 13,
    val enrollmentCount: Int = 0,
    val threshold: Float? = null,
    val calibrated: Boolean = false,
    val activationMode: String = "personalized",
    val offline: Boolean = true,
    val enrollmentComplete: Boolean = false,
) {
    fun toJson(): String {
        fun s(v: String?) = if (v == null) "null" else "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        return """
{
  "profile_version": $profileVersion,
  "display_name": ${s(displayName)},
  "pronunciation": {
    "id": ${pronunciationId ?: "null"},
    "phones": ${s(phones)},
    "ipa": ${s(ipa)},
    "espeak": ${s(espeak)},
    "stressed_syllable": ${stressedSyllable ?: "null"}
  },
  "wake_word": {
    "algorithm": ${s(algorithm)},
    "sample_rate": $sampleRate,
    "mfcc_coefficients": $mfccCoefficients,
    "enrollment_count": $enrollmentCount,
    "threshold": ${threshold ?: "null"},
    "calibrated": $calibrated
  },
  "activation_mode": ${s(activationMode)},
  "offline": $offline,
  "enrollment_complete": $enrollmentComplete
}
""".trim()
    }
}

/**
 * Binary template file, little-endian, shared with firmware/profile_storage.cpp:
 *
 *   char[4]  magic "NPT1"
 *   u16      version (1)
 *   u16      num_coeffs
 *   u16      num_templates
 *   u16      k (nearest neighbours)
 *   f32      threshold
 *   f32      band_ratio
 *   repeat num_templates:
 *     u16    num_frames
 *     u16    reserved (0)
 *     f32    features[num_frames * num_coeffs]   (row-major, CMN-normalised MFCC)
 *   u32      CRC-32 (IEEE) of everything above
 */
object TemplateCodec {
    data class Decoded(val templates: List<Array<FloatArray>>, val threshold: Float, val k: Int, val bandRatio: Float)

    fun encode(templates: List<Array<FloatArray>>, threshold: Float, k: Int = 3, bandRatio: Float = 0.3f): ByteArray {
        require(templates.isNotEmpty())
        val d = templates[0][0].size
        val size = 20 + templates.sumOf { 4 + it.size * d * 4 }
        val bb = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("NPT1".toByteArray()).putShort(1).putShort(d.toShort()).putShort(templates.size.toShort())
            .putShort(k.toShort()).putFloat(threshold).putFloat(bandRatio)
        for (t in templates) {
            require(t.size <= 0xFFFF)
            bb.putShort(t.size.toShort()).putShort(0)
            for (f in t) { require(f.size == d); f.forEach { bb.putFloat(it) } }
        }
        val body = bb.array()
        val crc = java.util.zip.CRC32().apply { update(body) }.value.toInt()
        return ByteArrayOutputStream().apply {
            write(body)
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(crc).array())
        }.toByteArray()
    }

    fun decode(bytes: ByteArray): Decoded {
        require(bytes.size >= 24 && String(bytes, 0, 4) == "NPT1") { "Bad magic" }
        val crcStored = ByteBuffer.wrap(bytes, bytes.size - 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        val crc = java.util.zip.CRC32().apply { update(bytes, 0, bytes.size - 4) }.value.toInt()
        require(crc == crcStored) { "CRC mismatch" }
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        bb.position(4)
        require(bb.short.toInt() == 1) { "Unsupported version" }
        val d = bb.short.toInt(); val n = bb.short.toInt(); val k = bb.short.toInt()
        val th = bb.float; val band = bb.float
        val ts = List(n) {
            val frames = bb.short.toInt() and 0xFFFF; bb.short
            Array(frames) { FloatArray(d) { bb.float } }
        }
        return Decoded(ts, th, k, band)
    }
}
