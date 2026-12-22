# Installation & Platforms

Lucense ships native releases for **Windows 10/11**, **macOS (Apple Silicon & Intel)**, **Linux**, and **Android 7.0+**. Desktop builds bundle the Java runtime, `yt-dlp`, `ffmpeg`, `qjs` (QuickJS-NG), and `spotdl` so every tool works out of the box.

Download from **[GitHub Releases (Latest)](https://github.com/Ethan-Lucent/Lucense/releases/latest)**.

---

## Windows (10 / 11 · x64)

| Package | Notes |
|---|---|
| `Lucense-<ver>-Setup.exe` | Custom WPF installer wrapper carrying the MSI. Clean upgrades preserve library, playlists, ratings, and history. |
| `Lucense-<ver>.msi` | Standard Windows Installer package (ideal if you prefer deploying directly; **0/46** on VirusTotal for `v1.67.2`). |
| `Lucense-<ver>-windows-x64.zip` | Portable app image — extract anywhere and launch `Lucense.exe`. |

- **Windows SmartScreen:** Because desktop builds are not yet Authenticode-signed (paid certificates are costly for an independent developer), Windows may display *Windows protected your PC*. Choose **More info → Run anyway**, or verify the SHA-256 hash against `SHA256SUMS-windows` first.
- **Native integrations:** WinRT SMTC media overlay (including Album Title), system tray, File Explorer *Open with*, global game-ducking hotkey (`RegisterHotKey`), and SHA-256 verified delta updates.
- **GPU stems:** One-click in-app CUDA 12.9 + cuDNN 9.29 installer for NVIDIA GPUs (see [AI Stem Splitter](AI-Stem-Splitter)).

---

## macOS (12+ · Apple Silicon & Intel)

| Package | Notes |
|---|---|
| `Lucense-<ver>-macos-arm64.dmg` / `.zip` | Native Apple Silicon (`M1/M2/M3/M4`). Supports CoreML stem acceleration. |
| `Lucense-<ver>-macos-x64.dmg` / `.zip` | Native Intel x64 Mac build. |

- **Gatekeeper notice:** Builds are ad-hoc signed with native `liblucense-macos.dylib` linked strictly to Apple system frameworks. If macOS blocks the first launch:
  ```bash
  xattr -cr /Applications/Lucense.app
  ```
  (Or right-click **Lucense.app → Open**.)
- **Native integrations:** `MediaPlayer` Now Playing bridge, CoreAudio, AppKit file handlers, macOS notifications, and bundled `arm64`/`x64` tools.

---

## Linux (x64)

| Distro / Format | Package | Install Command |
|---|---|---|
| Debian / Ubuntu / Pop!_OS | `lucense_<ver>_amd64.deb` | `sudo apt install ./lucense_*_amd64.deb` |
| Fedora / RHEL / openSUSE | `lucense-<ver>-1.x86_64.rpm` | `sudo dnf install ./lucense-*.rpm` |
| Arch / CachyOS / EndeavourOS / Manjaro | `lucense-<ver>-1-x86_64.pkg.tar.zst` | `sudo pacman -U lucense-*.pkg.tar.zst` |
| Portable (any distro) | `Lucense-<ver>-linux-x64.tar.gz` | Extract and run `Lucense/bin/Lucense` |

- **Highlights:**
  - AppCDS class archive (`classes.jsa`) cuts cold-start time noticeably.
  - Automatic output sample-rate matching (e.g. **48 kHz on PipeWire**).
  - Full **MPRIS** media controls (shuffle, repeat, seek, cover art) + **KDE Plasma StatusNotifierItem** tray.
  - 1:1 fractional DPI scaling (`125%`, `150%`, `175%`, `200%`).
  - GNOME/Wayland drag-and-drop polished for dragging tracks into apps like Flatpak Telegram or Discord.
  - Note: upstream `spotdl` Linux binary requires `glibc 2.38+`; older distros show a clear message and still download YouTube/SoundCloud/Bandcamp normally.
- **Updates:** Built-in SHA-256 verified delta updater (downloads only changed files).

---

## Android (7.0+ · API 24+)

| Device | APK | Approx. Size |
|---|---|---:|
| **Most modern phones (recommended)** | `lucense-arm64-v8a-release.apk` | ~70 MB |
| Older 32-bit Android phones | `lucense-armeabi-v7a-release.apk` | ~62 MB |
| Emulators / x86_64 tablets | `lucense-x86_64-release.apk` | ~75 MB |
| Emulators / x86 | `lucense-x86-release.apk` | ~70 MB |
| Universal (all ABIs) | `lucense-universal-release.apk` | ~252 MB |

- **Signing:** Signed with Lucense's pinned 4096-bit RSA release keystore (APK v2/v3 signing).
- **Storage & Share Target:** Scans Downloads and SAF watched folders; share audio files or links straight from Telegram or browsers into Lucense's library or downloader.
- **Android Auto & Home Widget:** Full queue/browse support on Android Auto plus quick playback widget.
- **Self-Updater:** Resumable HTTP `Range` downloads verified against GitHub asset digests / `SHA256SUMS-android`, ZIP integrity, and pinned signing certificates before opening `PackageInstaller.Session`.
