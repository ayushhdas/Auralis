# Security & Privacy Policy

Auralis is built to be transparent, local-first, and safe to inspect.

## Privacy Guarantees
- **Zero telemetry or analytics:** No Firebase Analytics, Crashlytics, ad SDKs, or behavioral tracking.
- **Local-only session storage:** Optional YouTube Music cookies and SubDL API keys are stored strictly on-device in Jetpack DataStore and are cleared immediately when you sign out.
- **No developer backend:** All streaming, recommendations, lyrics, and playlists are fetched directly from your device to the respective public services.
- **Hardened XML parsing:** The TTML lyrics parser disables DTDs and external entities to guard against XXE injection.
- **Strict transport security:** `android:usesCleartextTraffic="false"` is enforced in the Android manifest.

## Verifying Official Releases
Every APK published on [GitHub Releases](https://github.com/ayushhdas/Auralis/releases) includes a **SHA-256 checksum** and signing certificate fingerprint so you can verify your download before installing:

```bash
# Verify APK file checksum
sha256sum Auralis-v7.1.apk

# Verify signing certificate (requires Android SDK build-tools)
apksigner verify --print-certs Auralis-v7.1.apk
```

## Reporting a Vulnerability
If you discover a security or privacy issue, please avoid posting sensitive details in a public issue. Open a minimal issue describing the area affected (without personal cookies, tokens, or private media) or contact the repository owner directly through GitHub.
