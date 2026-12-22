# LAN Sync & Listening Party

Lucense keeps your devices in sync over your **own local Wi-Fi network** — zero cloud servers, zero accounts, zero uploads to third-party databases.

---

## Private Wi-Fi LAN Sync

Sync **playlists, favourites, ratings, and play counts** directly between:
- **PC ↔ Android**
- **PC ↔ PC** (with automatic playlist merging)

### How to Use
1. Open **Settings → LAN Sync** (or the LAN Sync card) on the host device and start a session.
2. A temporary **6-digit PIN** and local address appear strictly while enabled.
3. On the second device (same Wi-Fi network), enter the host address and 6-digit PIN to sync.
4. Close the session when finished — the temporary local endpoint shuts down immediately.

---

## Listening Party

Host a synchronized playback session with friends on your local network so everyone hears the same track at the same timestamp in real time.

- Runs strictly peer-to-peer / local LAN while active.
- No account creation or cloud room limits.

---

## Troubleshooting

- Ensure both devices are on the **same Wi-Fi subnet** (guest Wi-Fi networks often enable AP/client isolation).
- On Windows, allow Lucense on **Private networks** when Windows Defender Firewall prompts.
- On Linux (`ufw` / `firewalld`), temporarily allow the LAN Sync port shown in the app on your local subnet.
