//
//  SettingsView+TVComponents.swift
//  Lume
//
//  The tvOS About and Help & Feedback detail panes, the Sports pane, the
//  panes' drill-in and focus hand-off targets, and the SwiftUI previews,
//  split out of SettingsView to keep that file within the project's size
//  limit. The categories themselves are `SettingsCategory`.
//

import SwiftData
import SwiftUI

#if os(tvOS)

    extension SettingsView {
        /// The drilled-in options pane for a single engine.
        func tvEngineOptionsDetail(for engine: PlayerEngineKind) -> some View {
            VStack(alignment: .leading, spacing: 28) {
                Text("\(engine.displayName) Options")
                    .font(.system(size: 34, weight: .bold))
                    .padding(.horizontal, TVSettingsMetrics.rowHPadding)

                switch engine {
                case .vlcKit:
                    VLCEngineSettingsTVDetail()
                case .ksPlayer:
                    KSEngineSettingsTVDetail()
                case .lumeEngine:
                    LumeEngineSettingsTVDetail()
                case .avPlayer:
                    Text("AVPlayer has no configurable options.")
                        .font(.system(size: 20))
                        .foregroundStyle(.secondary)
                        .padding(.horizontal, TVSettingsMetrics.rowHPadding)
                case .aetherEngine:
                    AetherEngineSettingsTVDetail()
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }

        /// Advances Off → Infuse → VLC → Off; the cycle-row pattern used for
        /// every multi-choice option on tvOS.
        func nextExternalPlayerRaw(after raw: String) -> String {
            let cycle = [""] + ExternalPlayer.allCases.map(\.rawValue)
            guard let index = cycle.firstIndex(of: raw) else { return "" }
            return cycle[(index + 1) % cycle.count]
        }

        /// Advances the hand-off scope through both → VOD → live TV → both.
        func nextExternalPlayerScopeRaw(after raw: String) -> String {
            let cycle = ExternalPlayerScope.allCases.map(\.rawValue)
            guard let index = cycle.firstIndex(of: raw) else { return ExternalPlayerScope.default.rawValue }
            return cycle[(index + 1) % cycle.count]
        }

        /// Advances the surf mapping between the two `LiveSurfMode` cases.
        func nextLiveSurfModeRaw(after raw: String) -> String {
            let cycle = LiveSurfMode.allCases.map(\.rawValue)
            guard let index = cycle.firstIndex(of: raw) else { return LiveSurfMode.default.rawValue }
            return cycle[(index + 1) % cycle.count]
        }

        var tvAboutDetail: some View {
            VStack(alignment: .leading, spacing: 36) {
                VStack(alignment: .leading, spacing: 8) {
                    TVSettingsSectionLabel("About")

                    HStack(spacing: 18) {
                        Image(systemName: "play.tv.fill")
                            .font(.system(size: 28))
                            .foregroundStyle(.tint)
                            .frame(width: 60, height: 60)
                            .background(.tint.opacity(0.12), in: .rect(cornerRadius: 14, style: .continuous))

                        VStack(alignment: .leading, spacing: 2) {
                            Text("DreamCAST TV")
                                .font(.system(size: 26, weight: .semibold))
                            Text("Version \(SupportInfo.appVersion)")
                                .font(.system(size: 20))
                                .foregroundStyle(.secondary)
                        }

                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, TVSettingsMetrics.rowHPadding)
                    .padding(.vertical, 8)
                    .modifier(TVAboutReadOnlyFocus())
                }

                VStack(alignment: .leading, spacing: 16) {
                    TVSettingsSectionLabel("DreamCAST TV")
                    tvHelpText("DreamCAST TV is an IPTV player for Apple TV. Add a playlist from your provider to browse the live TV guide, save favorite channels, follow fixtures and scores in SportsZone, and watch multiple channels at once with Multi-View.")
                    tvHelpText("Created by SKiDazzit.")
                    TVSettingsSectionLabel("Join Discord")
                    VStack(alignment: .leading, spacing: 12) {
                        Image("DreamCASTDiscordQR")
                            .resizable()
                            .interpolation(.none)
                            .scaledToFit()
                            .frame(width: 212, height: 212)
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                            .accessibilityLabel("Scan to join DreamCAST TV on Discord")
                        Text(verbatim: SupportInfo.discord)
                            .font(.system(size: 22))
                        Text("Scan with your phone to join the DreamCAST TV Discord.")
                            .font(.system(size: 20))
                            .foregroundStyle(.secondary)
                    }
                    .padding(TVSettingsMetrics.rowHPadding)
                    .modifier(TVAboutReadOnlyFocus())
                }

                tvCreditsSection
            }
        }

        private func tvHelpText(_ text: LocalizedStringKey) -> some View {
            Text(text)
                .font(.system(size: 22))
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, TVSettingsMetrics.rowHPadding)
                .padding(.vertical, 10)
                .modifier(TVAboutReadOnlyFocus())
        }

        private func tvShortcutHint(_ title: LocalizedStringKey, detail: LocalizedStringKey) -> some View {
            VStack(alignment: .leading, spacing: 8) {
                Text(title).font(.system(size: 25, weight: .semibold))
                Text(detail)
                    .font(.system(size: 21))
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .padding(TVSettingsMetrics.rowHPadding)
            .modifier(TVAboutReadOnlyFocus())
        }

        var tvHintsDetail: some View {
            VStack(alignment: .leading, spacing: 16) {
                Text("Hints")
                    .font(.system(size: 43, weight: .bold, design: .rounded))
                TVSettingsSectionLabel("Siri Remote shortcuts")
                tvShortcutHint("Select", detail: "Activate the focused channel or control.")
                tvShortcutHint("Directional buttons", detail: "Move between guide rows, menus, and settings. During full-screen playback, use the direction buttons to browse channels.")
                tvShortcutHint("Swipe Gestures", detail: "When enabled in Playback settings, swipe on the Siri Remote to control playback and browse channels.")
                TVSettingsSectionLabel("Multi-View")
                tvShortcutHint("Choose a layout", detail: "Use two equal screens, Picture-in-Picture, three or four streams, or Spotlight.")
                tvShortcutHint("Show controls", detail: "Press Up from the top of the grid, or Back while the controls are hidden.")
                tvShortcutHint("Select a tile", detail: "Choose its audio, or promote a channel to the large tile in Spotlight. Hold Select to open tile options.")
                tvShortcutHint("Swap", detail: "In a two-channel layout, use Swap to exchange the streams. Audio follows the left or larger screen.")
                tvShortcutHint("Inset corner", detail: "In Picture-in-Picture, select the corner button to cycle through all four corners.")
                tvShortcutHint("Hide controls", detail: "Select Expand to hide the controls. Use Close Multi-View to leave the grid.")
                TVSettingsSectionLabel("Playback")
                tvShortcutHint("Video decoding", detail: "Choose Hardware (preferred) or Software in Playback. Apple’s native player manages its own decoding.")
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }

        var tvHelpDetail: some View {
            VStack(alignment: .leading, spacing: 36) {
                tvSupportSection

                TVDiagnosticsSection()
            }
        }

        /// Read-only acknowledgements for the tvOS About pane. Apple TV can't open
        /// a URL, so the licences and source address are shown as plain text;
        /// names / licences / URLs come from `CreditsInfo` to match the iOS list.
        private var tvCreditsSection: some View {
            VStack(alignment: .leading, spacing: 16) {
                TVSettingsSectionLabel("Acknowledgements")

                Text("DreamCAST TV is based on Lume, an open-source project licensed under the GNU Affero General Public License v3.")
                    .font(.system(size: 22))
                    .foregroundStyle(.secondary)
                    .padding(.horizontal, TVSettingsMetrics.rowHPadding)
                    .padding(.vertical, 10)
                    .modifier(TVAboutReadOnlyFocus())

                VStack(spacing: 2) {
                    ForEach(CreditsInfo.libraries) { library in
                        tvCreditRow(name: library.name, license: library.license)
                    }
                }

                // swiftlint:disable:next line_length
                Text("Artwork, ratings and details are provided by TMDB, MDBList, and Trakt, and intro/recap skip data by IntroDB. This product uses the TMDB API but is not endorsed or certified by TMDB.")
                    .font(.system(size: 22))
                    .foregroundStyle(.secondary)
                    .padding(.horizontal, TVSettingsMetrics.rowHPadding)
                    .padding(.vertical, 10)
                    .modifier(TVAboutReadOnlyFocus())

                tvCreditRow(name: CreditsInfo.sampleFootage.name, license: CreditsInfo.sampleFootage.license)

                Text("The subtitle preview shows a still from Big Buck Bunny, © Blender Foundation.")
                    .font(.system(size: 22))
                    .foregroundStyle(.secondary)
                    .padding(.horizontal, TVSettingsMetrics.rowHPadding)
                    .padding(.vertical, 10)
                    .modifier(TVAboutReadOnlyFocus())

                TVSettingsValueRow("Source", value: CreditsInfo.sourceCode)
                TVSettingsValueRow("Original Project", value: CreditsInfo.upstreamSource)
            }
        }

        /// A read-only name / licence row styled like `TVSettingsValueRow`, but
        /// with verbatim text on both sides (the library name is a proper noun and
        /// the licence label isn't translated).
        private func tvCreditRow(name: String, license: String) -> some View {
            HStack(spacing: 16) {
                Text(verbatim: name)
                Spacer(minLength: 16)
                Text(verbatim: license)
                    .foregroundStyle(.secondary)
            }
            .font(.system(size: TVSettingsMetrics.rowFontSize))
            .padding(.horizontal, TVSettingsMetrics.rowHPadding)
            .padding(.vertical, TVSettingsMetrics.rowVPadding + 2)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: TVSettingsMetrics.rowCornerRadius, style: .continuous)
                    .fill(Color.white.opacity(0.05))
            )
            .modifier(TVAboutReadOnlyFocus())
        }
    }

    /// Read-only text and licence rows take remote focus so the About page
    /// scrolls through the entire credits list. Select makes no changes.
    private struct TVAboutReadOnlyFocus: ViewModifier {
        @FocusState private var isFocused: Bool

        func body(content: Content) -> some View {
            content
                .frame(maxWidth: .infinity, alignment: .leading)
                .background {
                    RoundedRectangle(cornerRadius: TVSettingsMetrics.rowCornerRadius,
                                     style: .continuous)
                        .fill(isFocused ? TVNeonTheme.electricBlue.opacity(0.55) : .clear)
                }
                .overlay {
                    RoundedRectangle(cornerRadius: TVSettingsMetrics.rowCornerRadius,
                                     style: .continuous)
                        .strokeBorder(isFocused ? TVNeonTheme.iceBlue : .clear,
                                      lineWidth: isFocused ? 2 : 0)
                }
                .contentShape(RoundedRectangle(cornerRadius: TVSettingsMetrics.rowCornerRadius,
                                               style: .continuous))
                .focusable(true)
                .focusEffectDisabled()
                .focused($isFocused)
        }
    }

    // MARK: - Sports pane

    /// The Sports settings pane: a Manage Teams shortcut, Hide Scores, a manual
    /// refresh bound to `SportsSyncService`, and the last-refresh stamp. The tab
    /// switch lives in Library. Standalone
    /// so it owns its own presentation and refresh state.
    struct TVSportsSettingsPane: View {
        @AppStorage(SportsSyncService.hideScoresKey) private var hideScores = false
        @State private var sync = SportsSyncService.shared
        @State private var showManageTeams = false

        var body: some View {
            VStack(alignment: .leading, spacing: 36) {
                VStack(alignment: .leading, spacing: 8) {
                    TVSettingsSectionLabel("Sports")

                    Button {
                        showManageTeams = true
                    } label: {
                        HStack(spacing: 16) {
                            TVFixedButtonLabel(title: "Manage Teams", systemName: "person.2.badge.plus")
                            Spacer(minLength: 0)
                            Text(Image(systemName: "chevron.forward"))
                                .font(.system(size: 22, weight: .semibold))
                        }
                    }
                    .buttonStyle(TVSettingsRowButtonStyle())

                    TVOptionToggleRow(title: "Hide Scores", isOn: $hideScores)
                }

                VStack(alignment: .leading, spacing: 8) {
                    TVSettingsSectionLabel("Sports Data")

                    Button {
                        sync.syncNow()
                    } label: {
                        HStack(spacing: 16) {
                            Text(sync.isSyncing ? "Refreshing…" : "Refresh Now")
                            Spacer(minLength: 0)
                            if sync.isSyncing {
                                ProgressView()
                            }
                        }
                    }
                    .buttonStyle(TVSettingsRowButtonStyle())
                    .disabled(sync.isSyncing)

                    TVSettingsValueRow("Last Refreshed", value: lastRefreshText)
                }

                Text("Follow leagues and teams to build your Sports Hub. Fixtures, live scores and standings come from ESPN, and each game links to a channel in your playlists.")
                    .font(.system(size: 20))
                    .foregroundStyle(.secondary)
                    .padding(.horizontal, TVSettingsMetrics.rowHPadding)
            }
            .fullScreenCover(isPresented: $showManageTeams) {
                TVManageTeamsPane()
            }
        }

        /// A relative "last refreshed" line, or "Never" before the first refresh.
        private var lastRefreshText: String {
            if let last = sync.lastRefresh {
                return last.formatted(.relative(presentation: .named))
            }
            return String(localized: "Never")
        }
    }

    /// Where focus goes once Content Management has swapped the whole pane in
    /// or out.
    enum TVSettingsPaneHandoff {
        case contentManagement
        case drillIn(TVSettingsDrillIn)
    }

    /// A row that opens a sub-page in the Settings pane, focused again when
    /// Menu backs out of it.
    enum TVSettingsDrillIn: Hashable {
        case playlist(UUID)
        case combinedView
        case contentManagement
        case recordingServer
        case audioLanguages, addLanguage
        case subtitleStyle, openSubtitles
        case engines
        case engineOptions(PlayerEngineKind)
        case syncBackend(SyncBackendSelection)
        case lumeCloudDeviceName, lumeCloudAddDevice, lumeCloudDevices, lumeCloudRecoveryKey
    }
#endif

#Preview("Empty") {
    SettingsView()
}

#Preview("With Playlists") {
    SettingsView()
        .modelContainer(for: Playlist.self, inMemory: true) { result in
            if case let .success(container) = result {
                let playlist = Playlist(name: "My IPTV", serverURL: "http://example.com:8080", username: "user", password: "pass")
                let backup = Playlist(name: "Backup", serverURL: "http://backup.com:8080", username: "user2", password: "pass2")
                container.mainContext.insert(playlist)
                container.mainContext.insert(backup)
            }
        }
}
