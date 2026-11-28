# DreamCAST TV for Android TV — Telly evaluation

**New independent branch:** `feature/dreamcast-telly-android` (forked from the DreamCAST main branch, not the old StreamVault migration branch).

## Status

This branch is a **setup and design branch**, not a fork of Telly yet.
Upstream: https://github.com/johnpc/telly
Inspected upstream commit: `eac0de614716f5387bd59f63a063207f77c58784` (2026-11-28).

### Source license blocker
Telly's README, under "License", explicitly says:

> No license file yet — one will land with an upcoming tagged release. Until then the code is source-available on GitHub without an explicit grant.

The repo does not provide a LICENSE file. **Do not copy Telly code into this
public branch, publish a derivative, or distribute an APK based on Telly
without a license or written permission from the copyright owner.**
"Open source" in the overview is not a usable copyright license grant.

When permission is obtained, keep the terms, attribution and other obligations.
If permission is not granted, use a correctly licensed Android base instead.

## Branding assets

Use the user's original `dreamcast-icon.png` (1024×1024) and
`dreamcast-tv-banner.png` (320×180), with transparent backgrounds.
Keep full-resolution originals. Do not stretch the banner into a square icon.

The exact image files were shared in the conversation. They are not stored in
this branch yet; place them under `AndroidTV/Telly/brand/` with these names
when the code is licensed and the files are ready to commit.

`scripts/apply-branding.sh` can apply the images on a disposable authorized
source copy. It updates the launcher label, Gradle project name, app ID,
launcher icons and Android TV banner, without changing Kotlin namespaces.
Other hard-coded names, backups, about screens and strings still need review.

## Baseline features already in Telly

Telly's README lists a Compose TV guide, channel preview, Media3/ExoPlayer,
M3U and Xtream Codes setup, catch-up, EPG, DVR, recent-channel history,
VOD movies, multiview, search, themes, favorites, and JSON backup/restore.
Do not assume feature parity with DreamCAST tvOS until tested.

## APK

**No new Telly-derived APK has been built or published.**
Once rights and source are in place, run a verified JDK 17/Android SDK build.
The build command for Telly is `./gradlew :app:assembleDebug`.
The expected debug output is `app/build/outputs/apk/debug/`.
Any new APK must be labeled as a debug build and tested on Android TV.

## Next steps

1. Obtain explicit permission or a license from the Telly copyright owner.
2. Preserve the pinned Telly revision in a newly licensed Android source tree.
3. Add original DreamCAST brand assets; review every UI label.
4. Build and test the first debug APK.
5. Port features in `TVOS_PARITY_PLAN.md` in milestones.
6. Verify navigation, playback, settings backup and sports data on physical TVs.

The previous Android/StreamVault work and the iOS/tvOS branches remain intact.
