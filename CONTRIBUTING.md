# Contributing to Auralis

Thanks for taking an interest in improving Auralis! Pull requests, bug reports, and UI/UX refinements are welcome.

## Development Setup
- **Android Studio:** Ladybug (2024.2+) or newer
- **JDK:** 21
- **Android SDK:** Compile SDK `35`, Min SDK `28` (Android 9.0+)

## Local Verification
Before opening a pull request, please make sure unit tests and builds pass cleanly:

```bash
./gradlew testDebugUnitTest assembleDebug
```

For release verification (including Lint vital checks):

```bash
./gradlew lintVitalRelease assembleRelease
```

## Guidelines
- Keep code idiomatic Kotlin / Jetpack Compose with explicit state ownership and lifecycle-safe teardown.
- Do not commit secrets, API keys, `local.properties`, keystores, or compiled APKs.
- Add unit tests in `app/src/test/java/com/auralis/player/AuralisCoreUnitTest.kt` for new parsing, audio math, ambient engine, or recommendation logic.
- Note any real-device performance implications — especially for 4K video playback and tablet layouts.
