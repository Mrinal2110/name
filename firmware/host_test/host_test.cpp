// Host-side test for the firmware engine (g++). Checks:
//  1. C++ MFCC matches the Kotlin reference dump for the same WAV (parity).
//  2. NPT1 template blob from Kotlin parses, and the CRC rejects corruption.
//  3. End-to-end detection on fixture WAVs with the Kotlin-calibrated threshold.
//  4. Device state machine transitions.
#include <cmath>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <iterator>
#include <string>
#include <vector>

#include "device_state.h"
#include "name_engine.h"

static int failures = 0;
#define CHECK(c, ...) do { if (!(c)) { ++failures; std::printf("FAIL %s:%d: ", __FILE__, __LINE__); std::printf(__VA_ARGS__); std::printf("\n"); } } while (0)

static std::vector<uint8_t> read_file(const std::string& p) {
  std::ifstream f(p, std::ios::binary);
  return {std::istreambuf_iterator<char>(f), {}};
}

// 16-bit mono WAV; resampled linearly to 16 kHz exactly like Wav.resample in Kotlin.
static std::vector<float> read_wav16k(const std::string& p) {
  auto b = read_file(p);
  if (b.size() < 44) return {};
  size_t pos = 12; int rate = 16000, ch = 1;
  std::vector<float> x;
  while (pos + 8 <= b.size()) {
    uint32_t sz; std::memcpy(&sz, &b[pos + 4], 4);
    if (!std::memcmp(&b[pos], "fmt ", 4)) { uint16_t c; std::memcpy(&c, &b[pos + 10], 2); ch = c; std::memcpy(&rate, &b[pos + 12], 4); }
    if (!std::memcmp(&b[pos], "data", 4)) {
      if (sz == 0 || pos + 8 + sz > b.size()) sz = static_cast<uint32_t>(b.size() - pos - 8);
      const size_t frames = sz / (2 * ch);
      x.resize(frames);
      for (size_t i = 0; i < frames; ++i) {
        float acc = 0; for (int c = 0; c < ch; ++c) { int16_t s; std::memcpy(&s, &b[pos + 8 + (i * ch + c) * 2], 2); acc += s / 32768.f; }
        x[i] = acc / ch;
      }
      break;
    }
    pos += 8 + sz + (sz & 1);
  }
  if (rate == 16000) return x;
  const size_t n = static_cast<size_t>(static_cast<long long>(x.size()) * 16000 / rate);
  const double ratio = static_cast<double>(rate) / 16000;
  std::vector<float> y(n);
  for (size_t i = 0; i < n; ++i) {
    const double t = i * ratio; const size_t k = static_cast<size_t>(t); const float f = static_cast<float>(t - k);
    const float a = x[std::min(k, x.size() - 1)], c = x[std::min(k + 1, x.size() - 1)];
    y[i] = a + (c - a) * f;
  }
  return y;
}

static uint32_t fake_now = 0;
static bool wake = false, captured = false, resp = false, done = false, speech = false;

int main(int argc, char** argv) {
  if (argc < 4) { std::printf("usage: host_test <wav> <kotlin_mfcc.f32> <templates.npt> [pos.wav...] -- [neg.wav...]\n"); return 2; }
  // 1. MFCC parity
  auto x = read_wav16k(argv[1]);
  ne::Mfcc mfcc;
  std::vector<float> mel; mfcc.mel_energies(x.data(), x.size(), mel);
  ne::Features f; mfcc.cepstra(mel.data(), static_cast<int>(mel.size() / ne::kNumFilters), nullptr, f);
  auto ref = read_file(argv[2]);
  int32_t rf, rd; std::memcpy(&rf, ref.data(), 4); std::memcpy(&rd, ref.data() + 4, 4);
  CHECK(rd == ne::kDim && rf == ne::num_frames(f), "shape kotlin %dx%d vs c++ %dx%d", rf, rd, ne::num_frames(f), ne::kDim);
  double max_abs = 0;
  if (rd == ne::kDim && rf == ne::num_frames(f))
    for (size_t i = 0; i < f.size(); ++i) { float r; std::memcpy(&r, ref.data() + 8 + i * 4, 4); max_abs = std::max(max_abs, (double)std::fabs(r - f[i])); }
  std::printf("MFCC parity: %d frames, max |kotlin - c++| = %.2e\n", rf, max_abs);
  CHECK(max_abs < 1e-3, "MFCC mismatch %.3e", max_abs);

  // 2. template blob
  auto blob = read_file(argv[3]);
  ne::TemplateSet set;
  CHECK(ne::parse_templates(blob.data(), blob.size(), set), "parse_templates failed");
  std::printf("Templates: %zu, threshold %.3f, k %d, %zu bytes (%.1f KB)\n", set.templates.size(), set.threshold, set.k, blob.size(), blob.size() / 1024.0);
  auto bad = blob; bad[bad.size() / 2] ^= 0x40;
  ne::TemplateSet tmp;
  CHECK(!ne::parse_templates(bad.data(), bad.size(), tmp), "corrupted blob accepted");

  // 3. detection
  ne::WakeWord ww(set);
  bool negatives = false; int pos_ok = 0, pos_n = 0, neg_fa = 0, neg_n = 0;
  for (int i = 4; i < argc; ++i) {
    if (!std::strcmp(argv[i], "--")) { negatives = true; continue; }
    auto clip = read_wav16k(argv[i]);
    std::vector<float> padded(clip.size() + 12800, 0.f);
    std::copy(clip.begin(), clip.end(), padded.begin() + 6400);
    auto r = ww.detect_clip(padded.data(), padded.size());
    if (negatives) { ++neg_n; neg_fa += r.accepted; } else { ++pos_n; pos_ok += r.accepted; }
  }
  if (pos_n + neg_n) std::printf("Detection (clean): %d/%d positives accepted, %d/%d negatives accepted\n", pos_ok, pos_n, neg_fa, neg_n);
  CHECK(pos_n == 0 || pos_ok >= pos_n * 9 / 10, "too many misses");
  CHECK(neg_n == 0 || neg_fa * 20 <= neg_n, "too many false accepts");

  // 4. state machine
  ne::DeviceHooks h;
  h.now_ms = [] { return fake_now; };
  h.wake_word_detected = [] { return wake; };
  h.question_captured = [] { return captured; };
  h.response_available = [] { return resp; };
  h.playback_complete = [] { return done; };
  h.speech_detected = [] { return speech; };
  ne::DeviceStateMachine sm(h, 8000, 15000);
  CHECK(sm.step() == ne::DeviceState::STANDBY, "idle");
  wake = true; sm.step(); CHECK(sm.step() == ne::DeviceState::LISTENING, "wake -> listening");
  captured = true; CHECK(sm.step() == ne::DeviceState::PROCESSING, "captured -> processing");
  fake_now += 16000; CHECK(sm.step() == ne::DeviceState::STANDBY, "processing timeout -> standby");
  sm.step(); sm.step(); sm.step(); resp = true; done = true;
  CHECK(sm.step() == ne::DeviceState::SPEAKING, "-> speaking");
  CHECK(sm.step() == ne::DeviceState::FOLLOW_UP, "-> follow up");
  fake_now += 9000; CHECK(sm.step() == ne::DeviceState::STANDBY, "follow-up expiry");

  std::printf(failures ? "\n%d FAILURE(S)\n" : "\nALL HOST TESTS PASSED\n", failures);
  return failures ? 1 : 0;
}
