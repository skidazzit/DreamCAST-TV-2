# DreamCAST TV Android — tvOS parity plan

## Guiding rules

- **Platform:** Kotlin + Jetpack Compose for Android TV; use D-pad/remote focus.
- **Parity:** match iOS/tvOS workflows and visual behavior without blindly
  copying Swift layout code. Android focus and lifecycle need native handling.
- **Base:** use johnpc/telly only once licensing is resolved. Keep upstream
  authorship notices and track upstream changes.
- **Player:** one persistent Media3 player owner; don't recreate decoder while
  changing tabs or mini ↔ fullscreen. Preserve audio and state. Test on hardware.

## Milestone 0 — authorized baseline and APK

- License and distribution rights; source archive pinned to exact commit.
- Apply user's DreamCAST TV icon and horizontal banner.
- Display name DreamCAST TV and distinct Android applicationId.
- Remove user-facing Telly labels while retaining required acknowledgments.
- Compile a working debug APK and install it on an Android TV device.
- Keep a reproducible build log and artifact; verify startup and navigation.

## Milestone 1 — Shell, themes and navigation

- Top menu: Live TV, SportsZone, Movies, Series, Search, Settings.
- Live TV is first, SportsZone second. No Home tab.
- Themes: Grey, Charcoal, Light Blue, White; global focus colors.
- Liquid Glass-inspired visual style and working transparency control.
- No white focus background/glow; do not scale the app logo on focus.
- Consistent dock/sidebars and focus travel; optimize remote back sequence.
- Responsive TV sizes and smaller/older Android TV hardware.

## Milestone 2 — Xtream providers and account management

- Collapsible provider picker in this order:
  DreamCAST TV, Klepto TV, Strong, IPTVeditor.
- Selected provider name shown; server URL not displayed to end users.
- Request username, password, playlist name only.
- Provider URLs must be supplied through an authorized configuration service;
  no addresses or credentials hard-coded in the public repo.
- Authenticated admin site with add/edit/delete providers, sign-out and
  30-minute idle session timeout.
- Protect sensitive data at rest; know that packaging URLs into an APK does
  not make them secret.
- Refresh playlists every six hours while the app is open.

## Milestone 3 — Live TV guide and playback

- Channel first click highlights, second click plays in embedded mini-player.
- Guide opens to last viewed group and highlights playing channel.
- If last played item was Live TV, resume last channel on app relaunch.
- If last item was Movie/Series, do not auto-play Live TV.
- Keep playing current channel when changing the selected group.
- Mini-player fixed to content top-right; square corners and theme border.
- Remove LIVE icon and channel name from mini-player; keep restart action.
- Second click on mini-player enters fullscreen; back continues same stream.
- Guide event scrolling keeps long event titles readable and aligned.
- Test playback handoff for black frames, audio gaps and decoder resets.
- TV focus and back navigation sequence match tvOS behavior.

## Milestone 4 — SportsZone

- Use TheSportsDB premium API via protected configuration.
- Show followed sports in sidebar, All Sports at top.
- Live score refresh per latest tvOS request (160 seconds); upcoming five min.
- Chronological ascending events, league tables, recent results, highlights.
- Map broadcaster labels to IPTV channels using exact then partial matching.
- First click selects channel, explicit second click starts it.
- Shared mini/fullscreen player, stable focus and quick navigation.
- Avoid embedding premium API keys in source or exposing them in builds.

## Milestone 5 — Movies, Series and search

- Shared video player for Live, Movies, Series, Search and SportsZone.
- Continue playing through tab navigation and mini/fullscreen changes.
- Movie/Series features, details, resume, featured banners, search flow.
- No hidden player clones or independent decoder instances.

## Milestone 6 — Data and distribution

- Local settings backup/restore: provider details, preferences and state.
- First-launch Restore Settings action; appropriate secure password handling.
- Full functional TV remote tests, guide alignment and app resume tests.
- Build/test APK first, signed distribution only when authorized.
- Publish source and notices as required by the final upstream license.
