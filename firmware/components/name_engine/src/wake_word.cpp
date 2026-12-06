#include <algorithm>
#include <limits>
#include <numeric>

#include "name_engine.h"

namespace ne {

void WakeWord::compute_lengths() {
  if (set_.templates.empty()) return;
  min_len_ = max_len_ = num_frames(set_.templates[0]);
  long sum = 0;
  for (auto& t : set_.templates) {
    const int l = num_frames(t);
    min_len_ = std::min(min_len_, l); max_len_ = std::max(max_len_, l); sum += l;
  }
  avg_len_ = static_cast<int>(static_cast<double>(sum) / set_.templates.size());
}

float WakeWord::score(const Features& f) const {
  std::vector<float> d;
  d.reserve(set_.templates.size());
  for (auto& t : set_.templates)
    d.push_back(dtw_distance(t.data(), num_frames(t), f.data(), num_frames(f), set_.band_ratio, scratch_));
  std::sort(d.begin(), d.end());
  const size_t k = std::min<size_t>(set_.k, d.size());
  double s = 0; for (size_t i = 0; i < k; ++i) s += d[i];
  return static_cast<float>(s / k);
}

MatchResult WakeWord::match(const Features& f) const {
  const float inf = std::numeric_limits<float>::infinity();
  const int n = num_frames(f);
  if (set_.templates.empty() || n == 0 || n < min_len_ * 0.6f) return {inf, false};
  if (n > max_len_ * 1.6f) {  // name embedded in longer speech: slide a window
    float best = inf;
    for (int s = 0; s + avg_len_ <= n; s += 5) {
      Features w(f.begin() + s * kDim, f.begin() + (s + avg_len_) * kDim);
      Mfcc::normalize(w);
      best = std::min(best, score(w));
    }
    return {best, best <= set_.threshold};
  }
  const float s = score(f);
  return {s, s <= set_.threshold};
}

std::vector<Features> process_clip(const Mfcc& mfcc, const float* x, size_t n, const VadConfig& cfg) {
  std::vector<Features> out;
  const auto segs = vad_segments(x, n, cfg);
  if (segs.empty()) return out;
  std::vector<float> mel;
  mfcc.mel_energies(x, n, mel);
  const int frames = static_cast<int>(mel.size() / kNumFilters);
  std::vector<bool> speech(frames, false);
  for (auto& s : segs)
    for (int f = std::min(s.start / kHopLen, frames); f < std::min(s.end / kHopLen, frames); ++f) speech[f] = true;
  float noise[kNumFilters] = {0};
  int count = 0;
  for (int f = 0; f < frames; ++f) if (!speech[f]) { ++count; for (int m = 0; m < kNumFilters; ++m) noise[m] += mel[f * kNumFilters + m]; }
  const bool use_noise = count >= 10;
  if (use_noise) for (float& v : noise) v /= count;
  for (auto& s : segs) {
    const int a = s.start / kHopLen;
    const int b = std::min((s.end - kFrameLen) / kHopLen + 1, frames);
    if (b - a < 5) continue;
    Features f;
    mfcc.cepstra(&mel[a * kNumFilters], b - a, use_noise ? noise : nullptr, f);
    Mfcc::normalize(f);
    out.push_back(std::move(f));
  }
  return out;
}

MatchResult WakeWord::detect_clip(const float* x, size_t n) const {
  MatchResult best{std::numeric_limits<float>::infinity(), false};
  for (auto& f : process_clip(mfcc_, x, n)) {
    const MatchResult r = match(f);
    if (r.score < best.score) best = r;
  }
  return best;
}

}  // namespace ne
