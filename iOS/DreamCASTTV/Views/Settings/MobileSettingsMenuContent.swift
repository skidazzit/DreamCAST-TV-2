#if os(iOS)
import SwiftData
import SwiftUI

/// Uses the Apple TV settings groups with destinations and controls suited to iPhone and iPad.
struct MobileSettingsMenuContent: View {
    let hasConnectedServices: Bool
    @Environment(\.modelContext) private var modelContext
    @Environment(\.catalogScope) private var catalogScope
    @Environment(AutoSyncQueue.self) private var syncQueue: AutoSyncQueue?
    @Query private var playlists: [Playlist]
    @AppStorage(SyncFrequency.storageKey) private var syncFrequencyRaw = SyncFrequency.defaultValue.rawValue
    @State private var refreshRequested = false

    var body: some View {
        Section {
            NavigationLink {
                MobileGeneralSettingsView()
                    .dreamCASTPageTheme()
            } label: {
                menuLabel("General", detail: "Refresh preferences, subtitles, audio language and profiles.", icon: "gearshape")
            }
            NavigationLink {
                PlayerSettingsView()
                    .dreamCASTPageTheme()
            } label: {
                menuLabel("Playback", detail: "Player engines, decoding, subtitles and playback controls.", icon: "play.rectangle")
            }
            NavigationLink {
                List {
                    destination(.liveTV, title: "Live TV", detail: "Guide design, channel layout, previews and recording server.")
                    destination(.epg, title: "TV Guide Sources", detail: "Manage XMLTV feeds and refresh programme listings.")
                }
                .platformNavigationTitle("Live TV & Guide")
                .dreamCASTPageTheme()
            } label: {
                menuLabel("Live TV & Guide", detail: "Channel browsing, guide design, recordings and EPG sources.", icon: "list.bullet.rectangle")
            }
            NavigationLink {
                List {
                    DreamCASTBackupSettingsSection()
                    Section {
                        destination(.storage, title: "Storage & Cache", detail: "Manage image, metadata and other cached data.")
                    }
                }
                .platformNavigationTitle("Backup & Restore")
                .dreamCASTPageTheme()
            } label: {
                menuLabel("Backup & Restore", detail: "Save settings to a file, restore a backup or manage cached storage.", icon: "icloud.and.arrow.up")
            }
            NavigationLink {
                List {
                    destination(.appearance, title: "Display & Surface Style", detail: "Choose a color theme, display mode, and glass surface style.")
                    destination(.library, title: "Library & Content Management", detail: "Choose visible content and manage categories and channels.")
                    destination(.liveTV, title: "Live TV Guide Design", detail: "Customize the guide layout and channel rows.")
                    NavigationLink("Subtitle Appearance") { SubtitleStyleSettingsView() }
                }
                .platformNavigationTitle("Appearance")
                .dreamCASTPageTheme()
            } label: {
                menuLabel("Appearance", detail: "Color themes, display mode, glass surfaces and content layout.", icon: "paintbrush")
            }
            NavigationLink {
                List {
                    destination(.playlists, title: "Playlists", detail: "Add, select and manage your IPTV connections.")
                    destination(.epg, title: "TV Guide Sources", detail: "Add or manage programme guide feeds.")
                    if hasConnectedServices {
                        destination(.connectedServices, title: "Connected Services", detail: "Connect Trakt, Simkl or MDBList.")
                    }
                }
                .platformNavigationTitle("Data Sources")
                .dreamCASTPageTheme()
            } label: {
                menuLabel("Data Sources", detail: "IPTV playlists, programme guide feeds and connected services.", icon: "globe")
            }
            NavigationLink {
                MobileSettingsHintsView()
                    .dreamCASTPageTheme()
            } label: {
                menuLabel("Hints", detail: "Tips for Live TV, Multi-View and playback.", icon: "questionmark.circle")
            }
            NavigationLink {
                MobileAboutSettingsView()
                    .dreamCASTPageTheme()
            } label: {
                menuLabel("About", detail: "App version, creator and Discord community.", icon: "info.circle")
            }
        } header: {
            Text("Customize your DreamCAST TV experience")
        }

        Section("Quick Actions") {
            Button {
                syncQueue?.enqueueManualMembers(
                    scope: catalogScope, playlists: playlists,
                    frequency: SyncFrequency.resolve(syncFrequencyRaw), context: modelContext
                )
                EPGSyncService.shared.syncNow()
                SportsSyncService.shared.syncNow()
                refreshRequested = true
            } label: {
                menuLabel("Refresh All Data", detail: "EPG · Sports · Playlists", icon: "arrow.clockwise")
            }
            if refreshRequested {
                Text("Refreshing guide, sports and playlists.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            destination(.storage, title: "Clear Cache", detail: "Choose image, metadata or other caches to clear.")
        }

    }

    private func destination(_ category: SettingsCategory, title: LocalizedStringKey, detail: LocalizedStringKey) -> some View {
        NavigationLink {
            SettingsCategoryDestination(category: category)
                .dreamCASTPageTheme()
        } label: {
            menuLabel(title, detail: detail, icon: category.systemImage)
        }
    }

    private func menuLabel(_ title: LocalizedStringKey, detail: LocalizedStringKey, icon: String) -> some View {
        Label {
            VStack(alignment: .leading, spacing: 4) {
                Text(title)
                Text(detail)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            .padding(.vertical, 4)
        } icon: {
            Image(systemName: icon)
        }
    }
}

private struct MobileGeneralSettingsView: View {
    @AppStorage("dreamcast.tv.autoResumeLastChannel") private var autoResumeLastChannel = true
    @AppStorage(SyncFrequency.epgStorageKey) private var epgFrequency = SyncFrequency.epgDefaultValue.rawValue

    var body: some View {
        List {
            Section {
                Toggle("Auto Resume Last Channel", isOn: $autoResumeLastChannel)
                Picker("Auto Refresh (EPG)", selection: $epgFrequency) {
                    ForEach(SyncFrequency.allCases) { frequency in
                        Text(frequency.label).tag(frequency.rawValue)
                    }
                }
                NavigationLink("Default Subtitles") { SubtitleStyleSettingsView() }
                NavigationLink("Preferred Audio Language") { PreferredLanguageListView() }
            } footer: {
                Text("Resume your last live channel and choose how often programme listings refresh. Subtitle style and preferred audio languages apply to playback.")
            }
            Section("More Settings") {
                NavigationLink("Profiles") { ManageProfilesView() }
                NavigationLink("TV Guide Sources") { EPGSettingsView() }
            }
        }
        .platformNavigationTitle("General")
    }
}

private struct MobileSettingsHintsView: View {
    var body: some View {
        List {
            Section("Live TV") {
                hint("Guide & Channels", detail: "Choose your guide design, channel layout and preview preferences in Live TV & Guide.")
                hint("Favorites", detail: "Save favorite channels to find them quickly in the channel list.")
            }
            Section("Multi-View") {
                hint("Watch multiple channels", detail: "Open Multi-View from Live TV to watch channels together. Choose the tile whose audio you want to hear.")
            }
            Section("Playback") {
                hint("Player Engines", detail: "Set your preferred engine order in Playback. If a stream cannot play, the app can try the next available engine.")
                hint("Subtitles & Audio", detail: "Choose subtitle appearance and preferred audio languages in General. Available tracks depend on the stream.")
            }
        }
        .platformNavigationTitle("Hints")
    }

    private func hint(_ title: LocalizedStringKey, detail: LocalizedStringKey) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).font(.headline)
            Text(detail).foregroundStyle(.secondary)
        }
        .padding(.vertical, 4)
    }
}
#endif
