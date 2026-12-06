#include <algorithm>
#include <cmath>

#include "name_engine.h"

namespace ne {

// Mirrors EnergyVad.kt (10 ms frames, adaptive noise floor, hangover).
std::vector<Segment> vad_segments(const float* x, size_t n_samples, const VadConfig& c) {
  constexpr int fl = kHopLen;  // 10 ms
  const int n = static_cast<int>(n_samples / fl);
  std::vector<Segment> out;
  if (n == 0) return out;
  std::vector<float> db(n);
  for (int f = 0; f < n; ++f) {
    double e = 0;
    for (int i = f * fl; i < (f + 1) * fl; ++i) e += static_cast<double>(x[i]) * x[i];
    db[f] = static_cast<float>(10 * std::log10(std::max(e / fl, 1e-12)));
  }
  const int init = std::min(n, 100);
  std::vector<float> first(db.begin(), db.begin() + init);
  std::sort(first.begin(), first.end());
  float noise = first[init / 10];
  bool in_speech = false;
  int run = 0, silence = 0, seg_start = 0;
  for (int f = 0; f < n; ++f) {
    const bool speechy = db[f] > noise + c.margin_db && db[f] > c.min_speech_db;
    if (!speechy) noise = 0.97f * noise + 0.03f * db[f];
    if (!in_speech) {
      run = speechy ? run + 1 : 0;
      if (run >= c.min_speech_frames) { in_speech = true; seg_start = f - run + 1; silence = 0; }
    } else {
      silence = speechy ? 0 : silence + 1;
      const int len = f - seg_start + 1;
      if (silence >= c.hangover_frames || len >= c.max_segment_frames || f == n - 1) {
        const int end_f = silence >= c.hangover_frames ? f - silence + 1 : f + 1;
        out.push_back({std::max(0, seg_start - c.pad_frames) * fl, std::min(n, end_f + c.pad_frames) * fl});
        in_speech = false; run = 0;
      }
    }
  }
  return out;
}

}  // namespace ne
