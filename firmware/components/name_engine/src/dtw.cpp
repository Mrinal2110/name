#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <limits>

#include "name_engine.h"

namespace ne {

static inline float frame_dist(const float* a, const float* b) {
  float s = 0.f;
  for (int i = 0; i < kDim; ++i) { const float d = a[i] - b[i]; s += d * d; }
  return std::sqrt(s);
}

// Sakoe-Chiba banded DTW, two rolling rows held in `scratch` (2 * (nb + 1) floats).
float dtw_distance(const float* a, int n, const float* b, int m, float band_ratio, std::vector<float>& scratch) {
  if (n == 0 || m == 0) return std::numeric_limits<float>::infinity();
  const int band = std::max(std::abs(n - m), static_cast<int>(band_ratio * std::max(n, m))) + 1;
  const float inf = std::numeric_limits<float>::infinity();
  scratch.assign(2 * (m + 1), inf);
  float* prev = scratch.data();
  float* cur = prev + (m + 1);
  prev[0] = 0.f;
  for (int i = 1; i <= n; ++i) {
    std::fill(cur, cur + m + 1, inf);
    const int centre = static_cast<int>(static_cast<long long>(i) * m / n);
    const int lo = std::max(1, centre - band), hi = std::min(m, centre + band);
    for (int j = lo; j <= hi; ++j) {
      const float cost = frame_dist(a + (i - 1) * kDim, b + (j - 1) * kDim);
      cur[j] = cost + std::min({prev[j], cur[j - 1], prev[j - 1]});
    }
    std::swap(prev, cur);
  }
  return prev[m] / static_cast<float>(n + m);
}

}  // namespace ne
