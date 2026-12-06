#include <algorithm>
#include <cmath>

#include "name_engine.h"

#if defined(ESP_PLATFORM) && defined(NAME_ENGINE_USE_ESP_DSP)
#include "dsps_fft2r.h"  // ESP-DSP optimised radix-2 FFT (call dsps_fft2r_init_fc32 once at boot)
#endif

namespace ne {

static double hz_to_mel(double hz) { return 2595.0 * std::log10(1.0 + hz / 700.0); }
static double mel_to_hz(double m) { return 700.0 * (std::pow(10.0, m / 2595.0) - 1.0); }

Mfcc::Mfcc() : mel_bank_(kNumFilters * (kFftSize / 2 + 1), 0.f) {
  for (int i = 0; i < kFrameLen; ++i) window_[i] = static_cast<float>(0.54 - 0.46 * std::cos(2 * M_PI * i / (kFrameLen - 1)));
  const int bins = kFftSize / 2 + 1;
  const double lo = hz_to_mel(20.0), hi = hz_to_mel(7600.0);
  double pts[kNumFilters + 2];
  for (int i = 0; i < kNumFilters + 2; ++i) pts[i] = mel_to_hz(lo + (hi - lo) * i / (kNumFilters + 1)) * kFftSize / kSampleRate;
  for (int m = 0; m < kNumFilters; ++m) {
    const double l = pts[m], c = pts[m + 1], r = pts[m + 2];
    for (int b = 0; b < bins; ++b) {
      const double x = b;
      float w = 0.f;
      if (x > l && x < r) w = static_cast<float>(x <= c ? (x - l) / (c - l) : (r - x) / (r - c));
      mel_bank_[m * bins + b] = w;
    }
  }
  for (int k = 0; k < kNumCoeffs; ++k) {
    const double scale = k == 0 ? std::sqrt(1.0 / kNumFilters) : std::sqrt(2.0 / kNumFilters);
    for (int n = 0; n < kNumFilters; ++n) dct_[k][n] = static_cast<float>(scale * std::cos(M_PI * k * (n + 0.5) / kNumFilters));
    lift_[k] = kLifter <= 0 ? 1.f : static_cast<float>(1 + kLifter / 2.0 * std::sin(M_PI * k / kLifter));
  }
}

int Mfcc::num_frames(size_t n) const { return n < static_cast<size_t>(kFrameLen) ? 0 : 1 + static_cast<int>((n - kFrameLen) / kHopLen); }

void fft(float* re, float* im, int n) {
  for (int i = 1, j = 0; i < n; ++i) {
    int bit = n >> 1;
    for (; j & bit; bit >>= 1) j ^= bit;
    j ^= bit;
    if (i < j) { std::swap(re[i], re[j]); std::swap(im[i], im[j]); }
  }
  for (int len = 2; len <= n; len <<= 1) {
    const double ang = -2 * M_PI / len;
    const float wr = static_cast<float>(std::cos(ang)), wi = static_cast<float>(std::sin(ang));
    for (int i = 0; i < n; i += len) {
      float cr = 1.f, ci = 0.f;
      for (int k = 0; k < len / 2; ++k) {
        const int a = i + k, b = i + k + len / 2;
        const float vr = re[b] * cr - im[b] * ci, vi = re[b] * ci + im[b] * cr;
        const float ur = re[a], ui = im[a];
        re[a] = ur + vr; im[a] = ui + vi;
        re[b] = ur - vr; im[b] = ui - vi;
        const float ncr = cr * wr - ci * wi;
        ci = cr * wi + ci * wr; cr = ncr;
      }
    }
  }
}

void Mfcc::mel_energies(const float* x, size_t n, std::vector<float>& out) const {
  const int frames = num_frames(n), bins = kFftSize / 2 + 1;
  out.assign(static_cast<size_t>(frames) * kNumFilters, 0.f);
  float re[kFftSize], im[kFftSize], power[kFftSize / 2 + 1];
  for (int f = 0; f < frames; ++f) {
    const int start = f * kHopLen;
    std::fill(re, re + kFftSize, 0.f);
    std::fill(im, im + kFftSize, 0.f);
    for (int i = 0; i < kFrameLen; ++i) {
      const float prev = (start + i > 0) ? x[start + i - 1] : 0.f;
      re[i] = (x[start + i] - 0.97f * prev) * window_[i];
    }
    fft(re, im, kFftSize);
    for (int b = 0; b < bins; ++b) power[b] = (re[b] * re[b] + im[b] * im[b]) / kFftSize;
    for (int m = 0; m < kNumFilters; ++m) {
      const float* w = &mel_bank_[m * bins];
      float e = 0.f;
      for (int b = 0; b < bins; ++b) if (w[b] != 0.f) e += w[b] * power[b];
      out[f * kNumFilters + m] = e;
    }
  }
}

void Mfcc::cepstra(const float* mel, int frames, const float* noise, Features& out) const {
  std::vector<float> clean(mel, mel + static_cast<size_t>(frames) * kNumFilters);
  if (noise) for (int t = 0; t < frames; ++t) for (int m = 0; m < kNumFilters; ++m) {
    float& e = clean[t * kNumFilters + m];
    e = std::max(e - noise[m], 0.05f * e);
  }
  float floor_v = 1e-10f;
  if (frames > 0) {
    float peak = 0.f;
    for (int t = 0; t < frames; ++t) {
      double s = 0; for (int m = 0; m < kNumFilters; ++m) s += clean[t * kNumFilters + m];
      peak = std::max(peak, static_cast<float>(s / kNumFilters));
    }
    floor_v = std::max(floor_v, peak * std::pow(10.f, -kDynamicRangeDb / 10.f));
  }
  out.assign(static_cast<size_t>(frames) * kDim, 0.f);
  float log_mel[kNumFilters];
  for (int t = 0; t < frames; ++t) {
    for (int m = 0; m < kNumFilters; ++m) log_mel[m] = std::log(clean[t * kNumFilters + m] + floor_v);
    for (int kk = 0; kk < kDim; ++kk) {
      const int k = kk + 1;
      float acc = 0.f;
      for (int m = 0; m < kNumFilters; ++m) acc += dct_[k][m] * log_mel[m];
      out[t * kDim + kk] = acc * lift_[k];
    }
  }
}

void Mfcc::normalize(Features& f) {
  const int n = ne::num_frames(f);
  if (n == 0) return;
  float mean[kDim] = {0};
  for (int t = 0; t < n; ++t) for (int i = 0; i < kDim; ++i) mean[i] += f[t * kDim + i];
  for (int i = 0; i < kDim; ++i) mean[i] /= n;
  for (int t = 0; t < n; ++t) for (int i = 0; i < kDim; ++i) f[t * kDim + i] -= mean[i];
}

}  // namespace ne
