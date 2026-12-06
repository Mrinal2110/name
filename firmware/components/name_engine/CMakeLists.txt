# ESP-IDF component. Add `espressif/esp-dsp` to idf_component.yml and define NAME_ENGINE_USE_ESP_DSP
# to swap in the optimised FFT (not yet wired or measured on hardware).
idf_component_register(
    SRCS "src/mfcc.cpp" "src/vad.cpp" "src/dtw.cpp" "src/profile_storage.cpp" "src/wake_word.cpp" "src/device_state.cpp"
    INCLUDE_DIRS "include")
target_compile_options(${COMPONENT_LIB} PRIVATE -O2)
