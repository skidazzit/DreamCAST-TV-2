#if os(iOS)
import AVFoundation
import Foundation
import Network

/// Native HLS adapts to measured throughput; fixed-bitrate sources have no lower variant to select.
@MainActor
final class CellularPlaybackPolicy {
    static let shared = CellularPlaybackPolicy()
    static let enabledKey = "player.automaticCellularQuality"
    private let monitor = NWPathMonitor()

    private init() {
        monitor.pathUpdateHandler = { _ in }
        monitor.start(queue: DispatchQueue(label: "org.dreamcast.playback.network"))
    }

    static func isEnabled(in defaults: UserDefaults = .standard) -> Bool {
        defaults.object(forKey: enabledKey) as? Bool ?? true
    }

    /// Only choose native adaptive playback for identifiable remote HLS sources.
    /// Keep the remaining engines available if the native player rejects a codec.
    func priority(_ engines: [PlayerEngineKind], for media: PlayableMedia,
                  defaults: UserDefaults = .standard) -> [PlayerEngineKind] {
        guard Self.isEnabled(in: defaults),
              monitor.currentPath.usesInterfaceType(.cellular),
              ["http", "https"].contains(media.url.scheme?.lowercased() ?? ""),
              media.url.pathExtension.lowercased() == "m3u8",
              !media.unsupportedEngines.contains(.avPlayer),
              engines.contains(.avPlayer) else { return engines }
        if media.isLive,
           LiveTVEngineSelection.selected(defaults.string(forKey: LiveTVEngineSelection.storageKey) ?? "automatic") != .automatic {
            return engines
        }
        return [.avPlayer] + engines.filter { $0 != .avPlayer }
    }

    static func configure(_ item: AVPlayerItem, defaults: UserDefaults = .standard) {
        guard isEnabled(in: defaults) else { return }
        // These preferences follow cellular/expensive-network changes during playback.
        // AVPlayer can select lower variants below this ceiling as throughput drops.
        item.preferredPeakBitRateForExpensiveNetworks = 3_000_000
        item.preferredMaximumResolutionForExpensiveNetworks = CGSize(width: 1280, height: 720)
    }
}
#endif
