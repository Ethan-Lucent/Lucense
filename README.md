# Lucense

[![Latest Release](https://img.shields.io/github/v/release/Ethan-Lucent/Lucense?style=flat-square&color=7c3aed)](https://github.com/Ethan-Lucent/Lucense/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/Ethan-Lucent/Lucense/total?style=flat-square&color=0ea5e9)](https://github.com/Ethan-Lucent/Lucense/releases)
[![OpenSSF Scorecard](https://api.securityscorecards.dev/projects/github.com/Ethan-Lucent/Lucense/badge)](https://scorecard.dev/viewer/?uri=github.com/Ethan-Lucent/Lucense)
[![OpenSSF Best Practices](https://www.bestpractices.dev/projects/18521/badge)](https://www.bestpractices.dev/projects/18521)
[![Security Scan](https://github.com/Ethan-Lucent/Lucense/actions/workflows/security-scan.yml/badge.svg)](https://github.com/Ethan-Lucent/Lucense/actions/workflows/security-scan.yml)
[![Website](https://img.shields.io/badge/website-ethan--lucent.github.io%2FLucense-22d3ee?style=flat-square)](https://ethan-lucent.github.io/Lucense/)
[![Lucense Mixer](https://img.shields.io/badge/companion-Lucense%20Mixer-ff742e?style=flat-square)](https://github.com/Ethan-Lucent/Lucense-Mixer)
[![Wiki](https://img.shields.io/badge/wiki-docs%20%26%20history-268bd2?style=flat-square)](https://ethan-lucent.github.io/Lucense/wiki/)
[![Platforms](https://img.shields.io/badge/platforms-Windows%20%7C%20macOS%20%7C%20Linux%20%7C%20Android-a78bfa?style=flat-square)](https://github.com/Ethan-Lucent/Lucense/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-22c55e?style=flat-square)](LICENSE)

**Lucense** is a **free, open-source, offline-first cross-platform music player** for **Windows**, **macOS**, **Linux**, and **Android** — built with **Kotlin** and **Compose Multiplatform**. It is a full-featured, local-first alternative to ad-heavy streaming apps, combining a **Hybrid Liquid Glass UI** and audio-reactive shaders with an **offline AI Stem Splitter / Vocal Remover**, **FLAC / gapless / ReplayGain / AutoEQ / Slowed + Reverb DSP**, **synced & translated lyrics**, **Shazam acoustic identification**, **built-in `yt-dlp` downloads & playlist import**, **Listening Party**, and **private Wi-Fi LAN Sync** — with no account, no API keys, no ads, no telemetry, and no subscription.

**[Visit the Website →](https://ethan-lucent.github.io/Lucense/)** &nbsp;·&nbsp; **[Lucense Mixer (Companion Studio) →](https://ethan-lucent.github.io/Lucense-Mixer/)** &nbsp;·&nbsp; **[Read the Wiki →](https://ethan-lucent.github.io/Lucense/wiki/)** &nbsp;·&nbsp; **[Download Latest Release →](https://github.com/Ethan-Lucent/Lucense/releases/latest)** &nbsp;·&nbsp; **[All Releases & Checksums →](https://github.com/Ethan-Lucent/Lucense/releases)**

> **4-Platform Support:** Full native desktop builds for **Windows 10/11 (x64)**, **macOS (Apple Silicon `arm64` & Intel `x64`)**, and **Linux (x64 `.deb`, `.rpm`, Arch `.pkg.tar.zst`, portable `.tar.gz`)**, plus **signed Android APKs** (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`, `universal`) with a built-in resumable, SHA-256 verified self-updater.

---

## Why People Switch to Lucense

- **Free Offline Music Player (Spotify Alternative):** Own your audio files (FLAC, Opus, MP3, M4A, OGG, WAV) with zero subscriptions, zero ads, and zero cloud lock-in.
- **Offline AI Vocal Remover & 6-Stem Splitter:** Isolate Vocals, Drums, Bass, Guitar, Piano, and Other completely offline using ONNX Runtime (`SCNet`, 5.8 ms live CPU `StemgenRT`, `MDX-Net Inst HQ4`, `BS-RoFormer-SW`, or optional `HTDemucs 6s`) with 1-click **Windows CUDA 12.9 + cuDNN 9.29**, **Linux CUDA/ROCm**, and **Apple Silicon CoreML** acceleration.
- **Audiophile Playback & Live Slowed + Reverb DSP:** Gapless playback, crossfade, ReplayGain/Opus R128 loudness levelling, sample-locked simultaneous multi-device output, 10-band EQ + AutoEQ headphone profiles, plus real-time WSOLA + 64-tap Kaiser-sinc speed/pitch presets (`Slowed + Reverb`, `Nightcore`, `8D`, `Lo-Fi`, `Distortion`).
- **Fix Messy MP3 & Telegram Libraries Automatically:** Identify unknown songs by name, remembered lyrics, link, or local Shazam acoustic fingerprinting; catch duplicates across mismatched filenames/bitrates; repair broken Telegram headers; and batch-fetch covers, clean tags, and synced lyrics.
- **Synced Karaoke Lyrics & Inline Translation:** Live LRC lyrics from LRCLIB, KuGou, NetEase, Genius, QQ Music, and optional Musixmatch with per-song timing offset, detached lyrics window, fullscreen karaoke, and locally cached line-by-line translation.
- **Built-in `yt-dlp` Downloader & Playlist Import:** Import Spotify, Apple Music, YouTube, and SoundCloud links directly (no login required), download in MP3/M4A/Opus/OGG/FLAC/WAV with SponsorBlock cut, clean tags, and square album art.
- **Listening Party & Private Wi-Fi LAN Sync:** Listen in sync with friends on the same network via **Listening Party**, and sync playlists, favourites, ratings, and play counts between PC and Android using a temporary 6-digit PIN — zero cloud servers.
- **Hybrid Liquid Glass UI & 19 Theme Families:** Refractive optical glass surfaces (SkSL/AGSL), dynamic cover-derived accents, custom wallpapers, and audio-reactive shaders (`Stars`, `Aurora`, `Fireflies`, `Snow`, `Waves`, `Reactive Ball`, `Bars`, `Enso`, `Eclipse`, `Hex Grid`, `Neon Horizon`).

---

## Feature & Use-Case Map

```mermaid
flowchart LR
    subgraph IN["1. Bring Music In"]
        A1["Local Folders\n(Live Watch · Never Copied)"]
        A2["Downloads\n(yt-dlp · spotdl · SponsorBlock)"]
        A3["Playlist Import\n(Spotify · Apple · YT · SoundCloud)"]
        A4["Telegram & URL Share\n(Android Share Target)"]
    end

    subgraph ORG["2. Clean & Organise"]
        B1["Identify Anything\n(Name · Lyrics · Shazam · Link)"]
        B2["Bulk Tools & Fix\n(Tags · Covers · Lyrics · Repair)"]
        B3["Acoustic Duplicates\n(Audio Fingerprinting)"]
        B4["Smart Lists & Search\n(Filters · Ratings · Moods)"]
    end

    subgraph PLAY["3. Listen & Shape Sound"]
        C1["Gapless + Crossfade\n& ReplayGain / R128 Levelling"]
        C2["Live DSP + AutoEQ\n(Slowed · Nightcore · 10-Band EQ)"]
        C3["Offline AI Stem Splitter\n(Vocals · Drums · Bass · 6-Stem)"]
        C4["Multi-Device Output,\nHotplug Policy & Trimmer"]
    end

    subgraph EXP["4. Experience & Share"]
        D1["Discover & Scrobbling\n(2,200+ Genres · Last.fm · ListenBrainz)"]
        D2["Synced Lyrics, LAN Sync\n& Listening Party"]
        D3["Hybrid Liquid Glass & 19 Themes\n(Refractive Lens · Reactive Shaders)"]
        D4["Native OS Controls\n(SMTC · macOS Now Playing · MPRIS · Auto)"]
    end

    IN --> ORG --> PLAY --> EXP
```

---

## Platform & Feature Matrix

> **Legend:** `✅` Available &nbsp;|&nbsp; `🧪` Experimental / optional &nbsp;|&nbsp; `—` Platform-specific / not applicable

### Playback, DSP & AI Stem Separation
| Feature / Use Case | Windows | macOS | Linux | Android |
|---|:---:|:---:|:---:|:---:|
| Gapless playback & configurable crossfade (2–12 s) | ✅ | ✅ | ✅ | ✅ |
| Loudness levelling (measured + standard ReplayGain & Opus R128 tags) | ✅ | ✅ | ✅ | ✅ |
| Real-time DSP: WSOLA + Kaiser-sinc speed/pitch (Slowed/Nightcore), 10-band EQ, AutoEQ headphone profiles, DSP bypass, reverb, distortion, lo-fi, 8D | ✅ | ✅ | ✅ | ✅ |
| **Offline AI Stem Splitter & Vocal Remover** (SCNet Base, 5.8 ms live CPU StemgenRT, MDX-Net Inst HQ4, BS-RoFormer 6-Stem, optional HTDemucs 6s) | ✅ *(CUDA 12.9 auto-install)* | ✅ *(CoreML on Apple Silicon)* | ✅ *(CUDA / ROCm)* | ✅ *(ONNX / CPU)* |
| Per-song remembered effect presets | ✅ | ✅ | ✅ | ✅ |
| Simultaneous multi-device audio output (sample-locked) | ✅ | ✅ | ✅ | 🧪 |
| Audio device connect/disconnect policy (Bluetooth, USB DAC, headphones, HDMI) & stall recovery | ✅ | ✅ | ✅ | ✅ |
| Automatic output sample-rate matching (e.g. 48 kHz PipeWire) & signal-chain clipping counter | ✅ | ✅ | ✅ | — |
| A-B loop repeat & lossless waveform trimmer (with optional baked FX) | ✅ | ✅ | ✅ | ✅ |
| Sleep timer (15–90 min or end of song, smooth fade-out) | ✅ | ✅ | ✅ | ✅ |
| Editable "Up next" queue, shuffle, repeat, resume on restart | ✅ | ✅ | ✅ | ✅ |

### Library, Search & Tidying
| Feature / Use Case | Windows | macOS | Linux | Android |
|---|:---:|:---:|:---:|:---:|
| Folder library with live file watching (Desktop) / Downloads scanner & SAF watched folders (Android) | ✅ | ✅ | ✅ | ✅ |
| Telegram & URL share-to-library / share-to-downloader workflow | — | — | — | ✅ |
| Accent-insensitive search & filter grammar (`artist:`, `rating:4+`, `year:`, `added:30d`, `fav:`) | ✅ | ✅ | ✅ | ✅ |
| Smart playlists, genre lists, Made for you, & plain-text export/import | ✅ | ✅ | ✅ | ✅ |
| Album & artist pages with custom drag-to-reorder track order | ✅ | ✅ | ✅ | ✅ |
| Acoustic duplicate finder (audio fingerprinting, catches mismatched names/bitrates) | ✅ | ✅ | ✅ | ✅ |
| Bulk tools & selective Fix (tags, covers, lyrics, folder-tree names, Telegram header repair) | ✅ | ✅ | ✅ | ✅ |
| One-click Revert to original file tags & full-state `.zip` backups with missing-song relinking | ✅ | ✅ | ✅ | ✅ |
| **Private Wi-Fi LAN Sync** (PC ↔ Phone, 6-digit PIN) & **Listening Party** (synchronized LAN playback) | ✅ | ✅ | ✅ | ✅ |

### Identify, Discover, Stream & Download
| Feature / Use Case | Windows | macOS | Linux | Android |
|---|:---:|:---:|:---:|:---:|
| Identify by name (7 catalogues), lyrics (Genius/NetEase), audio/video file (Shazam peaks), or URL | ✅ | ✅ | ✅ | ✅ |
| Discover map: ~2,200 MusicBrainz genres, Deezer previews, charts, new releases, similar artists | ✅ | ✅ | ✅ | ✅ |
| "Your YouTube" personalised feed & Mixes (optional sign-in) | ✅ | ✅ | ✅ | ✅ |
| Downloads via `yt-dlp` / `spotdl` (MP3, M4A, Opus, OGG, FLAC, WAV) + SponsorBlock cut | ✅ | ✅ | ✅ | ✅ |
| Playlist link import (Spotify, Apple Music, YouTube, SoundCloud — no account needed) | ✅ | ✅ | ✅ | ✅ |
| Online streaming & instant corner preview player | ✅ | ✅ | ✅ | ✅ |
| Optional YouTube sign-in (browser copy / `cookies.txt`) & custom proxy | ✅ | ✅ | ✅ | ✅ |
| Weather-based Moods (Open-Meteo affinity scoring) & listening Stats | ✅ | ✅ | ✅ | ✅ |

### Lyrics, Visuals & OS Integrations
| Feature / Use Case | Windows | macOS | Linux | Android |
|---|:---:|:---:|:---:|:---:|
| Synced LRC & plain lyrics (LRCLIB, KuGou, NetEase, Genius, QQ Music, optional Musixmatch) + timing offset | ✅ | ✅ | ✅ | ✅ |
| Inline line-by-line lyrics translation (cached locally) & fullscreen karaoke view | ✅ | ✅ | ✅ | ✅ |
| Detached always-accessible lyrics window | ✅ | ✅ | ✅ | — |
| 19 dark/light theme families (Radix, Catppuccin, Dracula, Tokyo Night, Nord, Lucent Audio, etc.) + Custom editor | ✅ | ✅ | ✅ | ✅ |
| Dynamic accent colours extracted from playing cover art | ✅ | ✅ | ✅ | ✅ |
| Scoped Hybrid Liquid Glass (cached backdrop frosting + SkSL/AGSL refractive optical lens & sheen) | ✅ | ✅ | ✅ | ✅ |
| Custom wallpaper & animated audio-reactive shaders (`Stars`, `Aurora`, `Fireflies`, `Snow`, `Waves`, `Ball`, `Bars`, `Enso`, `Eclipse`, `Hex Grid`, `Neon Horizon`) | ✅ | ✅ | ✅ | ✅ |
| Native OS media controls & shell integration | SMTC + Tray + Explorer | Now Playing + Native Window | MPRIS + SNI Tray + 1:1 DPI | Android Auto + Home Widget |
| Global keyboard shortcuts, Command Palette (`Ctrl+K`), media keys & mini player | ✅ | ✅ | ✅ | — |
| Game-ducking global hotkey (`RegisterHotKey`) | ✅ | — | — | — |
| Discord Rich Presence (local IPC) & optional Last.fm / ListenBrainz scrobbling | ✅ | ✅ | ✅ | — |
| In-app SHA-256 verified updates (delta zip updater on Desktop; resumable `Range` + `PackageInstaller.Session` on Android) | ✅ | — | ✅ | ✅ |

---

## Install

Download from **[GitHub Releases (Latest)](https://github.com/Ethan-Lucent/Lucense/releases/latest)**:

| Platform | Package | Requirements & Notes |
|---|---|---|
| **Windows** | `Lucense-<ver>-Setup.exe` (or `.msi` / portable `.zip`) | Windows 10 or 11 (64-bit). Java runtime, `yt-dlp`, `ffmpeg`, `qjs`, and `spotdl` are bundled. One-click in-app CUDA 12.9 + cuDNN 9.29 installer for NVIDIA GPUs. |
| **macOS** | `Lucense-<ver>-macos-arm64.dmg` (Apple Silicon) or `Lucense-<ver>-macos-x64.dmg` (Intel) | Also available as `.zip`. Includes native `liblucense-macos.dylib` Now Playing bridge and bundled tools. CoreML accelerates stems on Apple Silicon. |
| **Linux** | `lucense_<ver>_amd64.deb`, `lucense-<ver>-1.x86_64.rpm`, `lucense-<ver>-1-x86_64.pkg.tar.zst`, or `Lucense-<ver>-linux-x64.tar.gz` | 64-bit desktop Linux (Arch / CachyOS / EndeavourOS / Manjaro, Ubuntu 22.04+, Debian 12+, Fedora, Pop!_OS, etc.). Runtime and tools bundled; 1:1 fractional DPI scaling & MPRIS. |
| **Android** | Signed release APKs (see table below) | Android 7.0+ (API 24+). Built-in resumable, SHA-256 verified in-app updater using `PackageInstaller.Session`. |

### Which Android APK should I download?
| Device | APK | Approx. size |
| --- | --- | --- |
| **Most modern phones (recommended)** | `lucense-arm64-v8a-release.apk` | ~70 MB |
| Older 32-bit Android phones | `lucense-armeabi-v7a-release.apk` | ~62 MB |
| Emulators / x86_64 tablets | `lucense-x86_64-release.apk` | ~75 MB |
| Unsure (all CPUs — large download) | `lucense-universal-release.apk` | ~252 MB |

> Upload/verify against `SHA256SUMS-android` (Android), `SHA256SUMS-windows` (Windows), `SHA256SUMS-macos-arm64` / `SHA256SUMS-macos-x64` (macOS), and `SHA256SUMS` (Linux).

- **Windows SmartScreen:** installers are currently unsigned, so Windows may show *Windows protected your PC*. Choose **More info → Run anyway**. Upgrades preserve your library, playlists, ratings, and history.
- **macOS Gatekeeper:** builds are currently ad-hoc signed. If macOS blocks the first launch, run `xattr -cr /Applications/Lucense.app` (or right-click → **Open**).
- **Linux integration:** `.deb`, `.rpm`, and Arch `.pkg.tar.zst` register Lucense in your app menu and *Open with* handlers, integrate with MPRIS and KDE Plasma StatusNotifierItem tray, and match Windows scaling across fractional DPI (`125%`, `150%`, `175%`, `200%`). On Arch-based distros, install with `sudo pacman -U lucense-<version>-1-x86_64.pkg.tar.zst` or build from `packaging/arch/` (`makepkg -si`).
- **In-app updates:** Desktop (Windows/Linux) performs SHA-256 verified **delta updates** downloading only changed files ([docs/UPDATES.md](docs/UPDATES.md)). Android performs resumable HTTP `Range` APK downloads verified against GitHub asset digests / `SHA256SUMS-android`, ZIP structure, and signing certificates before launching `PackageInstaller.Session`.

---

## Keyboard Shortcuts (Desktop)

Press **`/`** anywhere in the app to view the full shortcut guide.

| Key | Action |
|---|---|
| `Space` | Play or pause |
| `←` / `→` | Seek back / forward 5 seconds |
| `Ctrl + ←` / `Ctrl + →` | Previous / next song |
| `↑` / `↓` | Volume up / down (logarithmic 40 dB scale) |
| `M` | Mute / unmute |
| `S` · `R` · `L` | Shuffle · Repeat (all / one / off) · A-B loop |
| `J` | Jump list to the currently playing track |
| `Ctrl + K` | Command palette (songs, albums, pages, settings, actions) |
| `Ctrl + F` | Focus search bar |
| `Ctrl + V` | Paste a link to download, import playlist, or identify |
| `Ctrl + A` · `Esc` | Select all visible · Clear selection / navigate back |
| Mouse Back / Forward | Page history (or previous/next track in Settings → Playback) |

---

## Architecture: One Shared Core

```text
shared/    Pure JVM core — providers, Shazam fingerprinting, match ranker, search grammar, weather affinity, LRC parser, AI stem specs, updater digest logic
desktop/   Windows, macOS & Linux app — Compose Multiplatform (Skiko), Java Sound DSP, ONNX stem worker, SQLite JDBC, SMTC/MPRIS/liblucense-macos.dylib
app/       Android app — Jetpack Compose, Media3/ExoPlayer, Room, ONNX stem separation, Telegram share receiver, resumable PackageInstaller updater
installer/ Custom Windows Setup.exe wrapper (WPF/.NET) carrying the MSI
```

Everything that decides *what a song is* — relevance ranking, acoustic duplicate fingerprints, search/smart-list grammar, lyrics search terms, weather affinity, stem model metadata, and update comparison — lives in `shared/`, so desktop and Android stay consistent by construction.

---

## Privacy, Network & Security Disclosures

Lucense is **local-first**: there is no telemetry, analytics, crash reporting server, or Lucense account. Network requests only happen for features you use:

- **Metadata, covers & lyrics:** sends track title/artist/album queries to enabled third-party catalogues (iTunes, Deezer, MusicBrainz, Audius, Internet Archive, YouTube, Genius, LRCLIB, KuGou, NetEase, QQ Music, optional Musixmatch). Individual lyrics and cover services can be disabled in Settings.
- **Audio identification:** fingerprinting runs locally; only compact frequency peaks leave the device to Shazam's endpoint (never raw audio).
- **Offline AI Stem Separation:** all separation runs 100% locally on your CPU or GPU via ONNX Runtime — audio files never leave your machine. On Windows, opting into GPU acceleration downloads Microsoft's official `onnxruntime-win-x64-gpu_cuda12` runtime and 7 SHA-256 verified official NVIDIA PyPI CUDA 12.9 / cuDNN 9.29 DLL wheels.
- **Lyrics translation:** sends lyric text to Google Translate when you press *Translate*; translations are cached locally so repeat plays make no request.
- **Weather / Moods:** fetches city-level weather from Open-Meteo over HTTPS using either a city you pick or an HTTPS IP geolocation lookup (`get.geojs.io` / `ipwho.is`).
- **YouTube sign-in (optional):** sign-in cookies stay strictly on your device (`0600` permissions on Linux) and are only passed to `yt-dlp` / `spotdl` for downloads and *Your YouTube*. A spare account is recommended for heavy downloading.
- **Discord Rich Presence & optional scrobbling:** Discord communicates strictly over the local IPC pipe/socket; Last.fm and ListenBrainz scrobbling are off by default and only contact their APIs if configured in Settings.
- **Local Wi-Fi LAN Sync & Listening Party:** opt-in endpoints operating strictly on your local network while enabled — no cloud account or external server.
- **Updates:** queries `https://api.github.com/repos/Ethan-Lucent/Lucense/releases` and verifies downloaded files against SHA-256 hashes over HTTPS. Desktop installers are not yet Authenticode/Apple-notarized; Android release APKs are signed with Lucense's pinned 4096-bit RSA release keystore.
- **DRM notice:** Lucense does not bypass DRM. Encrypted services (Apple Music, Deezer, NetEase) are used for metadata/previews only; Spotify track, album, and playlist links read public track metadata and fetch matching recordings from YouTube via `yt-dlp` (with `spotdl` as fallback).
- **Reporting security issues:** please see [SECURITY.md](SECURITY.md) for private disclosure instructions.

### Security Audits & VirusTotal Verification (`v1.67.2`)

Lucense source code and release binaries are continuously scanned by public, independently verifiable tools:

- **[OpenSSF Scorecard (`v5.7.0`)](https://scorecard.dev/viewer/?uri=github.com/Ethan-Lucent/Lucense):** **8.0 / 10** overall (**12 checks at 10/10**: `Binary-Artifacts`, `CI-Tests`, `Dangerous-Workflow`, `Dependency-Update-Tool`, `Fuzzing`, `License`, `Maintained`, `Pinned-Dependencies`, `SAST`, `Security-Policy`, `Token-Permissions`, `Vulnerabilities`; `Branch-Protection` **8/10**, `CII-Best-Practices` **5/10**).
- **[OpenSSF Best Practices Badge](https://www.bestpractices.dev/projects/18521):** **Passing** (`100%`).
- **[GitHub CodeQL](https://github.com/Ethan-Lucent/Lucense/security/code-scanning):** **0 open alerts** across `actions`, `c-cpp`, `csharp`, and `python`.
- **[Aqua Trivy, Google OSV-Scanner & Gitleaks](https://github.com/Ethan-Lucent/Lucense/actions/workflows/security-scan.yml):** Passing on every PR, push to `master`, and weekly schedule (0 open Trivy/OSV code-scanning alerts).
- **SLSA Build Provenance:** Enabled across Windows, Linux, and macOS release workflows for `v1.67.3+` (`gh attestation verify <file> --owner Ethan-Lucent`).

| Platform | Release Binary (`v1.67.2`) | Detections | VirusTotal Report |
|---|---|---:|---|
| Windows Installer | `Lucense-1.67.2-Setup.exe` | **1/51*** | [View report →](https://www.virustotal.com/gui/file/2974643ab0ad67b2a0a9c3bcf00aae4e1d7f493cf638193bbc19b0351e0d867c) |
| Windows MSI | `Lucense-1.67.2.msi` | **0/46** | [View report →](https://www.virustotal.com/gui/file/12c2b06f7909bc8b84b26eade0b61ef7315f053d23c96b773035a63cacd07241) |
| macOS (Apple Silicon) | `Lucense-1.67.2-macos-arm64.dmg` | **0/52** | [View report →](https://www.virustotal.com/gui/file/1cbe707d5e190ac2563a28242395938ef483b071fcafd83aa15fc4f3d3b37197) |
| macOS (Intel) | `Lucense-1.67.2-macos-x64.dmg` | **0/37** | [View report →](https://www.virustotal.com/gui/file/8b3da827a644a8770ba144a1693ed6f1625264f87f081916c4a21387fcc8f8b4) |
| Linux (Debian/Ubuntu) | `lucense_1.67.2_amd64.deb` | **0/47** | [View report →](https://www.virustotal.com/gui/file/7d6383bf32cac40cc9b5f2e19f51b26f2e9340cb3573471ef0373993d2030e22) |
| Android (arm64-v8a) | `lucense-arm64-v8a-release.apk` | **0/66** | [View report →](https://www.virustotal.com/gui/file/9203f276e9112999899fcd6b1524c2fe4e92f01e3ed069c162cf7a9ffb011475) |

*\*`Lucense-1.67.2-Setup.exe` triggers a single generic heuristic (`Avira: TR/Crypt.OPACK.Gen`) common to unsigned self-extracting installer wrappers; the exact MSI payload inside it (`Lucense-1.67.2.msi`) scores **0/46**. See [Security & Privacy in the Wiki](https://ethan-lucent.github.io/Lucense/wiki/#security-privacy) and [SHA256SUMS verification](SECURITY.md).*

---

## Companion App: Lucense Mixer

Need to edit voice recordings, stitch sound effects, or mix & master stems exported from Lucense's AI Stem Splitter? Check out **[Lucense Mixer](https://ethan-lucent.github.io/Lucense-Mixer/)** — a free, open-source companion studio for **Windows** and **Linux**:

- **Premiere-Style Voice & FX Timeline:** Sample-accurate multi-track editing with Razor (`C`), edge trimming, fade curves, magnetic snap, ripple delete, markers, and 60-step undo/redo.
- **Built-in SFX & Ambient Noise Bin (16 sounds):** One-click stitch transitions (*Whoosh*, *Riser*, *Tape Stop*, *Sub Boom*, *Chime*), ambient beds (*Vinyl Crackle*, *Soft Rain*, *Room Tone*, *Tape Hiss*, *Wind*), and voice SFX (*Censor Beep*, *Shutter*, *Pop*, *Heartbeat*) directly at the playhead.
- **Voice Cleanup & Essential Sound Auto-Ducking:** Noise Gate, De-Esser, Radio/Telephone/Broadcast character FX, and automatic music ducking under speech (ported from [FilmCraft](https://github.com/storytold/filmcraft)).
- **One-Click Auto-Balance & Auto-Master:** ITU-R BS.1770-4 LUFS metering, 4× True Peak limiter, and 24-bit WAV / FLAC / MP3 320 kbps export across 12 Lucense themes.

**[Open Lucense Mixer Website →](https://ethan-lucent.github.io/Lucense-Mixer/)** &nbsp;·&nbsp; **[View Source & Releases on GitHub →](https://github.com/Ethan-Lucent/Lucense-Mixer)**

---

## Building

Requires **JDK 17–21** (Gradle `8.9`) and, for Android, the Android SDK (`tools/fetch-deps.sh` can vendor one locally).

```bash
# Fetch bundled desktop tools (~200 MB, not committed to git)
bash tools/fetch-tools.sh              # Windows
bash tools/fetch-tools.sh linux        # Linux
bash tools/fetch-tools.sh macos-arm64  # macOS (Apple Silicon)
bash tools/fetch-tools.sh macos-x64    # macOS (Intel)

# Windows packages (app image with AppCDS class archive, MSI, and Setup.exe)
bash tools/build.sh :desktop:createDistributable
bash tools/build.sh :desktop:packageSetup

# Linux packages (.deb, .rpm, Arch .pkg.tar.zst, portable .tar.gz, delta updater zip + manifest)
bash tools/release-linux.sh

# Android signed release APKs + SHA256SUMS-android (sequential build, ZIP & signature checks)
bash tools/release-android.sh

# Desktop & shared tests
bash tools/build.sh :shared:test :desktop:test
```

Version numbers are driven from `lucenseVersion` in [`gradle.properties`](gradle.properties).

---

## Bundled Tools, AI Models & Third-Party Licences

Desktop builds bundle unmodified upstream binaries so downloading, conversion, and repair work out of the box:

| Tool | Licence | Purpose |
|---|---|---|
| [yt-dlp](https://github.com/yt-dlp/yt-dlp) | Unlicense | Media downloading and link resolution |
| [FFmpeg](https://github.com/yt-dlp/FFmpeg-Builds) | **GPL-3.0** | Audio conversion, trimming, video audio extraction, Telegram header repair |
| [spotdl](https://github.com/spotDL/spotify-downloader) | MIT | Fallback matcher for Spotify links |
| [QuickJS-NG](https://github.com/quickjs-ng/quickjs) | MIT | JavaScript engine used by `yt-dlp` (accelerated by [`lucense_solver.py`](desktop/src/main/resources/yt-dlp/lucense_solver.py)) |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) | MIT | Local CPU/GPU AI stem separation (`SCNet Base` MIT, `MDX-Net Inst HQ4` MIT, `BS-RoFormer-SW` MIT, `StemgenRT` CC-BY-NC-SA-4.0 non-commercial) |

> **GPL-3.0 Notice:** Desktop packages redistribute an unmodified upstream **GPL-3.0** FFmpeg binary. If you redistribute Lucense installers or archives, that binary remains subject to the GPL-3.0 (source available at the upstream link).

### Notable Open-Source Libraries & Credits
- **Core UI & runtime:** Compose Multiplatform / Jetpack Compose & Skiko (Apache-2.0), Kotlin & Coroutines (Apache-2.0), AndroidX Media3 & Room (Apache-2.0), Coil (Apache-2.0).
- **Audio & tags:** [JAudioTagger](https://bitbucket.org/ijabz/jaudiotagger) (LGPL-2.1), MP3SPI / VorbisSPI / JFLAC (LGPL-2.1), [sqlite-jdbc](https://github.com/xerial/sqlite-jdbc) (Apache-2.0).
- **Desktop integration:** [JNA](https://github.com/java-native-access/jna) (Apache-2.0 / LGPL-2.1), [dbus-java](https://github.com/hypfvieh/dbus-java) (MIT).
- **Design & feature inspiration:** **[Riff](https://github.com/rootscripts/riff)** by **rootscripts** (MIT, © 2026 rootscripts) inspired distortion, download formats, playlist link import, fullscreen/translated/timed lyrics, cover-derived accents, trimming, and streaming. **[Lucent Audio](https://github.com/joshuadav86/Lucid)** by **Joshua Davidson** (MIT) inspired the Ultraviolet, Emerald, Velvet, Ember, and Ivory theme families and the Enso, Eclipse, Hex Grid, and Neon Horizon reactive shaders. Colour schemes also credit Radix Colors, Catppuccin, Dracula, Tokyo Night, Rosé Pine, Nord, Gruvbox, Everforest, Solarized, One, and Ayu (full measurements in [docs/THEMES.md](docs/THEMES.md)).
- **Artwork:** The Lucense cat logo and icon were drawn by **Stillinthedesert** ([@Stillinthedesert](https://t.me/Stillinthedesert) on Telegram, [@zeto0_2](https://www.tiktok.com/@zeto0_2) on TikTok).

---

## Contact & Licence

- **Telegram:** [@Eth4wn](https://t.me/Eth4wn)
- **Licence:** MIT — see [LICENSE](LICENSE). Bundled binaries and third-party libraries retain their own licences listed above.

Made by lucent.
