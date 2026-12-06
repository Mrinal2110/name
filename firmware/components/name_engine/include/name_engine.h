// Personalized name wake-word engine: MFCC + DTW, ported 1:1 from engine-core (Kotlin).
// Plain C++17, no heap allocation in the per-frame DTW loop. Builds on host (g++) and in ESP-IDF.
#pragma once
#include <cstddef>
#include <cstdint>
#include <vector>

namespace ne {

constexpr int kSampleRate = 16000;
constexpr int kFrameLen = 400;      // 25 ms
constexpr int kHopLen = 160;        // 10 ms
constexpr int kFftSize = 512;
constexpr int kNumFilters = 26;
constexpr int kNumCoeffs = 13;
constexpr int kDim = kNumCoeffs - 1;  // c0 dropped
constexpr float kDynamicRangeDb = 30.f;
constexpr int kLifter = 22;

using Features = std::vector<float>;  // row-major [frames][kDim]
inline int num_frames(const Features& f) { return static_cast<int>(f.size()) / kDim; }

// ---------------- MFCC ----------------
class Mfcc {
 public:
  Mfcc();
  int num_frames(size_t num_samples) const;
  // mel energies, row-major [frames][kNumFilters]
  void mel_energies(const float* x, size_t n, std::vector<float>& out) const;
  // cepstra from a slice of mel energies; noise may be null. Output row-major [frames][kDim].
  void cepstra(const float* mel, int frames, const float* noise, Features& out) const;
  static void normalize(Features& f);  // cepstral mean normalisation

 private:
  float window_[kFrameLen];
  std::vector<float> mel_bank_;  // [kNumFilters][kFftSize/2+1]
  float dct_[kNumCoeffs][kNumFilters];
  float lift_[kNumCoeffs];
};

void fft(float* re, float* im, int n);  // in-place radix-2

// ---------------- VAD ----------------
struct Segment { int start; int end; };  // samples, end exclusive

struct VadConfig {
  float margin_db = 6.f;
  float min_speech_db = -55.f;
  int min_speech_frames = 8;
  int hangover_frames = 25;
  int max_segment_frames = 250;
  int pad_frames = 5;
};

std::vector<Segment> vad_segments(const float* x, size_t n, const VadConfig& cfg = {});

// ---------------- DTW ----------------
float dtw_distance(const float* a, int na, const float* b, int nb, float band_ratio, std::vector<float>& scratch);

// ---------------- Templates / profile ----------------
struct TemplateSet {
  std::vector<Features> templates;
  float threshold = 0.f;
  int k = 3;
  float band_ratio = 0.3f;
};

// Parses the "NPT1" blob written by TemplateCodec.kt. Returns false on bad magic / CRC / sizes.
bool parse_templates(const uint8_t* data, size_t len, TemplateSet& out);
uint32_t crc32(const uint8_t* data, size_t len);

// ---------------- Wake word ----------------
struct MatchResult { float score; bool accepted; };

class WakeWord {
 public:
  explicit WakeWord(TemplateSet set) : set_(std::move(set)) { compute_lengths(); }
  float score(const Features& f) const;
  MatchResult match(const Features& f) const;
  // Full clip path (VAD -> noise estimate -> MFCC -> DTW). Mirrors FeaturePipeline + Evaluation.bestScore.
  MatchResult detect_clip(const float* x, size_t n) const;
  const TemplateSet& templates() const { return set_; }

 private:
  void compute_lengths();
  TemplateSet set_;
  Mfcc mfcc_;
  int min_len_ = 0, max_len_ = 0, avg_len_ = 0;
  mutable std::vector<float> scratch_;
};

// Clip -> per-segment normalised features (shared by enrollment-on-device and detection).
std::vector<Features> process_clip(const Mfcc& mfcc, const float* x, size_t n, const VadConfig& cfg = {});

}  // namespace ne
