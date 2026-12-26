<div align="center">
  <h1>YouFlow</h1>
  <h3>A privacy-first YouTube &amp; YouTube Music client for Android — with both Guest Mode and optional Google Account feed sync.</h3>

  <p>
    <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white">
    <a href="License"><img alt="License: GPL-3.0" src="https://img.shields.io/badge/License-GPL--3.0-blue.svg"></a>
    <a href="https://github.com/subhashmalaviya/YouFlow/releases"><img alt="Releases" src="https://img.shields.io/github/v/release/subhashmalaviya/YouFlow?label=Release"></a>
  </p>

  <p>
    <a href="https://github.com/subhashmalaviya/YouFlow/releases"><b>Download APK</b></a> ·
    <a href="#features"><b>Features</b></a> ·
    <a href="#license--attribution"><b>License</b></a>
  </p>
</div>

---

## Why YouFlow?

YouFlow gives you the best of both worlds in one clean Material 3 app:

- **Guest Mode (On-Device Privacy):** Use YouFlow with zero login — an on-device recommendation engine (`FlowNeuroEngine`), local subscriptions, and local history that never leave your phone.
- **Google / YouTube Account Mode:** Sign in with your Google ID inside an embedded WebView to load your **live YouTube Home feed**, **Subscriptions feed**, **Watch History**, **Liked Videos**, **Watch Later**, and **Playlists** automatically. Your session cookies are encrypted on-device with the **Android Keystore (AES-256-GCM)** and never backed up or sent to third parties.

Switch between Guest Mode and Account Mode anytime with one tap.

---

## Features

### Dual-Mode Feed
- **Guest Mode:** On-device recommendations, local subscriptions, local history, zero Google cookies sent.
- **Google / YouTube Account Mode:** Live `FEwhat_to_watch` Home feed (with Shorts shelf & infinite scroll), plus automatic one-tap sync for profile, subscriptions, subscriptions feed, watch history, liked videos, Watch Later, and playlists.
- Encrypted cookie storage via Android Keystore (`AES/GCM/NoPadding`), excluded from Android cloud backup and device transfer.

### Video
- High-quality playback via ExoPlayer (Media3) with resolution switching (1080p, 720p, 480p, 360p)
- SponsorBlock — automatically skips sponsors, intros, outros, and filler
- DeArrow — replaces clickbait thumbnails and titles with community-sourced alternatives
- Return YouTube Dislike (RYD)
- Background playback & Picture-in-Picture (PiP)
- Playback speed control (0.25x to 2x), chapters, gesture controls, subtitles, and downloads
- Resume playback from where you left off

### Music
- Dedicated music player with album art, queue management, shuffle, repeat, and persistent mini player
- Synchronized lyrics display and tracks from YouTube Music

### Library & Appearance
- Local watch history, favorites, custom playlists, Shorts feed, Continue Watching, and cached subscriptions
- Built with Kotlin, Jetpack Compose, and Material 3 with multiple themes (Light, Dark, OLED Black, and custom themes)

---

## Download & Requirements

**Minimum requirement:** Android 8.0+

| Device | APK |
| :--- | :--- |
| Most modern phones (`arm64-v8a`) | `youflow-arm64.apk` |
| Any Android device (universal) | `youflow.apk` |

### Verifying Authenticity

**Release Certificate SHA-256 Fingerprint:**
`BE:F3:86:E0:A1:47:30:8A:93:6D:4E:14:D6:7E:50:96:CA:B1:BE:39:02:0B:F4:F9:AD:69:79:02:0B:B3:C1:3F`

Verify with Android SDK build tools:

```bash
apksigner verify --print-certs youflow-arm64.apk
```

---

## Building From Source

1. Create `local.properties` with your Android SDK path and signing config:
   ```properties
   sdk.dir=/path/to/Android/Sdk
   storePassword=YOUR_STORE_PASSWORD
   keyAlias=YOUR_KEY_ALIAS
   keyPassword=YOUR_KEY_PASSWORD
   ```
2. Place your `release.keystore` in the project root (never commit it).
3. Build the signed release APK:
   ```bash
   ./gradlew :app:assembleFossRelease
   ```
   Outputs are written to `app/build/outputs/apk/foss/release/`.

---

## License & Attribution

**YouFlow** is distributed under the **GNU General Public License v3.0 (GPLv3)** — see [License](License) for full terms.


