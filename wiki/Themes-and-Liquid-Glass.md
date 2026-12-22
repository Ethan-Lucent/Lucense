# Themes & Hybrid Liquid Glass

Every theme in Lucense Desktop is a **family** with both **dark** and **light** variants — recolouring the entire window, not just the buttons. All published schemes are mathematically verified against WCAG 2.1 contrast and CIELAB lightness-step rules by `ThemeBalanceTest.kt` (full measured tables in [`docs/THEMES.md`](https://github.com/Ethan-Lucent/Lucense/blob/master/docs/THEMES.md)).

---

## All 19 Theme Families

| Group | Families |
|---|---|
| **Radix-Balanced Defaults** | `Black` (fresh install default), `Slate`, `Ocean`, `Sunset` |
| **Published Developer Schemes** | `Catppuccin` (Mocha / Latte), `Dracula` (Dracula / Alucard), `Tokyo Night` (Night / Day), `Rosé Pine` (Main / Dawn), `Nord` (Nord / Snow Storm), `Gruvbox`, `Everforest`, `Solarized` (Dark / Light), `One` (One Dark / One Light), `Ayu` (Mirage / Light) |
| **Lucent Audio Originals** *(MIT)* | `Ultraviolet`, `Emerald`, `Velvet`, `Ember`, `Ivory` |
| **Extra** | `Custom` (in-app theme editor) · `Christmas` (optional automatic seasonal Evergreen & Holly in December through Jan 5) |

---

## Appearance Options

- **Dark / Light polarity** — Independently switch every family between dark and light variants.
- **Interface size** — `Small 90%`, `Normal 100%`, `Large 115%`, `Larger 130%`.
- **Take the accent from the song's cover** — Dynamically derives UI accents from the active track's album art (monochrome covers keep the theme's own accent).
- **Scoped Hybrid Liquid Glass** — Cached backdrop frosting combined with SkSL (Desktop) / AGSL (Android) refractive optical lens edges and sheen. Turn off anytime if you prefer sharper flat surfaces or lower GPU usage.
- **Custom wallpapers** — Place your own backdrop behind frosted panes.

---

## 11 Audio-Reactive Shaders

- `Stars`, `Aurora`, `Fireflies`, `Snow`, `Waves`
- `Reactive Ball` (seen in Library & Identify screenshots), `Bars`
- `Enso`, `Eclipse`, `Hex Grid`, `Neon Horizon` *(inspired by Lucent Audio, MIT)*

You can also disable unfocused backdrop animations in Settings to save GPU/battery when Lucense is behind another window.
