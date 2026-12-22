# Playback & DSP

Lucense uses a 32-bit float audio pipeline designed to sound clean whether you want bit-transparent listening or real-time creative sound shaping.

---

## Formats & Gapless Engine

- **Supported formats:** `FLAC`, `Opus`, `MP3`, `M4A`, `OGG`, `WAV`.
- **True gapless playback** with seamless track transitions and configurable **2–12 second crossfade**.
- **Loudness levelling:** Reads standard `ReplayGain` and `Opus R128` tags plus measured loudness so tracks play at a consistent volume without clipping.
- **Signal-chain clipping counter** to monitor peak headroom when stacking EQ and effects.
- **Automatic output sample-rate matching** (e.g. matching **48 kHz on PipeWire** instead of forcing 44.1 kHz).
- **Simultaneous multi-device output** (sample-locked on Desktop; experimental on Android).
- **Audio device hotplug policy:** Control behavior on Bluetooth, USB DAC, headphone, and HDMI connect/disconnect events with automatic stall recovery.

---

## Real-Time Effects & DSP

Open the right-hand **Effects** panel on Desktop (or the Effects sheet on Android). Every slider updates live while playing.

| Control | Description |
|---|---|
| **Bypass all DSP** | Skips speed, pitch, EQ, character FX, and reverb so decoded audio passes through untouched. |
| **Presets** | One-click `Normal`, `Slowed`, `Slowed + reverb`, `Sped up`, `Nightcore`, `Deep`, `Cavern`. |
| **Remember for this song** | Saves the active speed/pitch/FX preset specifically to the current track. |
| **Speed (`0.5× – 2.0×`)** | Independent tempo control powered by **WSOLA** (sub-bass aware) without shifting pitch. |
| **Pitch (`-12 – +12 st`)** | Independent pitch shift powered by **64-tap Kaiser-sinc** resampling. |
| **10-Band EQ + AutoEQ** | Full graphic equalizer with built-in **AutoEQ headphone compensation profiles**. |
| **Reverb** | Lush **Freeverb** room/hall ambience (used in `Slowed + reverb` and `Cavern`). |
| **Drive (Distortion)** | Harmonic grit with loudness compensation so it matches what went in. |
| **Lo-fi** | Bit-depth and sample-rate reduction inspired by vintage samplers. |
| **Tremolo** | Pulsing amplitude modulation (~5.5 Hz). |
| **8D Audio** | Smooth spatial panning movement around the listener. |

---

## Playback Utilities

- **A-B Loop Repeat** — Set exact start/end loop points (`L` on Desktop, or `A-B` in the transport bar).
- **Sleep Timer** — 15–90 minutes or *End of current song* with smooth fade-out.
- **Editable "Up Next" Queue** — Drag to reorder, shuffle, repeat (all / one / off), and automatic resume on restart.
- **Lossless Trimming with Baked FX** — Open any track in the [Lossless Waveform Trimmer](Downloader-and-Trimmer) and optionally bake your active DSP & stem settings into the exported track.
