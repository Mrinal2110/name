#!/usr/bin/env bash
# Builds the firmware engine for the host and checks it against the Kotlin reference.
# Prereqs: tools/gen_fixtures.sh has been run; gradle available.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
FX="$ROOT/tests/fixtures"; B="$ROOT/firmware/host_test/build"; mkdir -p "$B"
SRC="$ROOT/firmware/components/name_engine"
g++ -std=c++17 -O2 -Wall -Wextra -I"$SRC/include" "$SRC"/src/*.cpp "$ROOT/firmware/host_test/host_test.cpp" -o "$B/host_test"
cd "$ROOT"
gradle -q :engine-core:run --args="mfcc $FX/mrinal/positive_same/0.wav $B/ref.f32" 2>/dev/null
gradle -q :engine-core:run --args="enroll $B/mrinal.npt $FX/negatives $(ls $FX/mrinal/enroll/*.wav | tr '\n' ' ')" 2>/dev/null
NEG=$(ls $FX/negatives/*.wav | grep -v '_0.wav' | grep -v mrinalini)
"$B/host_test" "$FX/mrinal/positive_same/0.wav" "$B/ref.f32" "$B/mrinal.npt" $FX/mrinal/positive_same/*.wav -- $NEG $FX/ananya/positive_same/*.wav
