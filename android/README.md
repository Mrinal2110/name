# Android integration (not compiled in this repo yet)

`engine-core` is plain Kotlin/JVM (JVM 17 bytecode, no dependencies), so an Android app module can
depend on it directly: `implementation(project(":engine-core"))`. The files here are thin adapters
around Android APIs. They are reference code and have **not** been compiled or run on a device.

| File | Wraps | Notes |
|---|---|---|
| `AudioPreview.kt` | `android.speech.tts.TextToSpeech` | Speaks `Pronunciation.respelling()`; stock engines ignore phonemes, so close candidates can sound alike. |
| `AudioRecorder.kt` | `android.media.AudioRecord` | 16 kHz mono PCM16 enrollment takes -> `FloatArray` for `Enrollment.enroll`. |

## Phoneme-exact previews

`Pronunciation.espeakPhonemes()` returns eSpeak NG input such as `[[mrIn.'a:l]]`, which plays the
exact candidate (dental vs retroflex, vowel length, stress). eSpeak NG is **GPL-3.0**; linking it
into this Apache-2.0 / commercial app would impose GPL terms. Options, in order of preference:

1. Ask the user to install the separate eSpeak NG TTS app (F-Droid) and call it through the
   standard `TextToSpeech` API with `engine = "com.reecedunn.espeak"`. No linking, so no GPL
   obligation for our app. Whether that engine honours `[[...]]` input through the Android TTS API
   still needs a device test.
2. Pre-render previews on the phone with an Apache/MIT-licensed model (e.g. a Sherpa-ONNX VITS
   model whose front end does not depend on eSpeak NG). Needs a Hindi/Indian-English voice search.
3. Ship eSpeak NG and release the app under GPL-3.0 (probably not acceptable).

## Next adapters to write
- `ESP32Connector.kt`: BLE GATT write of `NameProfile.toJson()` + `TemplateCodec.encode(...)` in MTU-sized chunks.
- `KeywordSpotter.kt`: Sherpa-ONNX KWS comparison path (pretrained KWS models are English/Chinese only today).
