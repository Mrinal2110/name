package com.nameengine.cli

import com.nameengine.audio.Wav
import com.nameengine.eval.Evaluation
import com.nameengine.pronunciation.NameDictionary
import com.nameengine.pronunciation.VariantGenerator
import com.nameengine.profile.TemplateCodec
import com.nameengine.recognition.Enrollment
import com.nameengine.recognition.MFCCExtractor
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Developer CLI (not shipped in the app):
 *   pronounce <name>...                 list up to 5 candidates with IPA / eSpeak / respelling
 *   evaluate <fixtures-dir>             run the recognition evaluation and print a table
 *   enroll <out.npt> <neg-dir> <wav>... build a template file for the firmware
 *   mfcc <in.wav> <out.f32>             dump raw MFCC (for Kotlin vs C++ parity checks)
 */
fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "pronounce" -> {
            val gen = VariantGenerator(NameDictionary.fromResource())
            for (name in args.drop(1)) {
                println("== $name")
                gen.generate(name).forEachIndexed { i, p ->
                    println("  ${i + 1}. /${p.ipa()}/  ${p.espeakPhonemes()}  \"${p.respelling()}\"  [${p.source}] ${p.describe()}")
                }
            }
        }
        "evaluate" -> print(Evaluation.table(Evaluation(File(args[1])).run()))
        "enroll" -> {
            val enr = Enrollment()
            fun load(f: File) = Wav.read(f).let { Wav.resample(it.samples, it.sampleRate, 16000) }
            val negs = File(args[2]).listFiles { f -> f.extension == "wav" }.orEmpty().sortedBy { it.name }.map { load(it) }
            val res = enr.enroll(args.drop(3).map { load(File(it)) }, negs)
            val cal = res.calibration
            File(args[1]).writeBytes(TemplateCodec.encode(res.templates, cal.threshold))
            println("threshold=${cal.threshold} FRR(loo)=${cal.falseRejectRate} FAR=${cal.falseAcceptRate} (${cal.method})")
        }
        "mfcc" -> {
            val a = Wav.read(File(args[1]))
            val m = MFCCExtractor()
            val f = m.extract(Wav.resample(a.samples, a.sampleRate, 16000))
            val bb = ByteBuffer.allocate(8 + f.size * m.dim * 4).order(ByteOrder.LITTLE_ENDIAN)
            bb.putInt(f.size).putInt(m.dim); f.forEach { r -> r.forEach { bb.putFloat(it) } }
            File(args[2]).writeBytes(bb.array())
            println("${f.size} frames")
        }
        else -> println("usage: pronounce <name>... | evaluate <dir> | enroll <out.npt> <neg-dir> <wav>... | mfcc <in.wav> <out.f32>")
    }
}
