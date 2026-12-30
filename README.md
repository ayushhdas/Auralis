<div align="center">

<img src="docs/assets/hero-banner.jpg" alt="Auralis Hero Banner" width="100%" />

<br />

<img src="docs/assets/icon.png" alt="Auralis Icon" width="84" />

# Auralis

**A flagship-grade music & 4K Ambilight cinema player for Android.**
*Zero-copy 4K playback · Luminous synced lyrics · YouTube Music playlist sync · Zero telemetry.*

<p>
  <a href="https://github.com/ayushhdas/Auralis/releases/latest">
    <img src="https://img.shields.io/badge/Release-v7.1.1-ff2d55?style=for-the-badge&logo=android&logoColor=white" alt="Release v7.1.1" />
  </a>
  <a href="https://github.com/ayushhdas/Auralis/actions/workflows/android-ci.yml">
    <img src="https://github.com/ayushhdas/Auralis/actions/workflows/android-ci.yml/badge.svg" alt="Android CI" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-00d4ff?style=for-the-badge" alt="MIT License" />
  </a>
  <img src="https://img.shields.io/badge/Android-9.0%2B%20(API%2028–35)-3ddc84?style=for-the-badge&logo=android&logoColor=white" alt="Android 9.0+" />
  <img src="https://img.shields.io/badge/Kotlin-2.1.0-7f52ff?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin 2.1.0" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285f4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
</p>

<p>
  <a href="https://github.com/ayushhdas/Auralis/releases/latest"><strong>Download APK (v7.1.1)</strong></a>
  &nbsp;·&nbsp;
  <a href="#-features">Features</a>
  &nbsp;·&nbsp;
  <a href="#-ambilight-cinema-engine">Ambilight Engine</a>
  &nbsp;·&nbsp;
  <a href="#-verify-your-download">Verify APK</a>
  &nbsp;·&nbsp;
  <a href="#-build-from-source">Build from Source</a>
</p>

</div>

---

## Why Auralis?

Most media apps force a choice between a cluttered music client, a barebones local video player, or invasive trackers. **Auralis** brings local audio, online streaming, luminous Apple-style synced lyrics, YouTube Music playlists, and a real-time 4K Ambilight cinema player together inside a single cohesive **Jetpack Compose** experience — with **zero ads, zero analytics, and zero developer servers**.

| | |
| :--- | :--- |
| **Privacy-First** | Zero telemetry, zero analytics SDKs, no ads, and `usesCleartextTraffic="false"`. Optional YouTube Music sessions stay strictly on-device in Jetpack DataStore. |
| **4K Rock-Solid** | Zero-copy `SurfaceView` Hardware Composer rendering, 64 MB memory-capped Media3 buffers, decoder fallback, and async `HandlerThread` `PixelCopy` Ambilight. |
| **Phone & Tablet Native** | Responsive layouts adapting smoothly from compact phones (`3×3` Quick Dial) to portrait (`4×2`) and landscape (`5×2`) tablets with floating glass navigation. |
| **Open & Verifiable** | Complete Kotlin source, automated GitHub Actions CI, `24/24` unit tests passing, MIT licensed, and published APK SHA-256 checksums. |

---

## ✨ Features

### Music Experience & Audio Studio
- **Unified Local + Online Library** — Play local device audio alongside online streams seamlessly from a single queue.
- **512-Point Real-Time FFT Visualizer** — Live reactive spectrum driven by actual audio PCM data.
- **Built-In DSP Studio** — Custom audio processing controls with smooth state persistence.
- **Offline Downloads & Backups** — Hardened local backup/restore manager and Room database (schema v2 with verified `MIGRATION_1_2`).
- **Flagship Typography** — Bundled variable fonts (*Plus Jakarta Sans*, *Space Grotesk*, and *JetBrains Mono*) paired with adaptive & monochrome launcher icons.

### Luminous Synced Lyrics
- **Two-Pass Active-Line Bloom** — Inspired by *BetterLyrics*, *AMLL*, *SimpMusic*, and *Metrolist*. Sung words radiate a crisp dual-pass glow while keeping `0.dp` blur on the active line.
- **Accurate Luminance Hierarchy** — Neighboring lines dim cleanly (`0.38f` upcoming / `0.30f` past / `0.25f` / `0.15f`) so your eyes lock immediately onto the lyric being sung.
- **Effortless Scrubbing** — Dragging instantly removes blur and lifts readability so jumping to any line feels natural.
- **Hardened TTML Parsing** — Namespace-aware DOM parser with DTDs and external entities disabled (XXE-safe).

