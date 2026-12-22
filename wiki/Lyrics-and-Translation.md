# Lyrics & Translation

Lucense brings fast, synced karaoke lyrics and inline translation straight into playback with zero API keys required.

---

## Synced LRC Providers

Providers are queried **in parallel** with reused connections, consistent precedence, per-service pacing, and a built-in circuit breaker so slow providers never freeze lookups:

- **LRCLIB**
- **KuGou**
- **NetEase**
- **Genius**
- **QQ Music**
- **Musixmatch** *(optional)*

Individual lyrics providers can be disabled in Settings at any time.

---

## Features

- **Per-song timing offset** — Nudge lyrics earlier or later for specific tracks if an upload has a longer intro.
- **Inline line-by-line translation** — Sends lyric text to Google Translate only when you press *Translate*; translations are **cached locally** so repeat plays make zero network requests.
- **Detached lyrics window (Desktop)** — Keep synced lyrics open alongside any other app.
- **Fullscreen karaoke mode** — Large, legible synced lines paired with your active theme and audio-reactive shader backdrop.
- **Ignore-done overwrite** — Re-fetch lyrics for a track even if an older result was already saved.
