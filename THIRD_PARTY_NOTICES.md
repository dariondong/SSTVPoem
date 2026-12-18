# Third-party notices

SSTVPoem is released under the GNU General Public License v3.0 or later (see
`LICENSE`). It would not be possible without these open-source projects.

## Rust crates (compiled into the Android native library)

| Crate | Use | License |
|---|---|---|
| [`sstv` 0.1.x](https://github.com/unexcellent/sstv) | VIS detection, streaming SSTV decoder, tone encoder and synthesizer | MIT (copy in `licenses/sstv-MIT.txt`); vendored at `rust/vendor/sstv` with a VIS-boundary patch, see `rust/vendor/sstv/README-SSTVPOEM.md` |
| [`jni`](https://github.com/jni-rs/jni-rs) | JNI bridge | MIT / Apache-2.0 |
| [`rustfft`](https://github.com/ejmahler/RustFFT) | Spectrum analysis for the waterfall | MIT / Apache-2.0 |
| [`serde_json`](https://github.com/serde-rs/json) | Status JSON | MIT / Apache-2.0 |
| [`image`](https://github.com/image-rs/image) | Only the host-side `demo_wav` tool (feature `host-tools`); never compiled into the APK | MIT / Apache-2.0 |

The `sstv` crate's decoder follows the Dayton/N7CXI SSTV mode specification and
is itself tested against off-air ISS recordings. Our end-to-end tests encode
with the same library, then decode through the real receiver engine.

## Android libraries

Jetpack Compose, AndroidX Core, Activity, Lifecycle and Kotlin coroutines are
used under the Apache License 2.0. Their version numbers are pinned in
`android/app/build.gradle.kts` and `rust/Cargo.lock`.

## Typefaces

| Font | Use | License |
|---|---|---|
| Instrument Sans | Human-layer Latin text and numerals | SIL Open Font License 1.1 (`licenses/OFL-InstrumentSans.txt`) |
| Silkscreen | Pixel Latin wordmark, labels, numerals | SIL Open Font License 1.1 (`licenses/OFL-Silkscreen.txt`) |
| Fusion Pixel 12px Proportional SC | Pixel Chinese display, labels, epigraph | SIL Open Font License 1.1 (`licenses/OFL-FusionPixel.txt`) |

The fonts are bundled unmodified except for Instrument Sans, which was
instantiated at static weights 400/500/600/700 from the upstream variable font
so Compose can select weights on every supported Android version.

## Test card and icon

`assets/test_card.png`, `assets/icon.png` and the adaptive-icon foreground are
original works drawn for this project with the bundled fonts. The demo signal
is generated from the test card by the app's own Rust encoder.
