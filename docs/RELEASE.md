# Release & signing

## Artifact

- Release workflow: `.github/workflows/android.yml`. Release asset filenames and
  the CI artifact keep the historical `SSTVPoem-` prefix so existing in-app
  updaters can still discover releases; the app/product name is **SSTVpoem**.
- Pushing a tag `vX.Y.Z` builds the Rust core + Android release APKs, signs
  them, uploads the `SSTVPoem-apk` artifact and creates a **SSTVpoem** GitHub
  Release with:
  - `SSTVPoem-vX.Y.Z-arm64-v8a.apk` (+ `.sha256`)
  - `SSTVPoem-vX.Y.Z-armeabi-v7a.apk` (+ `.sha256`)
  - `SSTVPoem-vX.Y.Z-x86_64.apk` (+ `.sha256`)
  - `SSTVPoem-vX.Y.Z-universal.apk` (+ `.sha256`)
  - `SHA256SUMS` (all APKs)
- `versionName` / `versionCode` live in `android/app/build.gradle.kts`; bump
  **both** for every release, including the `versionCode` for the in-app updater
  and Android's package manager.
- Each APK is standalone and contains only its ABI (the universal APK contains
  all three). They are signed with APK Signature Scheme v2. Minimum SDK is 29.
- The in-app updater selects the asset matching the device ABI and requires that
  exact asset's `.sha256` file. Old releases without split assets (v0.1.0) still
  install but cannot be discovered as updates by the new updater because users
  of v0.1.0 must install 0.2.0 or newer manually once.

## Signing

The release key is **not** in this repository. The maintainer keeps an offline
copy of the keystore and `key.properties`; GitHub Actions receives it through
these repository secrets:

| Secret | Content |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | base64 of the PKCS#12/JKS keystore |
| `ANDROID_KEYSTORE_PASSWORD` | store password |
| `ANDROID_KEY_ALIAS` | key alias (currently `sstvpoem`) |
| `ANDROID_KEY_PASSWORD` | key password |

Because the app updates in place, **every future release must use the same
key**. Losing it means users have to uninstall before installing a new build.
The certificate's SHA-256 fingerprint is:

```
09:89:42:E3:CF:40:8C:A9:92:E3:39:99:72:89:86:F3:02:C8:BF:A0:D8:05:B2:D9:5E:05:DB:B6:FD:BC:BA:7C
```

You can verify a downloaded APK (with Android build-tools installed) with:

```sh
apksigner verify --print-certs SSTVPoem-vX.Y.Z.apk
```

Forks without the four secrets still build: `android/app/build.gradle.kts`
falls back to debug signing and the workflow prints a warning. Do not publish
fork builds as updates to the official app.

## Release checklist

1. `cd rust && cargo fmt --check && cargo clippy --all-targets -- -D warnings && cargo test --release`.
2. Push commits to `main`; wait for `Android CI` to be green.
3. Run `Emulator smoke` and inspect the screenshots artifact; it exercises
   manual mid-image and final saves, the unified canvas editor (inline text,
   selected-object scale/move, base zoom, arrow/brush, undo/redo, eraser, 90°
   rotate, 1:1 free crop, save as new item), recording export to
   `Download/SSTVpoem`, range-clip selection and decode, recordings fast decode
   + 2× replay, a post-mic recordings-list check, encoder preset save/load,
   editable encode records (reopen the same document and a saved record, also
   after restarting), direct WAV save to `Download/SSTVpoem` plus share, and the
   About auto-update check, and the external MP3 open path (push a 44.1 kHz
   stereo MP3, verify Sharesheet/`query-activities` for `audio/mpeg`, `audio/*`
   and `application/octet-stream`, launch `ACTION_VIEW` for `audio/mpeg`, and
   verify the decoded image is auto-archived). The system DocumentsUI picker for importing a local WAV/MP3
   is not auto-clicked (drive it once by hand when validating a release).
4. Update `versionName` + `versionCode` in `android/app/build.gradle.kts`, the
   README if needed, and commit.
5. `git tag vX.Y.Z && git push origin vX.Y.Z`.
6. Confirm the GitHub Release has four APK assets, each with `.sha256`, plus
   `SHA256SUMS`; verify signatures and the certificate fingerprint above.
7. For the update path: install the previous release on the emulator, then run
   `Emulator smoke` with `release_tag=<previous tag>` and `update_test=true`
   after the new release is published; confirm About → download → SHA-256 →
   system installer → `versionName` changes to the new release. This was
   verified for v0.2.0 → v0.2.1 (installed `versionName=0.2.1`); later releases
   reuse the same updater and release-asset layout.

## QA workflow

`.github/workflows/emulator-smoke.yml` is manual; it downloads the latest
successful `SSTVPoem-apk` artifact (or, with the `release_tag` input, the
x86_64 APK of a published release), boots an API 35 x86_64 emulator (KVM), and
runs `tools/emulator_smoke.sh`. The script drives the app with UI Automator
text lookup + taps and stores screenshots and app logcat in the
`emulator-screens` artifact. It is QA only and never publishes.