### Smart Recommendations & YouTube Music Sync
- **Hybrid YT Music + Spotify-Style Engine (`RecommendationEngine`)** — Ranks your local & liked listening seeds, runs parallel InnerTube `RDAMVM<videoId>` radio (works signed-in *and* signed-out) plus `FEmusic_charts` / `FEmusic_explore` to craft:
  - *Because you listened to…*
  - *Daily Mix 1 & Daily Mix 2*
  - *Discover Weekly*
  - *Trending*
- **Automatic Deduplication & Polish** — Removes duplicate songs, diversifies repeated album covers in Quick Dial, and strips noisy upload tags like `(Official Audio)` or redundant artist prefixes.
- **Your YouTube Music Playlists** — Sign in on-device to sync all of your personal playlists (`FEmusic_liked_playlists` + `VL<playlistId>`) straight into **Home** and **Library → Playlists**, cleared automatically on sign-out.

---

## 🎬 Ambilight Cinema Engine

<div align="center">
  <img src="docs/assets/ambilight-showcase.jpg" alt="Auralis 5 Ambilight Modes Showcase" width="100%" />
</div>

<br />

Auralis samples **32 perimeter zones (`8 × 4` edges)** plus dual vivid scene hotspots **completely off the main thread** into a tiny `64×36` triple-buffered bitmap (`27 KB` total), then stretches **one single hardware-bilinear texture** behind a zero-copy `SurfaceView`. Zero per-frame `RadialGradient` allocations. Zero UI-thread stalls. Zero 4K frame drops.

| Mode | Visual Character |
| :--- | :--- |
| **Neon Rim** *(default)* | Punchy split-edge bias wall glow with a subtle bottom console bounce strip. |
| **Afterglow Beams** | Directional dual-hotspot luminous blooms projecting over deep OLED black. |
| **Ambilight 360°** | Continuous 32-zone perimeter halo seamlessly wrapping all four screen edges. |
| **YouTube Soft** | Calm, wide-radius dreamy wash blended from dominant frame tones. |
| **Midnight Glass** | Frosted two-pass blurred live video reflection beneath a smoked theater vignette. |
| **Off (OLED)** | Pure pitch-black cinema framing with Ambilight capture fully suspended. |

### Pro Cinema Controls
- **Visual Ambilight Studio** — Live mini-gradient preview cards, intensity/spread/tracking sliders, floating TV-wall rounded frame (`ViewOutlineProvider` on API 31+), and battery-saver auto-dim below 20%.
- **4K-Safe Dual Engines** — Primary **Media3 ExoPlayer** (`64 MB` capped buffer + decoder fallback + automatic `4K` / `2K` / `1080p` badge & sampling throttle) plus one-tap **LibVLC** backup engine (`--drop-late-frames`, `--skip-frames`) for exotic formats.
- **Gestures & Precision Controls** — Vertical brightness/volume side gauges, cumulative double-tap seek (`±10s / 20s / 30s`), long-press `2×` speed boost, horizontal scrub preview, **A–B Loop repeat**, **Skip `+85s`** intro chip, remaining-time toggle, and **Picture-in-Picture**.
- **Rich Subtitles** — Embedded tracks, local `.srt` / `.vtt` / `.ass` sidecars, online YouTube CC captions, optional SubDL key search, live timing offset (`±0.5s`), font scaling, and dark subtitle box toggle.

---

## 🏗️ Architecture

```mermaid
flowchart LR
    subgraph UI["Jetpack Compose UI (Material 3)"]
        Home["Home & Quick Dial"]
        NP["Now Playing & Lyrics"]
        Lib["Library & YT Playlists"]
        VP["4K Video Player"]
    end

    subgraph Core["State, Audio & Data"]
        Ctrl["AuralisPlaybackController"]
        Rec["RecommendationEngine"]
        DSP["AudioEngine & RealFft512"]
        Room["Room DB v2 + DataStore"]
    end

    subgraph Engines["Media & Lighting Pipelines"]
        Exo["Media3 ExoPlayer (SurfaceView)"]
        VLC["LibVLC Backup Engine"]
        Amb["VideoAmbientSampler (HandlerThread)"]
    end

    subgraph Online["Direct Client Requests"]
        YT["InnerTube WEB_REMIX"]
        NPX["NewPipeExtractor"]
    end

    Home --> Ctrl
    Lib --> Ctrl
    NP --> Ctrl
    NP --> DSP
    Ctrl --> Room
    Ctrl --> Rec
    Rec --> YT
    Rec --> NPX
    VP --> Exo
    VP --> VLC
    Exo -->|"Async PixelCopy (64x36)"| Amb
    Amb -->|"1x Bilinear Draw"| VP
```

