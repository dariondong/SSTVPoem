# Release & signing

## Artifact

- Release workflow: `.github/workflows/android.yml`.
- Pushing a tag `vX.Y.Z` builds the Rust core + Android release APK, signs it,
  uploads `SSTVPoem-apk` and creates a GitHub Release with
  `SSTVPoem-vX.Y.Z.apk`.
- `versionName` / `versionCode` live in `android/app/build.gradle.kts`.
- The APK contains `arm64-v8a`, `armeabi-v7a` and `x86_64` native libraries and
  is signed with APK Signature Scheme v2. Minimum SDK is 29.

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
3. Optionally run `Emulator smoke` and inspect the screenshots artifact.
4. Update the version in `android/app/build.gradle.kts`, the README if needed,
   and commit.
5. `git tag vX.Y.Z && git push origin vX.Y.Z`.
6. Confirm the GitHub Release asset, its SHA-256 and the certificate
   fingerprint above.

## QA workflow

`.github/workflows/emulator-smoke.yml` is manual; it downloads the latest
successful `SSTVPoem-apk` artifact, boots an API 35 x86_64 emulator (KVM), and
runs `tools/emulator_smoke.sh`. The script drives the app with UI Automator
text lookup + taps and stores screenshots and app logcat in the
`emulator-screens` artifact. It is QA only and never publishes.
