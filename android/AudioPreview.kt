package com.nameengine.android

import android.content.Context
import android.speech.tts.TextToSpeech
import com.nameengine.pronunciation.Pronunciation
import java.util.Locale

/** Reference adapter, not compiled here. Plays candidate previews with an installed offline TTS voice. */
class AudioPreview(context: Context, private val onReady: (Boolean) -> Unit = {}) {
    private var ready = false
    private val tts: TextToSpeech = TextToSpeech(context) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (ready) {
            // Prefer an Indian-English voice that works without network.
            val voice = tts.voices?.firstOrNull { it.locale == Locale("en", "IN") && !it.isNetworkConnectionRequired }
                ?: tts.voices?.firstOrNull { it.locale.language == "hi" && !it.isNetworkConnectionRequired }
            if (voice != null) tts.voice = voice
            tts.setSpeechRate(0.9f)
        }
        onReady(ready)
    }

    fun play(candidate: Pronunciation, id: Int) {
        if (!ready) return
        // Stock engines read text, not phonemes; the respelling ("mri-NAAL") is the best portable input.
        tts.speak(candidate.respelling().replace("-", " "), TextToSpeech.QUEUE_FLUSH, null, "pron-$id")
    }

    fun release() = tts.shutdown()
}
