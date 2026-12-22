# Library, Identify & Messy Library Cleanup

Lucense watches your existing music folders live **without copying or reorganising your files** unless you ask it to.

---

## Folder Library & Search Grammar

- **Live folder watching (Desktop)** and **Downloads scanner + SAF watched folders (Android)**.
- **Sorting & views:** `Songs`, `Albums`, `Artists`, `Playlists`, plus sort pills for `Artist`, `Title`, `Album`, `Duration`, `Times played`, `Time listened`, `Date added`, `Rating`, `Year`, and `Favourites`.
- **Recent query pills:** Click previous searches right below the segmented control to jump back instantly.
- **Accent-insensitive search & filter grammar:**

| Filter | Example | Matches |
|---|---|---|
| `artist:` | `artist:arctic` | Artist contains "arctic" |
| `album:` | `album:am` | Album contains "am" |
| `rating:` | `rating:4+` | Tracks rated 4 stars or higher |
| `year:` | `year:2024` | Released in 2024 |
| `added:` | `added:30d` | Added within the last 30 days |
| `fav:` | `fav:true` | Favourited tracks |

- **Smart playlists, genre lists, Made for you**, and **plain-text playlist export/import**.
- **Album & artist pages** with custom drag-to-reorder track order.
- **Drag-and-drop export (Linux/Desktop):** Drag tracks straight out of Lucense into apps like Discord or Flatpak Telegram.

---

## Identify Anything (7 Catalogues + Shazam)

Open the **Identify** page to track down unknown MP3s, voice notes, or screen recordings — **no API keys required**:

- **Name mode** — Queries **iTunes, Deezer, MusicBrainz, Audius, Internet Archive, YouTube, and Genius** simultaneously. Either box (Artist or Song) works on its own.
- **Lyrics mode** — Search by a remembered line of lyrics (Genius / NetEase).
- **Link mode** — Paste a track or playlist URL to resolve metadata.
- **YouTube mode** — Match against YouTube music metadata.
- **Identify by sound / file (Shazam fingerprinting)** — Right-click any library track or click *Identify a file…*. Compact acoustic frequency peaks are computed **locally**; raw audio never leaves your device.

---

## Tidy Up Messy Libraries

Click **Tidy up** in the Library header to run bulk maintenance tools:

- **Acoustic duplicate finder** — Fingerprints audio to catch duplicates even when filenames, tags, or bitrates differ.
- **Telegram header repair** — Fixes broken headers/metadata on audio saved from Telegram using bundled FFmpeg.
- **Bulk Fix & Metadata Enrichment** — Batch-repair titles, artists, albums, folder-tree names, square album covers, and synced lyrics.
- **One-click Revert** — Restores original file tags whenever you want to undo a metadata edit.
- **Full-State `.zip` Backups** — Export and restore playlists, ratings, stats, and settings with automatic **missing-song relinking** if you move folders or switch computers.
