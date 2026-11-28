# DreamCAST TV Android — tvOS feature parity roadmap

This is the ORIGINAL Android TV implementation, not a copy of Telly or StreamVault.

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
- Xtream Codes setup with provider dropdown, in order:
  DreamCAST TV, Klepto TV, Strong, IPTVeditor.
- Store full server URLs outside public source and outside user-facing fields.
  A shipped APK cannot keep bundled URLs secret. Plan authenticated registry.
- Username, password, playlist name as required inputs.
- EPG parser, channel logos, group navigation, guide event grid.
- First click highlights; second plays into mini.
- Continue playing selected stream across groups, tabs and full screen.
- Last live channel starts again on app launch and is highlighted in guide.
  Do not auto-play Live if VOD was last playing.
- Auto-refresh playlists every six hours while app is open.

## Stage 3 — UX parity
- tvOS top menu with Live TV first and SportsZone second.
- Consistent embedded mini-player at content top-right across tabs.
- Mini-player square corners; border color matches theme.
- No channel name or LIVE badge inside mini-player.
- Fullscreen / mini player handoff without recreating ExoPlayer.
- Restart current channel button and stop control.
- Focus and remote-back sequence based on tvOS rules.
- Themes: Grey, Charcoal, Light Blue, White, transparent/glass variants.

## Stage 4 — SportsZone
- TheSportsDB data for selected sports, events, scores, leagues, standings.
- All Sports first in sidebar, followed sports only below it.
- Live match refresh every 160 seconds; upcoming every five minutes.
- Upcoming and completed event list sort ascending by start time.
- Broadcaster matching to IPTV channels with exact then partial search.
- Highlight/replay links and explicit channel selection behavior.

## Stage 5 — VOD, search and backup
- Movies and Series catalogs and guide-like mini player.
- Shared decoder and playback controls for all content types.
- Full search, keyboard focus handling, history and resume.
- Local backup and restore includes playlist details and settings.
- Restore Settings entry on initial setup.

## Stage 6 — QA and distribution
- Test Android TV emulator and device.
- Fix guide alignment, event title clipping, D-pad navigation and playback handoff.
- Validate behavior and UI against DreamCAST tvOS on a side-by-side checklist.
- Harden privacy, provider credentials, permissions and release signing.
- Verify APK and publish a signed release only after successful testing.
