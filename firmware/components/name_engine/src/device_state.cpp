#include "device_state.h"

namespace ne {

void DeviceStateMachine::enter(DeviceState s) {
  state_ = s;
  entered_ms_ = h_.now_ms ? h_.now_ms() : 0;
}

DeviceState DeviceStateMachine::step() {
  const uint32_t elapsed = (h_.now_ms ? h_.now_ms() : 0) - entered_ms_;
  switch (state_) {
    case DeviceState::STANDBY:
      if (h_.wake_word_detected && h_.wake_word_detected()) enter(DeviceState::WAKE_DETECTED);
      break;
    case DeviceState::WAKE_DETECTED:
      if (h_.play_activation_sound) h_.play_activation_sound();
      enter(DeviceState::LISTENING);
      break;
    case DeviceState::LISTENING:
      if (h_.question_captured && h_.question_captured()) {
        if (h_.send_audio_to_phone) h_.send_audio_to_phone();
        enter(DeviceState::PROCESSING);
      }
      break;
    case DeviceState::PROCESSING:  // added: timeout so a lost phone connection cannot wedge the device
      if (h_.response_available && h_.response_available()) enter(DeviceState::SPEAKING);
      else if (elapsed >= processing_timeout_ms_) enter(DeviceState::STANDBY);
      break;
    case DeviceState::SPEAKING:
      if (h_.playback_complete && h_.playback_complete()) enter(DeviceState::FOLLOW_UP);
      break;
    case DeviceState::FOLLOW_UP:
      if (h_.speech_detected && h_.speech_detected()) enter(DeviceState::LISTENING);
      else if (elapsed >= follow_up_ms_) enter(DeviceState::STANDBY);
      break;
  }
  return state_;
}

}  // namespace ne
