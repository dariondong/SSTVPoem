# tools

Host-side helpers for the SITV Poem repo. Nothing here is part of the Android
build.

## `make_demo_wav.sh` — test card → SSTV audio

Generates the bundled demo signal (`android/app/src/main/assets/demo_robot36.wav`)
from a PNG test card, using the same Rust encoder that the app plays and
exports.

```sh
# Defaults: test_card.png → demo_robot36.wav, Robot 36, 48 kHz
tools/make_demo_wav.sh

# Explicit paths / mode / rate
tools/make_demo_wav.sh assets/test_card.png assets/demo_robot36.wav robot36 48000

# Another mode, e.g. the high-resolution PD-120
tools/make_demo_wav.sh assets/test_card.png /tmp/demo_pd120.wav pd120 48000
```

`mode` is a transmit mode id `1..=18` or a name like `robot36`, `pd120`,
`martinm1`; `sample_rate` is 8000–192000. By default the image is fitted to
the mode's dimensions with black bars (aspect ratio preserved); pass
`--stretch` to resize to the mode's aspect instead.

Output is **mono 16-bit PCM RIFF/WAVE**, 48 kHz by default. Robot 36 at 48 kHz
is 37.71 s (1,810,080 samples: 1.71 s VIS/calibration header + 36 s image).
The Android demo player reads the WAV at 2× real time and feeds 20 ms chunks
into the same receiver path as the microphone.

The tool is a Cargo example (`rust/examples/demo_wav.rs`) behind the optional
`host-tools` feature, so the Android `cdylib` build never compiles the PNG
decoder:

```sh
cargo run --release --manifest-path rust/Cargo.toml --features host-tools \
    --example demo_wav -- assets/test_card.png assets/demo_robot36.wav robot36 48000
```

There is no UI/Android dependency here: any PNG works, any transmit mode
works.

## Tests / CI

From `rust/`:

```sh
cargo fmt --check
cargo clippy --all-targets -- -D warnings
cargo test --release
```

`cargo test --release` does not need the `host-tools` feature or any Android
asset; it encodes test images with the library and decodes them through the
real receiver (Robot 36 and PD-120 in Auto, manual mode, mode changes,
signal-loss/incomplete, telemetry, encoder edge cases).
