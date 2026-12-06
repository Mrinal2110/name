#include <cstring>

#include "name_engine.h"

namespace ne {

uint32_t crc32(const uint8_t* d, size_t n) {  // IEEE 802.3, same as java.util.zip.CRC32
  uint32_t c = 0xFFFFFFFFu;
  for (size_t i = 0; i < n; ++i) {
    c ^= d[i];
    for (int k = 0; k < 8; ++k) c = (c >> 1) ^ (0xEDB88320u & (0u - (c & 1u)));
  }
  return ~c;
}

template <typename T>
static bool rd(const uint8_t* d, size_t len, size_t& pos, T& v) {  // little-endian (ESP32 and x86 are LE)
  if (pos + sizeof(T) > len) return false;
  std::memcpy(&v, d + pos, sizeof(T));
  pos += sizeof(T);
  return true;
}

bool parse_templates(const uint8_t* d, size_t len, TemplateSet& out) {
  if (len < 24 || std::memcmp(d, "NPT1", 4) != 0) return false;
  uint32_t stored;
  std::memcpy(&stored, d + len - 4, 4);
  if (crc32(d, len - 4) != stored) return false;
  size_t pos = 4;
  const size_t body = len - 4;
  uint16_t version, dim, count, k;
  float th, band;
  if (!rd(d, body, pos, version) || version != 1) return false;
  if (!rd(d, body, pos, dim) || dim != kDim) return false;
  if (!rd(d, body, pos, count) || !rd(d, body, pos, k) || !rd(d, body, pos, th) || !rd(d, body, pos, band)) return false;
  out.templates.clear();
  out.threshold = th; out.k = k; out.band_ratio = band;
  for (int t = 0; t < count; ++t) {
    uint16_t frames, reserved;
    if (!rd(d, body, pos, frames) || !rd(d, body, pos, reserved)) return false;
    const size_t bytes = static_cast<size_t>(frames) * dim * sizeof(float);
    if (pos + bytes > body) return false;
    Features f(static_cast<size_t>(frames) * dim);
    std::memcpy(f.data(), d + pos, bytes);
    pos += bytes;
    out.templates.push_back(std::move(f));
  }
  return pos == body;
}

// On ESP32 the blob arrives over BLE and is stored as-is, e.g. in a dedicated SPIFFS/LittleFS file
// or an NVS blob ("name_engine", "templates"); load it with the IDF API and call parse_templates().

}  // namespace ne
