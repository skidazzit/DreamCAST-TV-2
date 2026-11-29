# DreamCAST TV Android — tvOS feature parity roadmap

This is the ORIGINAL Android TV implementation, not a copy of Telly or StreamVault.

## Source and verification

The Android port covers the custom `feature/dreamcast-tvOS` branch through
`e8bd8764`. Ported features are tracked below. Apple project moves, bundle
identifiers, beta build increments, and KSPlayer settings have separate Android
counterparts in Gradle, the manifest, and Media3.

The debug build and local unit tests pass. Tests cover mixed M3U classification
and broadcaster matching. The APK launches on the Android TV 4K emulator and
SportsZone shows public schedule data. Stream playback and full D-pad navigation
still require verification.

## Stage 1 — Buildable foundation (in progress)
- [x] Kotlin + Compose Android TV app in its own source folder
- [x] `DreamCAST TV` launcher title, app ID `tv.dreamcast.android`
- [x] Live TV / SportsZone / Movies / Series / Search / Settings navigation
- [x] Basic M3U loader and group / channel selection
- [x] Shared Media3 player object across tabs and mini/fullscreen
- [x] Square mini-player frame
- [x] GitHub Actions debug APK workflow
- [ ] Install uploaded high-resolution branding resources in GitHub
- [ ] Confirm CI debug build and Android TV remote navigation

## Stage 2 — IPTV and guide
- [x] Direct M3U and custom-server Xtream Codes setup from Live TV and Playlists settings.
- [x] Required Xtream username, password, and playlist name.
- [x] First-run Add Playlist screen and named provider choices from the same provider directory as tvOS.
- [x] Current programme titles from advertised XMLTV feeds or an Xtream account’s XMLTV endpoint.
- [ ] Channel logos, manual EPG sources, and the time grid with sticky titles.
- First click highlights; second plays into mini.
- Continue playing selected stream across groups, tabs and full screen.
- [x] Restore and highlight the last live channel after startup import. VOD or explicit Stop clears live auto-resume.
- [x] Refresh the loaded M3U playlist every six hours while the app is active.
- [x] Save one playlist source across launches with Android Keystore encryption. Startup reloads the source and starts a new refresh interval.
- [ ] Multiple saved playlists and offline catalog persistence.

## Stage 3 — UX parity
- tvOS top menu with Live TV first and SportsZone second.
- Consistent embedded mini-player at content top-right across tabs.
- Mini-player square corners; border color matches theme.
- No channel name or LIVE badge inside mini-player.
- Fullscreen / mini player handoff without recreating ExoPlayer.
- [x] Restart and stop controls on the shared preview.
- [x] Configurable menu clock, time zone, and seconds under Appearance.
- Focus and remote-back sequence based on tvOS rules.
- [x] Persistent tvOS accent selections applied to the mini-player and controls.
- [ ] Matching tvOS gradients, backgrounds, and glass variants.

## Stage 4 — SportsZone
- [x] Public TheSportsDB schedule, scores, date and sport filters, and broadcaster listings.
- [ ] Premium API settings, league standings, and ESPN fallback.
- All Sports first in sidebar, followed sports only below it.
- Live match refresh every 160 seconds; upcoming every five minutes.
- Upcoming and completed event list sort ascending by start time.
- [x] Match listed broadcasters to imported IPTV channels and play explicit selections in the shared preview.
- Highlight/replay links and explicit channel selection behavior.

## Stage 5 — VOD, search and backup
- [x] M3U Movies and Series browsing, season/episode grouping, and shared mini player.
- [ ] Artwork and curated catalog rails.
- Shared decoder and playback controls for all content types.
- [x] Search imported channels, movies, and episodes.
- [ ] Sports search, history, resume, and remote focus verification.
- Local backup and restore includes playlist details and settings.
- [ ] Restore Settings entry on initial setup.

## Stage 6 — QA and distribution
- Test Android TV emulator and device.
- Fix guide alignment, event title clipping, D-pad navigation and playback handoff.
- Validate behavior and UI against DreamCAST tvOS on a side-by-side checklist.
- Harden privacy, provider credentials, permissions and release signing.
- Verify APK and publish a signed release only after successful testing.
