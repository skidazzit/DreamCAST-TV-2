#if os(tvOS)
import SwiftData
import SwiftUI

/// Uses the SportsZone page's match snapshot and its existing broadcast resolver.
struct SportsZoneMultiViewPicker: View {
    let events: [SportEvent]
    let usedMediaIDs: Set<String>
    let playlistsInUse: Set<UUID>
    let onPick: (PlayableMedia) -> Void

    @Environment(\.modelContext) private var modelContext
    @State private var selectedEvent: SportEvent?
    @State private var showingChannels = false
    @State private var pendingMedia: PlayableMedia?
    @State private var showingDuplicate = false
    @State private var pendingDuplicate = false

    var body: some View {
        VStack(alignment: .leading, spacing: 24) {
            Text("SportsZone Matches")
                .font(.title.bold())
            Text("Choose a match, then select its broadcast channel for this tile.")
                .foregroundStyle(.secondary)
            Button {
                showingChannels = true
            } label: {
                Label("Browse All Channels", systemImage: "tv")
            }
            .buttonStyle(TVSelectionRowButtonStyle())
            ScrollView {
                LazyVStack(spacing: 14) {
                    ForEach(events) { event in
                        Button {
                            selectedEvent = event
                        } label: {
                            VStack(alignment: .leading, spacing: 6) {
                                Text(event.name).font(.headline)
                                Text("\(event.league) • \(event.timeLabel)")
                                    .font(.subheadline)
                                    .foregroundStyle(.secondary)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        .buttonStyle(TVSelectionRowButtonStyle())
                    }
                }
                .padding(12)
            }
            if !playlistsInUse.isEmpty {
                Text("Some playlists are already streaming in another tile. Check your provider’s connection limit.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(60)
        .background(Color.black.ignoresSafeArea())
        .fullScreenCover(item: $selectedEvent, onDismiss: finishSelection) { event in
            SportFrameMatchSheet(event: event, onPlay: { channel, _ in
                guard let media = SportsPlayback.media(for: channel, in: modelContext) else { return }
                if usedMediaIDs.contains(media.id) {
                    pendingDuplicate = true
                } else {
                    pendingMedia = media
                }
                selectedEvent = nil
            })
        }
        .fullScreenCover(isPresented: $showingChannels, onDismiss: finishSelection) {
            MultiViewChannelPickerTV(
                usedMediaIDs: usedMediaIDs,
                playlistsInUse: playlistsInUse,
                onPick: { media in
                    pendingMedia = media
                    showingChannels = false
                }
            )
        }
        .alert("Channel Already Playing", isPresented: $showingDuplicate) {
            Button("OK", role: .cancel) {}
        } message: {
            Text("Choose another channel for this tile.")
        }
    }

    private func finishSelection() {
        // Wait until the nested picker closes before dismissing the tile picker.
        if pendingDuplicate {
            pendingDuplicate = false
            showingDuplicate = true
        }
        guard let media = pendingMedia else { return }
        pendingMedia = nil
        onPick(media)
    }
}
#endif
