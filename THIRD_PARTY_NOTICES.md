# Third-party notices

SITV Poem is released under the GNU General Public License v3.0 or later (see
`LICENSE`). It would not be possible without these open-source projects.

## Rust crates (compiled into the Android native library)

| Crate | Use | License |
|---|---|---|
| [`sstv` 0.1.x](https://github.com/unexcellent/sstv) | VIS detection, streaming SSTV decoder, tone encoder and synthesizer | MIT (copy in `licenses/sstv-MIT.txt`); vendored at `rust/vendor/sstv` with a VIS-boundary patch, see `rust/vendor/sstv/README-SSTVPOEM.md` |
| [`jni`](https://github.com/jni-rs/jni-rs) | JNI bridge | MIT / Apache-2.0 |
| [`rustfft`](https://github.com/ejmahler/RustFFT) | Spectrum analysis for the waterfall | MIT / Apache-2.0 |
| [`serde_json`](https://github.com/serde-rs/json) | Status JSON | MIT / Apache-2.0 |
| [`image`](https://github.com/image-rs/image) | Only the host-side `demo_wav` tool (feature `host-tools`); never compiled into the APK | MIT / Apache-2.0 |
| [`jpeg-decoder`](https://github.com/image-rs/jpeg-decoder) | Decodes SSDV JPEG frames into ARGB for the receive UI | MIT / Apache-2.0 |
| [`cc`](https://github.com/rust-lang/cc-rs) | Build-time C compiler driver for the vendored SSDV DSP (not in the APK) | MIT / Apache-2.0 |

The `sstv` crate's decoder follows the Dayton/N7CXI SSTV mode specification and
is itself tested against off-air ISS recordings. Our end-to-end tests encode
with the same library, then decode through the real receiver engine.

## SSDV / ASRTU-1 digital receive chain (C, compiled into the APK)

Both libraries are GPL-3.0-or-later, compatible with this app's license. The
vendored copies retain their upstream notices and license texts.

| Component | Use | License / source |
|---|---|---|
| OpenHoshimi soundmodem (`rust/vendor/openhoshimi_soundmodem`) | 9k6 BPSK demodulator, Viterbi/K=7, CCSDS/RS(255,223) deframing for ASRTU-1 (AO-123); 48 kHz mono audio with the BPSK signal at 12 kHz IF | GPL-3.0-or-later. C99 adaptation by Izumi Chino, Mashiro Chen and Hyacinth Satellite Team (2026), from the HIT LilacSat soundmodem by WEI Mingchuan BG2BHC and HIT; upstream https://github.com/IzumiChino/OpenHoshimi. GPL text in `rust/vendor/openhoshimi_soundmodem/OPENHOSHIMI_ROOT_LICENSE`; per-file SPDX notices retained. |
| SSDV DSLWP (`rust/vendor/ssdv_dslwp`) | SSDV packet CRC/header validation, Reed-Solomon and baseline JPEG assembly for the DSLWP 218-byte packet format used by ASRTU-1; Phil Karn KA9Q RS code | GPL-3.0-or-later. Fork by Daniel Estévez of Philip Heron's SSDV; based on https://github.com/fsphil/ssdv and https://github.com/daniestevez/ssdv. License in `rust/vendor/ssdv_dslwp/COPYING`; upstream notes in `README` / `UPSTREAM.md`. |
| `sitv_ssdv_bridge.c` | Project glue between the Rust core and the SSDV decoder | GPL-3.0-or-later |

The 100 s SSDV demo clip (`android/app/src/main/assets/demo_ssdv.wav`) is an
excerpt (235–335 s) of a public SatNOGS recording of ASRTU-1 on 436.210 MHz,
observation [12647974](https://network.satnogs.org/observations/12647974/),
received 2025-10-30 by station YC0AVJ. It is included to exercise the receive
chain and is not an original project asset. The embedded image carries the
call sign BJ1CR/RS64S. The 9k6 BPSK/CCSDS parameter set comes from the public
ASRTU-1-SSDV gr-satellites YAML and the "SSDV fm RS64S" thread on the Libre
Space community forum.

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
