// Device state machine from the design doc. Hardware actions are injected as callbacks so the logic
// can be unit-tested on the host and wired to ESP-IDF drivers (I2S, BLE, Wi-Fi) in app code.
#pragma once
#include <cstdint>

namespace ne {

enum class DeviceState { STANDBY, WAKE_DETECTED, LISTENING, PROCESSING, SPEAKING, FOLLOW_UP };

struct DeviceHooks {
  bool (*wake_word_detected)() = nullptr;      // WakeWord::detect_clip on the last VAD segment, or button press
  void (*play_activation_sound)() = nullptr;
  bool (*question_captured)() = nullptr;       // VAD closed a segment after LISTENING started
  void (*send_audio_to_phone)() = nullptr;     // local Wi-Fi
  bool (*response_available)() = nullptr;
  bool (*playback_complete)() = nullptr;
  bool (*speech_detected)() = nullptr;         // VAD only (no wake word needed in follow-up window)
  uint32_t (*now_ms)() = nullptr;
};

class DeviceStateMachine {
 public:
  explicit DeviceStateMachine(DeviceHooks hooks, uint32_t follow_up_ms = 8000, uint32_t processing_timeout_ms = 15000)
      : h_(hooks), follow_up_ms_(follow_up_ms), processing_timeout_ms_(processing_timeout_ms) {}
  DeviceState step();  // call from the audio task once per 10-20 ms block
  DeviceState state() const { return state_; }

 private:
  void enter(DeviceState s);
  DeviceHooks h_;
  DeviceState state_ = DeviceState::STANDBY;
  uint32_t entered_ms_ = 0;
  uint32_t follow_up_ms_, processing_timeout_ms_;
};

}  // namespace ne
