# DreamCAST TV — original Android TV app

This is a new Kotlin / Jetpack Compose for Android TV codebase, written
independently of Telly or StreamVault. No third-party IPTV app source code
is copied here. The branch is `dreamcast-androidTV`.

## Current working starter features
- Live TV first, SportsZone second, Movies, Series, Search, Settings tabs.
- Single Media3 ExoPlayer owned at the app root, reused between mini and fullscreen.
- Enter an M3U playlist URL, fetch and list channels and groups.
- First click highlights a channel; second click starts the stream in mini-player.
- Fullscreen toggles without constructing a new player.
- Square mini-player frame and simple dark theme.
- Placeholder panels for SportsZone, VOD, Search and Settings.

**Not done yet:** Xtream providers, production guide/EPG, TheSportsDB,
backup/restore, tvOS theme parity, or player handoff tests. No claim of
finished parity.

## Build (Android Studio / macOS)
Open `AndroidTV/DreamCAST-AndroidTV` in Android Studio. Set Gradle JDK 17
and install Android SDK 35. Sync and build `:app:assembleDebug`.
The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Branding
The launcher name is DreamCAST TV. The source includes placeholder
vector artwork. Replace it with the user-provided high-resolution assets
using `AndroidTV/scripts/install-dreamcast-art.sh`, with the exact original
PNG files on your Mac. Artwork is not yet in this Git branch.

## Distribution
Only use IPTV playlists that you are allowed to access. A public production
release should be audited for playback, secrets, privacy and licensing.
