# Personalized Name Engine

Offline module that (1) proposes several plausible pronunciations for a user's name and (2) recognises
that name when the user calls the ESP32 device. No LLM, no cloud, no per-call cost.

```
engine-core/   Kotlin (JVM 17, zero dependencies): pronunciation + recognition core, CLI, tests
firmware/      ESP-IDF component (C++17): MFCC, VAD, DTW, template storage, device state machine
android/       Android adapters (reference code, not compiled yet)
tools/         gen_fixtures.sh: synthetic test audio with eSpeak NG
docs/          RESEARCH.md: what was verified about reusable projects and licences
```

## 1. Pronunciation (text → candidates)

`VariantGenerator` = name dictionary → G2P lattice → beam search → optional vowel insertion →
stress variants → diversity-aware selection of up to 5 candidates that differ by at least one
phonetic feature (so you never get the same reading in five voices).

Variation rules covered: short/long vowels, final-ā vs short final a, Hindi schwa deletion,
dental vs retroflex (t/ṭ, d/ḍ, n/ṇ), aspiration (th, dh, ph, bh, ch/chh), ph→f, z→j, v/w, s/ś/ṣ,
South-Indian "th" = t, initial-cluster vowel insertion, syllable stress.

```
$ gradle -q :engine-core:run --args="pronounce Mrinal Shweta"
== Mrinal
  1. /mɾɪˈɳaːl/  [[mrIn.'a:l]]  "mri-NAAL"  [DICTIONARY] From name dictionary
  2. /mɾɪˈnəl/  [[mrIn'Vl]]  "mri-NUL"  [G2P] Dental n
  3. /mɾɪˈɳəl/  [[mrIn.'Vl]]  "mri-NUL"  [G2P] Retroflex ṇ
  4. /ˈmɾiː.nəl/  [[mr'i:nVl]]  "MREE-nul"  [G2P] Long ī, dental n
  5. /mɾɪˈnaːl/  [[mrIn'a:l]]  "mri-NAAL"  [G2P] Dental n, long ā
== Shweta
  1. /ˈʃʋeː.t̪aː/  [[Sv'e:ta:]]  "SHVAY-taa"  [G2P] Dental t, long final ā
  2. /ˈʃʋeː.ʈaː/  [[Sv'e:t.a:]]  "SHVAY-taa"  [G2P] Retroflex ṭ, long final ā
  ...
```

Each candidate carries IPA, an eSpeak NG phoneme string (exact audio preview) and a respelling
(fallback for stock Android TTS). The seed dictionary has 43 names; grow it in
`engine-core/src/main/resources/name_dictionary.tsv`.

## 2. Recognition (sound → wake)

Clip → energy VAD → mel energies → noise spectrum from non-speech frames → spectral subtraction →
log with a 30 dB floor → 12 MFCCs (c0 dropped, liftered) → cepstral mean normalisation → banded
DTW against 5–10 enrolled templates → mean of 3 nearest → threshold. Long segments (name said
inside other speech) are scanned with a sliding window.

Enrollment calibrates the threshold from leave-one-out scores of the clean takes **and** of
noise-augmented copies, against negative clips (similar names, background words).

Storage: 6 takes ≈ 15 KB (`NPT1` binary format, CRC-protected; spec in `TemplateCodec`).

## 3. Firmware

`firmware/components/name_engine` is a 1:1 port. `firmware/host_test/run.sh` builds it with g++ and checks:
- MFCC output identical to Kotlin on the same WAV (max difference 0.0),
- Kotlin-written template file parses on the C++ side and corruption is rejected,
- detection on fixtures with the Kotlin-calibrated threshold,
- state machine transitions (with a processing timeout added so a lost phone link can't wedge the device).

It has not been built with ESP-IDF or run on an ESP32-S3 yet.

## Running

```
sudo apt install espeak-ng        # only for test audio
tools/gen_fixtures.sh             # 115 synthetic WAVs into tests/fixtures/
gradle :engine-core:test          # 16 tests (pronunciation, DSP, codec, end-to-end)
firmware/host_test/run.sh         # C++ parity + detection + state machine
gradle -q :engine-core:run --args="evaluate $PWD/tests/fixtures"
```

## Current results (synthetic eSpeak voices, so optimistic)

| Condition | Same voice as enrolled: missed | Other voices: missed | False accepts |
|---|---|---|---|
| Clean | 0% | 50–67% | 0–2% |
| White noise 20 dB SNR | 0% | 83% | 0–2% |
| White noise 10 dB SNR | 50–75% | 100% | 0% |
| Babble 10 dB SNR | 8–33% | 75–92% | 0% |

What this means:
- **Works for the enrolled speaker in quiet-to-moderate noise.** That is the MFCC+DTW sweet spot.
- **Speaker-dependent by design.** Other people saying the same name are mostly rejected. If family
  members must be able to call the device, that needs the few-shot neural KWS track.
- **10 dB noise is the weak point.** On device, ESP-SR's AFE noise suppression runs before this
  engine; whether that closes the gap must be measured on hardware.
- The only false accept in clean audio was **"Minal"** for the name "Mrinal", a one-sound
  difference. Near-minimal pairs like this are the main false-accept risk; collect them as
  negatives during enrollment (the app can generate them from the pronunciation candidates).
- Synthetic voices are far more consistent than people. Re-run this table with real recordings
  (P4: 100 names, similar words, noise) before trusting any number here.
