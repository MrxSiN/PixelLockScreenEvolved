# Publishing a release on GitHub

## GitHub Actions behavior

The workflow in `.github/workflows/android.yml` performs the following:

- Every branch push builds `assembleRelease`, signs the APK, verifies its signature, and uploads it under the workflow run’s **Artifacts** section, kept for 14 days. A failed upload is logged and does not fail the run.
- A manual **Run workflow** action performs the same signed build and artifact upload.
- Pull requests build and upload an unsigned release APK because GitHub does not expose signing secrets to untrusted PR code.
- A pushed `v*` tag builds and signs the APK, then creates or updates the matching GitHub Release and attaches the signed APK. A tag run uploads no workflow artifact: the Release already carries the same file, and a second copy only spends the account's Actions storage, which answers `403` at the end of an upload once it is full.

The expected APK name is:

```text
PixelLockScreenEvolved-vX.Y.Z.apk
```

## Required repository secrets

Open the repository and go to:

```text
Settings > Secrets and variables > Actions > New repository secret
```

Create all four secrets:

- `SIGNING_KEY` — Base64-encoded contents of the Android keystore.
- `ALIAS` — Keystore key alias.
- `STORE_PASSWORD` — Keystore password.
- `KEY_PASSWORD` — Key password.

Normal pushes, manual runs, and tag releases fail with a clear message when any signing secret is missing. This prevents an unsigned APK from being mistaken for a publishable build.

### Encode the keystore

Linux:

```bash
base64 -w 0 release.keystore > release.keystore.base64
```

macOS:

```bash
base64 < release.keystore | tr -d '\n' > release.keystore.base64
```

PowerShell:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("release.keystore")) |
    Set-Content -NoNewline release.keystore.base64
```

Copy the complete text from `release.keystore.base64` into the `SIGNING_KEY` secret. Do not commit the keystore or Base64 text to the repository.

## Required on-device check

Before creating the release tag, install the debug build on an Android 17 Pixel with Vector, restart System UI and Wallpaper & style, and confirm `adb logcat -s PixelLockScreenEvolved` shows `Added clock styles` in both processes. Apply the iOS clock at the smallest and largest size and check the lock screen, the picker preview and always-on display.

Move any existing custom iOS clock font overrides aside before this check.
Verify that both processes log
`iOS clock set in bundled AXS66Clock.otf (HGHT axis: true)` when displaying the
iOS clock. [Features](docs/features.md#clock-font) lists the override paths.

## Local checks

```bash
./scripts/check-project.sh
./gradlew clean assembleRelease
```

A local release build remains unsigned unless the following environment variables point to valid signing credentials:

```text
ANDROID_KEYSTORE_PATH
ANDROID_KEYSTORE_ALIAS
ANDROID_KEYSTORE_PASSWORD
ANDROID_KEY_PASSWORD
```

## Publish

Commit the vX.Y.Z release files first:

```bash
git add .
git commit -m "Release Pixel Lock Screen Evolved vX.Y.Z"
git push origin HEAD
```

After the branch workflow succeeds, create and push the release tag:

```bash
git tag -a vX.Y.Z -m "Pixel Lock Screen Evolved vX.Y.Z"
git push origin vX.Y.Z
```

The tag run will attach `PixelLockScreenEvolved-vX.Y.Z.apk` to the GitHub Release using the built-in `GITHUB_TOKEN`.
