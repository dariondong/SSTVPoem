#!/usr/bin/env bash
# Generate the bundled SSTV demo signal from a PNG test card.
#
# Usage:
#   tools/make_demo_wav.sh [input.png] [output.wav] [mode] [sample_rate] [--stretch]
#
# Defaults: android/app/src/main/assets/test_card.png ->
#           android/app/src/main/assets/demo_robot36.wav, Robot 36, 48 kHz.
# The output is mono 16-bit PCM WAV, ready for the Android demo source
# (2x real-time playback, no microphone) and for a radio's line-in.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
input="${1:-$root/android/app/src/main/assets/test_card.png}"
output="${2:-$root/android/app/src/main/assets/demo_robot36.wav}"
mode="${3:-robot36}"
rate="${4:-48000}"
if (($# > 4)); then
    shift 4
    extra=("$@")
else
    extra=()
fi

exec cargo run --quiet --release \
    --manifest-path "$root/rust/Cargo.toml" \
    --features host-tools --example demo_wav -- \
    "$input" "$output" "$mode" "$rate" "${extra[@]}"
