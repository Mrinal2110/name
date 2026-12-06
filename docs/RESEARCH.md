# Research notes: what we can reuse (checked December 2026)

Each claim from the original plan was checked against current sources. Short version: the plan
holds, with four corrections that change design choices.

## Corrections to the original plan

| Plan said | What the sources say | Consequence |
|---|---|---|
| Study Say My Name's ~25k name/IPA pairs for Indian names | The dataset (~31k rows, ~25k names, CC BY-SA 4.0) covers Arabic, German, Spanish, French, Italian, Polish, Turkish and Vietnamese pronunciations. **No Indian languages.** | Not useful as Indian-name data. We built a rule lattice + seed dictionary instead. Its CC BY-SA licence would also be share-alike for any derived dictionary. |
| eSpeak NG for prototype G2P/TTS | eSpeak NG is **GPL-3.0**, latest release 1.52 (Dec 2024). Supports Hindi, Marathi, Bengali, Tamil, Telugu, Kannada, Malayalam, Gujarati, Punjabi, etc., and accepts raw phoneme input `[[...]]`. | Great for development and tests (we use it as a separate program to make test audio). **Do not link it into the app** (repo is Apache-2.0). See `android/README.md` for options. |
| Sherpa-ONNX open-vocabulary KWS as primary Android path | Confirmed: keywords are given as token sequences in a keywords file, with per-keyword boosting score and trigger threshold, no retraining. But the published KWS models are **English (GigaSpeech) and Chinese / Chinese+English** only. | Indian names must be spelt as English BPE tokens, so accuracy on names like "Mrinal" is unknown. Treat it as a comparison track (P2), not the default. |
| ESP-SR WakeNet as wake-word base | Custom WakeNet words are an **Espressif paid service** (TTS-only or recorded corpus, ~2–3 weeks, 20,000+ utterances from 500+ speakers for the recorded route). Not end-user enrollment. | Use ESP-SR only for its AFE (noise suppression, AEC, VAD). Our own MFCC+DTW (or a few-shot model later) does the personalised name. |

## Confirmed / useful
- Piper has Hindi (`hi_IN`) voices, and Sherpa-ONNX can run Piper/VITS models offline on Android.
  Piper's text front end uses eSpeak NG phonemisation, so the GPL question applies there too.
- Few-shot / personalised keyword spotting on microcontrollers is an active research area
  (e.g. EdgeSpot 2026, self-learning personalised KWS on ultra-low-power sensors 2024). These are
  the route to "other people in the family can call the device too", which DTW cannot do.

## Sources
- Sherpa-ONNX keyword spotting docs: https://k2-fsa.github.io/sherpa/onnx/kws/index.html
- Sherpa-ONNX VITS TTS models: https://k2-fsa.github.io/sherpa/onnx/tts/pretrained_models/vits.html
- ESP-SR wake word customisation: https://docs.espressif.com/projects/esp-sr/en/latest/esp32/wake_word_engine/ESP_Wake_Words_Customization.html
- ESP-SR command words (MultiNet): https://docs.espressif.com/projects/esp-sr/en/latest/esp32s3/speech_command_recognition/README.html
- Say My Name dataset card: https://huggingface.co/datasets/saraelhark/say-my-name
- eSpeak NG (licence, languages, release): https://en.wikipedia.org/wiki/ESpeak
- eSpeak NG Android app on F-Droid: https://f-droid.org/en/packages/com.reecedunn.espeak/
- Piper Hindi voices: https://huggingface.co/rhasspy/piper-voices/tree/main
- EdgeSpot few-shot KWS: https://arxiv.org/html/2601.16316
- Personalised KWS on ultra-low-power sensors: https://arxiv.org/html/2408.12481v2
