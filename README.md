# SimpMetro

**SimpMetro** is a fast, cross-platform YouTube Music client for Android and Desktop built with Kotlin Multiplatform and Compose Multiplatform.

## Features

- **Fast Playback Engine:** Powered by `InnerTubeX`, Media3 ExoPlayer (Android), and FFmpeg (Desktop) with direct stream caching, gapless/crossfade playback, and audio normalization.
- **YouTube Music Sync & Smart Downloads:** Real-time YouTube Music listen history sync, taste-based Wi-Fi Smart Downloads with storage caps, and offline caching.
- **Cross-Device Sync (Tailscale / LAN):** Sync library songs, playlists, downloads, and listening history across Android and Desktop via QR pairing or direct endpoint discovery.
- **Player Styles & Visual Polish:** Material 3 Expressive, Material You dynamic theming, optional Liquid Glass surfaces, and selectable player layouts (Expressive, Modern, Vintage, Apple Music, Spotify, and SoundCloud waveform styles).
- **Spatial & Studio Audio DSP:** Parametric equalizer plus 8D Audio, Reverb (Room, Hall, Plate, Cathedral), and Delay/Echo across Android and Desktop.
- **Lyrics & AI Translation:** Synced and unsynced lyrics, romanization, AI translation, and shareable lyric cards.
- **Listening Analytics:** 24-hour listening clock, 5-axis listening fingerprint, Wrapped summary, and itemized listening receipt.
- **SponsorBlock & Listen Together:** Automatic non-music segment skipping and synchronized group listening sessions.

## Building

Set `JAVA_HOME` (JDK 21) and `ANDROID_HOME` (for Android builds):

```bash
# Check Compose string resources
python3 scripts/check_compose_resource_escapes.py

# Compile Android (Debug) and Desktop (JVM)
./gradlew :androidApp:compileDebugKotlin :desktopApp:compileKotlinJvm

# Run Desktop app
./gradlew :desktopApp:run
```

For full platform checks and contribution guidelines, see [docs/checks.md](docs/checks.md) and [AGENTS.md](AGENTS.md).

## Inspiration & Attribution

SimpMetro is inspired by [Metrolist](https://github.com/MetrolistGroup/Metrolist) and [SimpMusic](https://github.com/maxrave-dev/SimpMusic), and builds on open-source Kotlin Multiplatform media tooling including `InnerTubeX` and Media3. Licensed under GPL-3.0 (see [LICENSE](LICENSE)).