---

## 📥 Download & Install

1. Open the **[Latest Release (v7.1.1)](https://github.com/ayushhdas/Auralis/releases/latest)**.
2. Download **`Auralis-v7.1.1.apk`** (`142 MB`, universal `arm64-v8a` + `armeabi-v7a`).
3. Allow *"Install unknown apps"* if prompted by Android, then install and enjoy.

> **Upgrading from v6.0, v7.0, or v7.1.0?** v7.1.1 is signed with the same key and installs directly over your existing app while preserving your library, playlists, and settings.

### Verify Your Download

Compare the checksum below against the file you downloaded to confirm integrity:

```bash
sha256sum Auralis-v7.1.1.apk
# Expected: f17690e4889ce08d83da96ee1cf3a16268e6a658465490bb2d9cdff86612107a
```

| Field | Value |
| :--- | :--- |
| **Version** | `7.1.1` (`versionCode = 9`) |
| **APK SHA-256** | `f17690e4889ce08d83da96ee1cf3a16268e6a658465490bb2d9cdff86612107a` |
| **Signing Cert SHA-256** | `5948c68673d783593386b31f22724f2fd4a864ebafb93ca70db1f8bf788fc6b0` |
| **Automated Checks** | `24/24` unit tests passing · `lintVitalRelease` clean · `apksigner` verified |

> *Note on signing:* Sideload release APKs are signed with the standard Android debug certificate so the repository stays 100% reproducible without committing a private keystore. Always verify against the checksums above or build directly from source.

---

## 🛠️ Build from Source

**Prerequisites:** JDK 21 · Android Studio Ladybug (2024.2+) or Android SDK (`compileSdk = 35`)

```bash
git clone https://github.com/ayushhdas/Auralis.git
cd Auralis

# Run unit tests & build Debug APK
./gradlew testDebugUnitTest assembleDebug

# Build Release APK with Lint vital checks
./gradlew lintVitalRelease assembleRelease
```

The compiled APKs will be output under `app/build/outputs/apk/`.

---

## 🔒 Privacy & Transparency

- **No tracking, ads, or analytics** — inspect `app/build.gradle.kts` and `AndroidManifest.xml` yourself.
- **No external developer backend** — your device talks directly to the media services you choose to use.
- **Full security details:** See [SECURITY.md](SECURITY.md).
- **Change history:** See [CHANGELOG.md](CHANGELOG.md).
- **Want to contribute?** See [CONTRIBUTING.md](CONTRIBUTING.md).

---

## 🙏 Acknowledgements

Auralis stands on the shoulders of remarkable open-source projects and design research:
- **[Media3 / ExoPlayer](https://github.com/androidx/media)**, **[LibVLC](https://code.videolan.org/videolan/vlc-android)**, **[NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor)**, **[Coil](https://github.com/coil-kt/coil)**, and **[OkHttp](https://github.com/square/okhttp)**
- Lyric bloom & InnerTube architecture insights inspired by **[BetterLyrics / Braccato](https://github.com/better-lyrics)**, **[Apple Music-like Lyrics (AMLL)](https://github.com/Steve-xmh/applemusic-like-lyrics)**, **[Metrolist](https://github.com/mostafaalagamy/Metrolist)**, **[SimpMusic](https://github.com/maxrave-dev/SimpMusic)**, and **[OuterTune](https://github.com/OuterTune/OuterTune)**

*Disclaimer: Auralis is an independent open-source media player. It is not affiliated with, endorsed by, or sponsored by Google, YouTube, Spotify, Apple, Philips, or Sony.*

<div align="center">

<br />

**Licensed under the [MIT License](LICENSE)** · Made with care by [@ayushhdas](https://github.com/ayushhdas)

</div>
