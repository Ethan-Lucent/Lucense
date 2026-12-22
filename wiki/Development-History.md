# Development History

From a solo late-night experiment to a 4-platform open-source audio studio — **458+ commits** and **99 tagged releases** in just over three months.

Built and maintained by **Ethan Lucent**, a solo 18-year-old self-taught Persian developer with no formal academic tech education, funding costs out of pocket.

---

## Timeline

### September 2026 — Origins as *Resonate*
- **2026-09-10 (`6baf58c`):** First commit — *Resonate: an offline-first music player for Android and Windows*. Followed the same day by split Artist/Song search, whole-window theming, multi-select zip-and-ship, and unified installer versioning (`v1.2.0` → `v1.3.0`).
- **2026-09-11:** YouTube search with previews and MP3 downloads lands on both Android and Desktop (`v1.8.0` – `v1.14.0`).
- **2026-09-22 (`a495e45`):** First two light themes and an *Up next* panel arrive.
- **2026-09-23 (`0c98017`, `94a6526`):** **Resonate is renamed to Lucense**, debuting the cat logo drawn by **Stillinthedesert** and OS file-open integration for music files.

### October 2026 — Parity, Discovery & Linux Port
- **2026-10-02 (`11b4142`, PR #5):** Android catches up with Windows, plus **acoustic duplicate detection** (*duplicates found by ear*).
- **2026-10-04 (PR #7):** **Discover** expands into a ~2,200-genre MusicBrainz map with previews and charts.
- **2026-10-24 (`1e34b5b`, `ef3e518`, `15663a0`):** Playlist link import (Spotify, Apple Music, YouTube, SoundCloud — inspired by **Riff**), first **Liquid Glass** frameless rounded window on Windows, and *Your YouTube* feed.
- **2026-10-26 (`v1.53.0`):** **Linux Desktop port** arrives with `.deb` / `.rpm` packaging, MPRIS controls, and Ubuntu CI smoke testing, alongside the custom Lucense-styled Windows `Setup.exe` installer.

### November 2026 — Audio Craft, 19 Themes & LAN Sync
- **2026-11-03–04:** Album/artist pages, custom track order, tray & mini player, drag-out songs, translations kept locally, and pinned Android release signing checks.
- **2026-11-24–25 (`v1.56.2`–`v1.56.4`):** Live slider DSP on Linux, **48 kHz PipeWire** output matching, dock icon & Flatpak Telegram/Discord drag-and-drop fixes, **lossless waveform trimmer with baked effects**, and Linux window snapping.
- **2026-11-27–28 (`v1.58.1`):** **AppCDS class archive** (~0.8 s faster Linux boot), 19 WCAG-balanced theme families (`docs/THEMES.md`), Weather on Moods, parallel lyrics fetcher with circuit breaker, and Dependabot security updates.
- **2026-11-29 (`v1.59.2`–`v1.59.5`):** Scoped **Hybrid Liquid Glass** SkSL refractive lens, Lucent Audio themes & shaders (Enso, Eclipse, Hex Grid, Neon Horizon), **Wi-Fi LAN Sync** (PC ↔ Android & PC ↔ PC), **Windows SMTC** overlay, **AutoEQ**, dedicated 4096-bit Android release keystore, **Freeverb DSP**, sub-bass WSOLA, and 32-bit float audio.

### December 2026 — macOS, 6-Stem AI & Public Security Audits
- **2026-12-02 (`v1.59.10`–`v1.59.11`):** **Native macOS backend** ships for both **Apple Silicon (`arm64`) and Intel (`x64`)** with `liblucense-macos.dylib`, CoreML stem acceleration, DMG packaging, and Apple Music download fixes — completing full **4-platform coverage**.
- **2026-12-07 (`v1.60.0`):** **Listening Party** synchronized LAN playback & COSMIC Linux fullscreen lyrics fix.
- **2026-12-14 (`v1.61.0`):** **Arch Linux** `.pkg.tar.zst` package, KDE Plasma tray & mini player, complete `.zip` backups with song relinking, and Windows D3D12 fix.
- **2026-12-15 (`v1.63.0`–`v1.65.2`):** Obsidian Android UI redesign, festive seasonal Christmas theme & auto-snow backdrop, Shazam bulk pacing/backoff, and native Linux file chooser fix.
- **2026-12-21 (`v1.67.0`–`v1.67.1`):** **6-stem AI separation** (`BS-RoFormer-SW`, `HTDemucs 6s`, live CPU `StemgenRT`), GNOME drag-and-drop & macOS x64 ONNX fixes, and self-contained **Windows CUDA 12.9 + cuDNN 9.29** auto-installer.
- **2026-12-22 (`v1.67.2`):** Fixed Windows Registry-first GPU detection & unclipped Settings GPU card, hardened resumable Android APK self-updater, launch-time optimizations, redesigned GitHub Pages around real screenshots & 19 live themes, and launched public **OpenSSF Scorecard (`8.0/10`, 12 checks at `10/10`)**, **OpenSSF Best Practices Passing badge**, **CodeQL**, **Trivy**, **OSV-Scanner**, **Gitleaks**, **Atheris/ClusterFuzzLite fuzzing**, **SLSA Provenance**, and **VirusTotal `v1.67.2` 70+ AV scans**.

---

## Credits & Inspirations

- **[Riff](https://github.com/rootscripts/riff)** (MIT) — inspired distortion, download formats, playlist link import, fullscreen/translated/timed lyrics, cover-derived accents, trimming, and streaming.
- **[Lucent Audio](https://github.com/joshuadav86/Lucid)** (MIT) — inspired the Ultraviolet, Emerald, Velvet, Ember, and Ivory theme families plus the Enso, Eclipse, Hex Grid, and Neon Horizon reactive shaders.
- **Colour schemes:** Radix Colors, Catppuccin, Dracula, Tokyo Night, Rosé Pine, Nord, Gruvbox, Everforest, Solarized, One, and Ayu.
- **Artwork:** Cat logo and app icon drawn by **Stillinthedesert** ([@Stillinthedesert](https://t.me/Stillinthedesert) / [@zeto0_2](https://www.tiktok.com/@zeto0_2)).
