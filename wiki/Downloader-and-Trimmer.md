# Downloader & Lossless Waveform Trimmer

Lucense ships its entire download and trimming toolchain bundled right inside desktop releases — nothing external to install.

---

## Built-in Downloader

Four unmodified upstream CLI tools ship with Lucense:

| Tool | Purpose |
|---|---|
| **`yt-dlp`** | Media downloading and link resolution (has a dedicated **`Update yt-dlp`** button since sites change extractors frequently). |
| **`ffmpeg`** | Audio conversion, cover embedding, lossless stream cutting, Telegram header repair (`GPL-3.0`). |
| **`spotdl`** | Fallback matcher for Spotify links. |
| **`QuickJS` (`qjs`)** | Fast JavaScript engine used by `yt-dlp` for YouTube's challenges. |

### Supported Links & Options
- **Direct downloads:** YouTube, SoundCloud, Bandcamp.
- **Metadata + match downloads:** Spotify, Apple Music, Deezer (Spotify's own audio is DRM-protected; Lucense reads track names/lengths and fetches matching recordings via `yt-dlp` with `spotdl` fallback — Lucense does **not** bypass DRM).
- **Duplicate skipping:** Tracks already in your library are skipped automatically.
- **Formats:** `As sent`, `MP3`, `M4A`, `Opus`, `OGG`, `FLAC`, `WAV`.
- **Quality:** `High`, `Medium` (~192 kbps), `Low`.
- **Embed cover art:** Crops a clean square from the thumbnail and embeds it.
- **Cut non-music parts (SponsorBlock):** Removes spoken intros, outros, and skits marked by SponsorBlock listeners.
- **Download the whole playlist:** Toggle on/off for playlist URLs.
- **Optional YouTube sign-in:** If YouTube asks *"confirm you're not a bot"* (common on VPNs), choose `Sign in here`, copy cookies from `Firefox`, `Chrome`, `Edge`, `Brave`, `Opera`, `Vivaldi`, or load a `cookies.txt`. Cookies stay strictly on your machine (`0600` permissions on Linux). Using a spare account is recommended for heavy downloading.

---

## Lossless Waveform Trimmer

Right-click any song and choose **Trim** to open the interactive waveform editor.

- **Lossless stream cut** — Cuts without re-encoding so original quality is untouched and edits finish almost instantly. Your original file stays untouched (**Save as new song**).
- **Keep selection / Cut out** — Toggle between keeping the highlighted region or removing the middle section.
- **Zoom (`1×`, `2×`, `4×`, `8×`)** and **click waveform to listen** / drag handles or sweep to select.
- **Trim silence** — Automatically snaps away leading and trailing silence.
- **Preview helpers:** `Play cut`, `Hear the end`, `Play full`, `Reset`.
- **Bake active effects & stem splitter** — Optional checkbox to render your current Effects panel & Stem Splitter mix directly into the trimmed output file.

### Trimmer Shortcuts

| Key | Action |
|---|---|
| `Space` | Play / pause preview |
| `[` / `]` | Set selection start / end at playhead |
| `←` / `→` | Step ±0.1 s (`Shift` + arrow for ±1 s) |
| `Enter` | Save trimmed song |
| `Esc` | Close trimmer |
