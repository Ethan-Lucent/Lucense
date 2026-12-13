# Lucense

[![Latest Release](https://img.shields.io/github/v/release/Ethan-Lucent/Lucense?style=flat-square&color=7c3aed)](https://github.com/Ethan-Lucent/Lucense/releases/latest)
[![Website](https://img.shields.io/badge/website-ethan--lucent.github.io%2FLucense-22d3ee?style=flat-square)](https://ethan-lucent.github.io/Lucense/)
[![Platforms](https://img.shields.io/badge/platforms-Windows%20%7C%20Linux%20%7C%20Android-a78bfa?style=flat-square)](https://github.com/Ethan-Lucent/Lucense/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-22c55e?style=flat-square)](LICENSE)

**Lucense** is an **open-source, local-first cross-platform music player** for **Windows**, **Linux**, and **Android**, built with **Kotlin** and **Compose Multiplatform**. It combines a customizable **Hybrid Liquid Glass UI** and audio-reactive shaders with a music-grade real-time DSP engine, Shazam acoustic identification, synced & translated lyrics, and built-in `yt-dlp` downloads — with no account, no API keys, no telemetry, and no subscription.

- **Open source & local-first** — MIT-licensed, works directly on audio files you own, zero cloud lock-in
- **Cross-platform Kotlin architecture** — shared JVM core (`shared/`) powering Windows, Linux (Compose Multiplatform / Skiko), and Android (Jetpack Compose / Media3)
- **Hybrid Liquid Glass UI & 19 theme families** — refractive optical glass surfaces, dynamic cover-derived accents, custom wallpapers, and SkSL/AGSL audio-reactive backdrops
- **Music-grade audio engine** — gapless playback, crossfade, ReplayGain/R128 loudness levelling, WSOLA + Kaiser-sinc speed/pitch presets, 10-band EQ + AutoEQ, simultaneous multi-device output, and Windows SMTC / Linux MPRIS media controls
- **Identify, discover & sync** — Shazam peak fingerprinting, 2,200+ MusicBrainz genres, synced LRC + inline translation, `yt-dlp`/`spotdl` downloads, and local Wi-Fi LAN Sync

**[Visit the Website →](https://ethan-lucent.github.io/Lucense/)** &nbsp;·&nbsp; **[Download Latest Release →](https://github.com/Ethan-Lucent/Lucense/releases/latest)** &nbsp;·&nbsp; **GitHub:** [github.com/Ethan-Lucent/Lucense](https://github.com/Ethan-Lucent/Lucense)

> **Platform status:** **Windows** and **Linux** are full desktop releases with 1:1 visual and DPI scaling parity. **Android** ships signed APKs (`universal`, `arm64-v8a`, `armeabi-v7a`) with Liquid Glass library rows, WSOLA/Kaiser-sinc Slowed DSP, Downloads scanning, LAN Sync, and Android Auto, and continues to evolve alongside desktop.

---

## Feature & Use-Case Map

```mermaid
flowchart LR
    subgraph IN["1. Bring Music In"]
        A1["Local Folders\n(Live Watch · Never Copied)"]
        A2["Downloads\n(yt-dlp · spotdl · Playlists)"]
        A3["Playlist Import\n(Spotify · Apple · YT · SoundCloud)"]
        A4["Telegram Share\n(Android WIP)"]
    end

    subgraph ORG["2. Clean & Organise"]
        B1["Identify Anything\n(Name · Lyrics · File · Link)"]
        B2["Bulk Tools & Fix\n(Tags · Covers · Lyrics · Repair)"]
        B3["Acoustic Duplicates\n(Audio Fingerprinting)"]
        B4["Smart Lists & Search\n(Filters · Ratings · Moods)"]
    end

    subgraph PLAY["3. Listen & Shape Sound"]
        C1["Gapless + Crossfade\n& ReplayGain / R128 Levelling"]
        C2["Live DSP Chain + AutoEQ\n(Speed · Pitch · 10-Band EQ · Bypass)"]
        C3["Multi-Device Output,\nHotplug Policy & Game Ducking"]
        C4["Lossless Trimmer\n& A-B Loop"]
    end

    subgraph EXP["4. Experience & Explore"]
        D1["Discover & Scrobbling\n(2,200+ Genres · Last.fm · ListenBrainz)"]
        D2["Synced Lyrics & LAN Sync\n(Translation · Wi-Fi PC ↔ Phone Sync)"]
        D3["Hybrid Liquid Glass & 19 Themes\n(Refractive Lens · Reactive Shaders)"]
        D4["OS Compatibility Layer\n(Tray · Windows SMTC · MPRIS · Android Auto)"]
    end

    IN --> ORG --> PLAY --> EXP
```

---

## Platform & Feature Matrix

> **Legend:** `✅` Available &nbsp;|&nbsp; `🚧` Work in progress &nbsp;|&nbsp; `—` Platform-specific / not applicable

### Playback & Audio Engine
| Feature / Use Case | Windows | Linux | Android *(WIP)* |
|---|:---:|:---:|:---:|
| Gapless playback & configurable crossfade (2–12 s) | ✅ | ✅ | 🚧 |
| Loudness levelling (measured + standard ReplayGain & Opus R128 tags) | ✅ | ✅ | 🚧 |
| Real-time DSP: speed, pitch, 10-band EQ, AutoEQ headphone profiles, DSP bypass, reverb, distortion, lo-fi, 8D | ✅ | ✅ | 🚧 |
| Per-song remembered effect presets | ✅ | ✅ | 🚧 |
| Simultaneous multi-device audio output (sample-locked) | ✅ | ✅ | 🚧 *(experimental)* |
| Audio device connect/disconnect policy (Bluetooth, USB DAC, headphones, HDMI) & stall recovery | ✅ | ✅ | 🚧 |
| Automatic output sample-rate matching (e.g. 48 kHz PipeWire) & signal-chain clipping counter | ✅ | ✅ | 🚧 |
| A-B loop repeat & lossless waveform trimmer (with optional baked FX) | ✅ | ✅ | — |
| Sleep timer (15–90 min or end of song, smooth fade-out) | ✅ | ✅ | 🚧 |
| Editable "Up next" queue, shuffle, repeat, resume on restart | ✅ | ✅ | 🚧 |

### Library, Search & Tidying
| Feature / Use Case | Windows | Linux | Android *(WIP)* |
|---|:---:|:---:|:---:|
| Folder library with live file watching (Desktop) / Downloads storage scanner & SAF watched folders (Android) | ✅ | ✅ | 🚧 |
| Telegram & URL share-to-library / share-to-downloader workflow | — | — | 🚧 |
| Accent-insensitive search & filter grammar (`artist:`, `rating:4+`, `year:`, `added:30d`, `fav:`) | ✅ | ✅ | 🚧 |
| Smart playlists, genre lists, Made for you, & plain-text export/import | ✅ | ✅ | 🚧 |
| Album & artist pages with custom drag-to-reorder track order | ✅ | ✅ | 🚧 |
| Acoustic duplicate finder (audio fingerprinting, catches mismatched names/bitrates) | ✅ | ✅ | 🚧 |
| Bulk tools & selective Fix (tags, covers, lyrics, folder-tree names, Telegram header repair) | ✅ | ✅ | 🚧 |
| One-click Revert to original file tags, full-state backups (`.zip` with stats, settings, queue, wallpaper & missing-song relinking), & local Wi-Fi LAN Sync | ✅ | ✅ | 🚧 |

### Identify, Discover, Stream & Download
| Feature / Use Case | Windows | Linux | Android *(WIP)* |
|---|:---:|:---:|:---:|
| Identify by name (7 catalogues), lyrics (Genius/NetEase), audio/video file (Shazam peaks), or URL | ✅ | ✅ | 🚧 |
| Discover map: ~2,200 MusicBrainz genres, Deezer previews, charts, new releases, similar artists | ✅ | ✅ | 🚧 |
| "Your YouTube" personalised feed & Mixes (optional sign-in) | ✅ | ✅ | — |
| Downloads via `yt-dlp` / `spotdl` (MP3, M4A, Opus, OGG, FLAC, WAV) + SponsorBlock cut | ✅ | ✅ | 🚧 |
| Playlist link import (Spotify, Apple Music, YouTube, SoundCloud — no account needed) | ✅ | ✅ | 🚧 |
| Online streaming & instant corner preview player | ✅ | ✅ | 🚧 |
| Optional YouTube sign-in (isolated browser window, browser copy, or `cookies.txt`) & custom proxy | ✅ | ✅ | 🚧 |
| Weather-based Moods (Open-Meteo affinity scoring) & listening Stats | ✅ | ✅ | 🚧 |

### Lyrics, Visuals & Desktop Integrations
| Feature / Use Case | Windows | Linux | Android *(WIP)* |
|---|:---:|:---:|:---:|
| Synced LRC & plain lyrics (LRCLIB, NetEase, lyrics.ovh, Genius) + per-song timing offset | ✅ | ✅ | 🚧 |
| Inline line-by-line lyrics translation (cached locally) & fullscreen karaoke view | ✅ | ✅ | 🚧 |
| Detached always-accessible lyrics window | ✅ | ✅ | — |
| 19 dark/light theme families (Radix, Catppuccin, Dracula, Tokyo Night, Nord, Lucent Audio, etc.) + Custom editor | ✅ | ✅ | 🚧 |
| Dynamic accent colours extracted from playing cover art | ✅ | ✅ | 🚧 |
| Scoped Hybrid Liquid Glass (cached backdrop frosting + SkSL/AGSL refractive optical lens & sheen) | ✅ | ✅ | 🚧 *(MiniPlayer)* |
| Custom wallpaper & animated backdrops (Stars, Aurora, Fireflies, Snow, Waves, Reactive Ball/Bars/Enso/Eclipse/Hex Grid/Neon Horizon; optional unfocused when-visible animation) | ✅ | ✅ | 🚧 |
| Custom frameless window with native OS drag/resize/snap, generous hitboxes & 1:1 DPI scaling | ✅ | ✅ | — |
| Mini player (with KDE Plasma / Wayland EWMH stacking & drag), StatusNotifier + AWT tray playback, fast single-instance handoff, drag songs out | ✅ | ✅ | — |
| Global keyboard shortcuts, Command Palette (`Ctrl+K`), media keys, Windows SMTC overlay & Linux MPRIS (+ notification pause guard) | ✅ | ✅ | — |
| System Compatibility Layer & System Health diagnostics (plus Android Auto, Home Screen widget & OEM battery guidance) | ✅ | ✅ | 🚧 |
| Game-ducking global hotkey (`RegisterHotKey`) & Explorer *Open with* | ✅ | — | — |
| Discord Rich Presence (local IPC) & optional Last.fm / ListenBrainz scrobbling | ✅ | ✅ | — |
| Delta in-app updater (downloads only changed files from GitHub Releases) | ✅ | ✅ | — |

---

## Install

| Platform | Package | Requirements |
|---|---|---|
| **Windows** | `Lucense-<version>-Setup.exe` (or `.msi` / portable `.zip`) | Windows 10 or 11 (64-bit). Java runtime, `yt-dlp`, `ffmpeg`, `qjs`, and `spotdl` are bundled — nothing else to install. |
| **Linux** | `lucense_<version>_amd64.deb`, `lucense-<version>-1.x86_64.rpm`, `lucense-<version>-1-x86_64.pkg.tar.zst`, or `Lucense-<version>-linux-x64.tar.gz` | 64-bit desktop Linux (Arch / CachyOS / EndeavourOS / Manjaro, Ubuntu 22.04+, Debian 12+, Fedora, Pop!_OS, etc.). Runtime and tools bundled. |
| **Android *(WIP)*** | `Lucense-<version>.apk` *(work in progress)* | Android 7.0+ (API 24+). Universal APK or per-ABI builds (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`). |

- **Windows SmartScreen:** releases are currently unsigned, so Windows may show *Windows protected your PC*. Choose **More info → Run anyway**. Upgrades replace your previous install while preserving your library, playlists, ratings, and history.
- **Linux desktop integration:** `.deb`, `.rpm`, and Arch `.pkg.tar.zst` install Lucense into your application menu and *Open with* audio handlers, integrate with MPRIS media controls and KDE Plasma StatusNotifierItem tray, and match Windows element scaling 1:1 across fractional DPI displays (`125%`, `150%`, `175%`, `200%`). On Arch-based distros (Arch, CachyOS, EndeavourOS, Manjaro), install via `sudo pacman -U lucense-<version>-1-x86_64.pkg.tar.zst` or build from `packaging/arch/` (`makepkg -si`). The `.tar.gz` runs directly from `Lucense/bin/Lucense`.
- **In-app delta updates:** Lucense checks GitHub Releases and updates in place by downloading only changed files over HTTPS with SHA-256 verification (**Settings → About → Updates**). See [docs/UPDATES.md](docs/UPDATES.md).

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
shared/    Pure JVM core — providers, Shazam fingerprinting, match ranker, search grammar, weather affinity, LRC parser
desktop/   Windows & Linux app — Compose Multiplatform (Skiko), Java Sound DSP engine, SQLite JDBC, MPRIS/Win32 integrations
app/       Android app (WIP) — Jetpack Compose, Media3/ExoPlayer, Room, Telegram share receiver
installer/ Custom Windows Setup.exe wrapper (WPF/.NET) carrying the MSI
```

Everything that decides *what a song is* — relevance ranking, acoustic duplicate fingerprints, search/smart-list grammar, lyrics search terms, weather affinity, and update comparison — lives in `shared/`, so desktop and Android stay consistent by construction.

---

## Privacy, Network & Security Disclosures

Lucense is **local-first**: there is no telemetry, analytics, crash reporting server, or Lucense account. Network requests only happen for features you use:

- **Metadata, covers & lyrics:** sends track title/artist/album queries to the enabled third-party catalogues (iTunes, Deezer, MusicBrainz, Audius, Internet Archive, YouTube, Genius, LRCLIB, NetEase, lyrics.ovh). Individual lyrics and cover services can be disabled in Settings.
- **Audio identification:** fingerprinting runs locally; only compact frequency peaks leave the device to Shazam's endpoint (never raw audio).
- **Lyrics translation:** sends lyric text to Google Translate when you press *Translate*; translations are cached locally so repeat plays make no request.
- **Weather / Moods:** fetches city-level weather from Open-Meteo over HTTPS using either a city you pick or an HTTPS IP geolocation lookup (`get.geojs.io` / `ipwho.is`).
- **YouTube sign-in (optional):** sign-in cookies stay strictly on your device in Lucense's data folder (`0600` owner-only permissions on Linux) and are only passed to `yt-dlp` / `spotdl` for downloads and *Your YouTube*. YouTube may flag accounts that download heavily; a spare account is recommended.
- **Discord Rich Presence & optional scrobbling:** Discord communicates strictly over the local IPC pipe/socket; Last.fm and ListenBrainz scrobbling are off by default and only contact their APIs if you sign in or provide a token in Settings.
- **Local Wi-Fi LAN Sync:** runs an opt-in, ephemeral 6-digit PIN HTTP endpoint strictly on your local network while enabled in Settings — no cloud account or external server.
- **Updates:** queries `https://api.github.com/repos/Ethan-Lucent/Lucense/releases` and verifies downloaded files against SHA-256 hashes over HTTPS. Release binaries and manifests are not yet cryptographically code-signed.
- **DRM notice:** Lucense does not bypass DRM. Encrypted services (Apple Music, Deezer, NetEase) are used for metadata/previews only; Spotify track, album, and playlist links read public track metadata and fetch matching recordings from YouTube via `yt-dlp` (with `spotdl` as fallback). Users are responsible for complying with the terms of third-party services and applicable copyright law.
- **Reporting security issues:** please see [SECURITY.md](SECURITY.md) for private disclosure instructions.

---

## Building

Requires **JDK 17–21** (Gradle `8.9`) and, for Android, the Android SDK (`tools/fetch-deps.sh` can vendor one locally).

```bash
# Fetch bundled desktop tools (~200 MB, not committed to git)
bash tools/fetch-tools.sh          # Windows
bash tools/fetch-tools.sh linux    # Linux

# Windows packages (app image with AppCDS class archive, MSI, and Setup.exe)
bash tools/build.sh :desktop:createDistributable
bash tools/build.sh :desktop:packageSetup

# Linux packages (.deb, .rpm, portable .tar.gz, delta updater zip + manifest)
bash tools/release-linux.sh

# Desktop tests
bash tools/build.sh :desktop:test

# Android (WIP)
bash tools/build.sh :app:assembleRelease
```

Version numbers are driven from `lucenseVersion` in [`gradle.properties`](gradle.properties).

---

## Bundled Tools & Third-Party Licences

Desktop builds (Windows and Linux) bundle unmodified upstream binaries so downloading, conversion, and repair work out of the box:

| Tool | Licence | Purpose |
|---|---|---|
| [yt-dlp](https://github.com/yt-dlp/yt-dlp) | Unlicense | Media downloading and link resolution |
| [FFmpeg](https://github.com/yt-dlp/FFmpeg-Builds) | **GPL-3.0** | Audio conversion, trimming, video audio extraction, Telegram header repair |
| [spotdl](https://github.com/spotDL/spotify-downloader) | MIT | Fallback matcher for Spotify links |
| [QuickJS-NG](https://github.com/quickjs-ng/quickjs) | MIT | JavaScript engine used by `yt-dlp` (accelerated by [`lucense_solver.py`](desktop/src/main/resources/yt-dlp/lucense_solver.py)) |

> **GPL-3.0 Notice:** Windows and Linux packages redistribute an unmodified upstream **GPL-3.0** FFmpeg binary from [yt-dlp/FFmpeg-Builds](https://github.com/yt-dlp/FFmpeg-Builds). If you redistribute Lucense installers or archives, that binary remains subject to the GPL-3.0 (source available at the upstream link).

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
