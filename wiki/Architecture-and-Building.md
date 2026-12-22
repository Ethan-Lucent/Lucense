# Architecture & Building

Lucense keeps shared domain logic in one pure-JVM Kotlin module so Desktop and Android behave identically by construction.

---

## Module Layout

```text
shared/     Pure JVM Kotlin core
            providers · Shazam peak fingerprinting · match ranker
            search grammar · weather affinity · LRC parser
            AI stem specs · DSP presets · update digest logic

desktop/    Windows, macOS & Linux app
            Compose Multiplatform (Skiko) · Java Sound 32-bit float DSP
            ONNX stem worker · SQLite JDBC
            native bridges: lucense_smtc.cpp, lucense_wasapi.cpp,
                            liblucense-macos.dylib, MPRIS / SNI tray

app/        Android 7.0+ app
            Jetpack Compose · Media3 / ExoPlayer · Room
            ONNX stems · Android Auto · LAN Sync · Listening Party
            resumable HTTP Range + PackageInstaller.Session updater

installer/  Custom Windows Setup.exe wrapper (WPF/.NET) carrying the MSI
```

---

## Verified In-App Updates

Full technical design lives in [`docs/UPDATES.md`](https://github.com/Ethan-Lucent/Lucense/blob/master/docs/UPDATES.md).

- **Desktop (Windows / Linux):** Queries GitHub Releases, reads the release manifest JSON, downloads **only changed files** (delta zip ranges), and checks SHA-256 hashes before swapping files.
- **Android:** Resumable HTTP `Range` APK downloads verified against GitHub asset digests / `SHA256SUMS-android`, ZIP structure, and pinned 4096-bit RSA signing certificates before calling `PackageInstaller.Session`.

---

## Building from Source

Requires **JDK 17–21** (Gradle `8.9`) and, for Android, the Android SDK (`tools/fetch-deps.sh` can vendor one locally).

```bash
# 1. Fetch bundled desktop CLI tools (~200 MB, not committed to git)
bash tools/fetch-tools.sh              # Windows
bash tools/fetch-tools.sh linux        # Linux
bash tools/fetch-tools.sh macos-arm64  # macOS (Apple Silicon)
bash tools/fetch-tools.sh macos-x64    # macOS (Intel)

# 2. Windows packages (app image with AppCDS, MSI, Setup.exe)
bash tools/build.sh :desktop:createDistributable
bash tools/build.sh :desktop:packageSetup

# 3. Linux packages (.deb, .rpm, Arch .pkg.tar.zst, .tar.gz, delta zip + manifest)
bash tools/release-linux.sh

# 4. Android signed release APKs + SHA256SUMS-android
bash tools/release-android.sh

# 5. Desktop & shared tests
bash tools/build.sh :shared:test :desktop:test
```

Version numbers are controlled from a single place: `lucenseVersion` in [`gradle.properties`](https://github.com/Ethan-Lucent/Lucense/blob/master/gradle.properties).

---

## Bundled Tools & GPL-3.0 Notice

| Tool | Licence | Purpose |
|---|---|---|
| `yt-dlp` | Unlicense | Media downloading & link resolution |
| `FFmpeg` | **GPL-3.0** | Conversion, trimming, cover embedding, Telegram header repair |
| `spotdl` | MIT | Fallback matcher for Spotify links |
| `QuickJS-NG` | MIT | JavaScript engine for `yt-dlp` |
| `ONNX Runtime` | MIT | Local CPU/GPU AI stem separation |

Desktop packages redistribute an unmodified upstream **GPL-3.0** FFmpeg binary. Redistributions of those installers remain subject to GPL-3.0 for FFmpeg.
