# Changelog

All notable changes to **Auralis** are documented in this file.

## [7.1.1] — 2026-12-30

### Fixed — YouTube Music Sign-In & Brand Accounts
- **Spec-compliant auth headers:** `SAPISIDHASH`, `SAPISID1PHASH`, and `SAPISID3PHASH` now each hash their own matching cookie (`SAPISID`, `__Secure-1PAPISID`, `__Secure-3PAPISID`) instead of reusing a single hash (which triggered `HTTP 401` on rotated sessions).
- **Brand Account & multi-account support:** Reads live `ytcfg` metadata (`SESSION_INDEX` → `X-Goog-AuthUser`, `DELEGATED_SESSION_ID` → `X-Goog-PageId`, `VISITOR_DATA`, `INNERTUBE_CLIENT_VERSION`) from the signed-in WebView and persists them locally so Brand Accounts (and multi-profile Google logins) connect and sync Home & Playlists cleanly across restarts.
- **Resilient session verification:** Supports both `simpleText` and `runs` in `account/account_menu`, retries across legacy `SAPISIDHASH` and `authUser` `0/1/2`, falls back to verifying via `FEmusic_home` when `account_menu` omits header metadata, and shows real diagnostic HTTP/network errors instead of a generic message.
- **Multi-domain cookie merge:** Merges `youtube.com`, `www.youtube.com`, and `music.youtube.com` cookies and recognizes `__Secure-1PAPISID` across both login and `UserPreferences.isYtSignedIn`.

---

## [7.1.0] — 2026-12-30

### Fixed — 4K Video Stability & Performance
- **Zero-copy `SurfaceView` pipeline:** Replaced `TextureView` in `VideoPlayerScreen` with hardware-composed `SurfaceView` (`ViewOutlineProvider` rounded corners on API 31+), eliminating synchronous UI-thread GPU readback stalls during 4K/HDR10 playback.
- **Off-main-thread Ambilight engine:** Moved all capture, zone extraction, and blur work onto a dedicated `HandlerThread` with async `PixelCopy`, a 64×36 triple-buffered ring (27 KB total), and single-texture bilinear rendering — replacing 32 per-frame `RadialGradient` allocations and `BlendMode.Plus` passes.
- **Blur buffer aliasing fix:** Corrected in-place read/write aliasing in `MIRROR_GLASS`, `NEON_RIM`, and `PHILIPS_360` separable box-blur passes.
- **4K ExoPlayer memory cap & fallback:** Added a 64 MB `DefaultLoadControl` ceiling and `DefaultRenderersFactory.setEnableDecoderFallback(true)` preferring hardware `MediaCodec`.
- **VLC backup flags:** Switched from `--no-drop-late-frames` to `--drop-late-frames --skip-frames` to prevent 4K frame pile-ups.

### Added
- Automatic `4K` / `2K` / `1080p` / `720p` resolution badge in the video player header.
- Automatic Ambilight sampling throttle (`≥ 220 ms`) during 2K/4K playback.
- Unit test coverage for `AmbientMath.renderGlowPixels` across all 6 modes (`22/22` tests passing).

---

## [7.0.0] — 2026-12-30

### Fixed
- **Lyrics active-line glow bug:** Fixed inverted luminance where neighboring lines (`dist == 1`) were brighter than the actively sung line; implemented two-pass luminous bloom on sung words with crisp `0.dp` blur on the active line and clean dimming hierarchy.
- **Home screen & tablet layouts:** Fixed `SectionHeader` pushing `"Library"` and `"Play all"` buttons off-screen, replaced fixed narrow container with a responsive `3×3` / `4×2` / `5×2` Quick Dial grid, eliminated sparse page-2 vertical voids, added artwork diversification, and cleaned noisy titles.
- **Navigation clearance:** Added vertical fade scrim and generous scroll clearance behind the floating MiniPlayer and glass nav pill.

### Added
- **YouTube Music + Spotify-style recommendation engine (`RecommendationEngine.kt`):** Generates *"Because you listened to…"*, *"Daily Mix 1 & 2"*, *"Discover Weekly"*, and *"Trending"* shelves using parallel `RDAMVM<videoId>` radio and charts/explore endpoints with song-key and artwork deduplication.
- **YouTube Music playlist sync:** Pulls signed-in user playlists via `FEmusic_liked_playlists` + `VL<playlistId>` into both Home and Library → Playlists.
- **5 Ambilight modes:** *Neon Rim*, *Afterglow Beams*, *Ambilight 360°*, *YouTube Soft*, and *Midnight Glass* (plus *OLED Off*), with 32-zone perimeter sampling and dual hotspot tracking.
- **Cinema video controls:** Visual gradient swatch cards in Ambilight Studio, remaining-time toggle, cumulative double-tap seek (`±10s / 20s / 30s`), A–B loop repeat, and Skip `+85s` intro chip.

---

## [6.0.0] — 2026-12-30

### Added & Hardened
- Bundled real variable Google Fonts (*Plus Jakarta Sans*, *Space Grotesk*, *JetBrains Mono*) and clean adaptive/monochrome launcher icons.
- Room database schema v2 with explicit `MIGRATION_1_2` and exported schema JSON.
- XXE-hardened DOM TTML lyrics parser, real 512-point FFT audio visualizer, hardened backup manager, and pinned `androidx.fragment:fragment-ktx:1.8.5`.
- Full test suite baseline (`19/19` passing).

---

## [5.0.0]
- Initial baseline combining local/online music playback, synced lyrics, DSP studio, and video player with ambient lighting.
