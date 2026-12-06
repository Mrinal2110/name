#!/usr/bin/env bash
# Generates synthetic test audio with eSpeak NG (installed as a separate program, never linked).
# Synthetic speech is far easier than real speakers: treat results as a pipeline sanity check,
# not as an accuracy estimate. Replace with real recordings for P4 testing.
set -euo pipefail
OUT="${1:-$(dirname "$0")/../tests/fixtures}"
command -v espeak-ng >/dev/null || { echo "espeak-ng not installed (apt install espeak-ng)"; exit 1; }
rm -rf "$OUT"; mkdir -p "$OUT"

say() { # out voice speed pitch text
  espeak-ng -v "$2" -s "$3" -p "$4" -w "$1" "$5"
}

# target name -> eSpeak phonemes
declare -A TARGET=( [mrinal]="[[mrIn.'a:l]]" [ananya]="[[Vn'Vnja:]]" )
ENROLL_VOICES=(hi+m3 hi+m3 hi+m3 hi+m3 hi+m3 hi+m3)
ENROLL_SPEEDS=(150 160 170 140 155 165)
ENROLL_PITCH=(45 50 55 50 40 60)
# positive_same: the enrolled "speaker" (voice variant m3) calling at other speeds / pitches
SAME_SPEEDS=(135 185 150 170 140 180 160 145 175 158 152 168)
SAME_PITCH=(50 50 44 56 47 53 50 42 58 46 54 50)
# positive_other: other eSpeak voice variants, a stand-in for family members / other callers
OTHER_VOICES=(hi+m1 hi+m1 hi+m2 hi+m2 hi+m4 hi+m4 hi+f2 hi+f2 hi+f3 hi+f3 hi+m7 hi+m7)
OTHER_SPEEDS=(150 170 140 180 160 150 155 165 150 170 145 175)

for t in "${!TARGET[@]}"; do
  mkdir -p "$OUT/$t/enroll" "$OUT/$t/positive_same" "$OUT/$t/positive_other"
  for i in "${!ENROLL_VOICES[@]}"; do
    say "$OUT/$t/enroll/$i.wav" "${ENROLL_VOICES[$i]}" "${ENROLL_SPEEDS[$i]}" "${ENROLL_PITCH[$i]}" "${TARGET[$t]}"
  done
  for i in "${!SAME_SPEEDS[@]}"; do
    say "$OUT/$t/positive_same/$i.wav" hi+m3 "${SAME_SPEEDS[$i]}" "${SAME_PITCH[$i]}" "${TARGET[$t]}"
  done
  for i in "${!OTHER_VOICES[@]}"; do
    say "$OUT/$t/positive_other/$i.wav" "${OTHER_VOICES[$i]}" "${OTHER_SPEEDS[$i]}" 50 "${TARGET[$t]}"
  done
done

# negatives: similar-sounding names first, then unrelated words / phrases
mkdir -p "$OUT/negatives"
NEG=(
  "minal:[[mi:n'a:l]]" "kunal:[[kUn'a:l]]" "nirmal:[[nIrm'Vl]]" "kamal:[[kVm'Vl]]" "vimal:[[vIm'Vl]]"
  "mrinalini:[[mrIn.'a:lIni:]]" "manali:[[mVn'a:li:]]" "anaya:[[Vn'a:ja:]]" "anand:[[Vn'Vnd]]" "anuja:[[Vn'u:ja:]]"
  "priya:[[prI'ja:]]" "rohan:[[r'o:hVn]]" "namaste:[[nVm'Vste:]]" "kyahaal:[[kja: h'a:l hE:]]" "chalo:[[c@l'o:]]"
)
NV=(hi+m3 hi+m1 hi+m2)
for e in "${NEG[@]}"; do
  n="${e%%:*}"; p="${e#*:}"
  for j in 0 1 2; do say "$OUT/negatives/${n}_$j.wav" "${NV[$j]}" $((145 + 15*j)) 50 "$p"; done
done
for w in "normal" "hello" "minute" "animal" "channel"; do
  for j in 0 1; do say "$OUT/negatives/en_${w}_$j.wav" "en-us" $((150 + 20*j)) 50 "$w"; done
done
echo "Fixtures in $OUT: $(find "$OUT" -name '*.wav' | wc -l) files"
