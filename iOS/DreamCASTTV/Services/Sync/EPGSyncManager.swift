//
//  EPGSyncManager.swift
//  Lume
//
//  Stage each XMLTV feed in the local catalog and publish channel mappings after parsing.

import Foundation
import OSLog
import SwiftData

actor EPGSyncManager {
    let modelContainer: ModelContainer
    private let client: M3UClient

    init(modelContainer: ModelContainer, client: M3UClient = M3UClient()) {
        self.modelContainer = modelContainer
        self.client = client
    }

    /// Refreshes the guide from every enabled source. Returns `true` when at
    /// least one source synced successfully.
    ///
    /// - Parameter lockedPlaylistIDs: playlists the free plan locks (see
    ///   `[Playlist].isLocked`). Their linked sources are skipped — the guide
    ///   is fetched from the provider with that playlist's credentials.
    @discardableResult
    func syncAllSources(lockedPlaylistIDs: Set<UUID> = []) async -> Bool {
        let context = ModelContext(modelContainer)
        context.autosaveEnabled = false
        var staged: [String] = []
        var published = false
        defer {
            if !published && !staged.isEmpty {
                let abandoned = staged
                let cleanup = ModelContext(modelContainer)
                try? cleanup.delete(model: EPGListing.self, where: #Predicate { abandoned.contains($0.generation) })
                try? cleanup.save()
            }
        }
        do {
            let allSources = try context.fetch(FetchDescriptor<EPGSource>(sortBy: [SortDescriptor(\.addedAt)]))
            let enabled = allSources.filter { $0.isEnabled && ($0.playlistID.map { !lockedPlaylistIDs.contains($0) } ?? true) }
            // A playlist's own guide gets first choice. Manual guides can fill gaps.
            let sources = (enabled.filter { $0.playlistID != nil } + enabled.filter { $0.playlistID == nil })
                .map { SourceInfo(id: $0.id, url: $0.url, playlist: $0.playlistID) }
            var descriptor = FetchDescriptor<LiveStream>()
            descriptor.propertiesToFetch = [\.id, \.epgChannelId, \.guideGeneration]
            let streams = try context.fetch(descriptor)
            let lockedPrefixes = lockedPlaylistIDs.map(\.uuidString)
            let eligible = streams.filter { stream in
                stream.epgChannelId?.isEmpty == false && !lockedPrefixes.contains(where: stream.id.hasPrefix)
            }
            var pending = eligible
            var assignments: [String: String] = [:]
            var failed = Set<UUID>()
            var syncedSources = Set<UUID>()

            for source in sources {
                try Task.checkCancellation()
                let prefix = source.playlist?.uuidString
                let candidates = pending.filter { stream in prefix.map { stream.id.hasPrefix($0) } ?? true }
                let channels = Set(candidates.compactMap(\.epgChannelId))
                guard !channels.isEmpty else { continue }
                let generation = source.id.uuidString + "/" + UUID().uuidString
                let provided: Set<String>
                if let download = await download(source) {
                    defer { if download.isRemote { try? FileManager.default.removeItem(at: download.fileURL) } }
                    staged.append(generation)
                    provided = try stage(download.fileURL, channels: channels, generation: generation)
                } else {
                    provided = []
                }
                try Task.checkCancellation()
                if provided.isEmpty {
                    failed.insert(source.id)
                    markStatus(source.id, .error)
                    // Keep previously claimed channels with this feed through an outage.
                    pending.removeAll { $0.guideGeneration?.hasPrefix(source.id.uuidString + "/") == true }
                } else {
                    syncedSources.insert(source.id)
                    for stream in candidates where provided.contains(stream.epgChannelId ?? "") {
                        assignments[stream.id] = generation
                    }
                    pending.removeAll { assignments[$0.id] != nil }
                }
            }
            try Task.checkCancellation()
            // Publish the new pointers together. A crash before this save leaves
            // all readers on the previous generation, including on next launch.
            let publish = ModelContext(modelContainer)
            publish.autosaveEnabled = false
            let currentSources = try publish.fetch(FetchDescriptor<EPGSource>())
            for source in sources {
                guard currentSources.contains(where: { $0.id == source.id && $0.isEnabled && $0.url == source.url && $0.playlistID == source.playlist }) else {
                    throw CancellationError()
                }
            }
            let originalIDs = Dictionary(uniqueKeysWithValues: streams.map { ($0.id, $0.epgChannelId ?? "") })
            var retained: Set<String> = []
            for stream in try publish.fetch(descriptor) {
                let old = stream.guideGeneration
                if let value = assignments[stream.id], originalIDs[stream.id] == stream.epgChannelId {
                    stream.guideGeneration = value
                } else if let old, let sourceID = UUID(uuidString: String(old.prefix(36))),
                          !failed.contains(sourceID) && !lockedPlaylistIDs.contains(where: { stream.id.hasPrefix($0.uuidString) }) {
                    stream.guideGeneration = nil
                }
                if let value = stream.guideGeneration { retained.insert(value) }
            }
            try Task.checkCancellation()
            try publish.save()
            published = true
            for id in syncedSources { markSynced(id) }
            // Keep legacy guide rows until an upgrade has a usable replacement.
            if syncedSources.isEmpty || !failed.isEmpty || !lockedPrefixes.isEmpty { retained.insert("") }
            let keep = Array(retained)
            if keep.isEmpty {
                try publish.delete(model: EPGListing.self)
            } else {
                try publish.delete(model: EPGListing.self, where: #Predicate { !keep.contains($0.generation) })
            }
            try publish.save()
            return !syncedSources.isEmpty
        } catch {
            Self.recoverInterruptedSyncs(in: ModelContext(modelContainer))
            Logger.database.info("Guide refresh interrupted before completion")
            return false
        }
    }

    // Rows are invisible to guide lookups until their generation is published.
    // Save bounded batches so a large XMLTV file never builds up in memory.
    private func stage(_ url: URL, channels: Set<String>, generation: String) throws -> Set<String> {
        let started = Date()
        let interval = Perf.begin(.epgIngest)
        defer {
            Perf.end(interval)
            Logger.database.info("XMLTV parse and stage: \(Date().timeIntervalSince(started)) seconds")
        }
        var matched = Set<String>()
        var error: Error?
        let container = modelContainer
        let parsed = XMLTVParser.parse(fileURL: url) { batch in
            guard error == nil, !Task.isCancelled else { return }
            autoreleasepool {
                let context = ModelContext(container)
                context.autosaveEnabled = false
                for item in batch where channels.contains(item.channelId) {
                    let key = generation + "|" + item.channelId
                    let listing = EPGListing(id: "\(key)-\(Int(item.start.timeIntervalSince1970))",
                                             channelId: key, title: item.title, listingDescription: item.description,
                                             start: item.start, end: item.end, subtitle: item.subtitle,
                                             category: item.categories.isEmpty ? nil : item.categories.joined(separator: ", "))
                    listing.generation = generation
                    context.insert(listing)
                    matched.insert(item.channelId)
                }
                do { try context.save() } catch let failure { error = failure }
            }
        }
        if let error { throw error }
        return parsed > 0 ? matched : []
    }

    /// A source's XMLTV file, on disk and ready to ingest.
    private struct Download {
        let fileURL: URL
        /// Downloaded to a temp file this refresh owns (a local `file://`
        /// source is read in place and never removed).
        let isRemote: Bool
    }

    private func download(_ source: SourceInfo) async -> Download? {
        let started = Date()
        defer { Logger.database.info("XMLTV download: \(Date().timeIntervalSince(started)) seconds") }
        markStatus(source.id, .syncing)
        guard !source.url.isEmpty else {
            markStatus(source.id, .error)
            return nil
        }
        do {
            let isRemote = !(URL(string: source.url)?.isFileURL ?? false)
            let fileURL = try await client.downloadEPG(from: XtreamProviderDirectory.resolvedGuideURL(source.url))
            return Download(fileURL: fileURL, isRemote: isRemote || URL(string: source.url)?.standardizedFileURL != fileURL.standardizedFileURL)
        } catch {
            // Credential-free detail (never a URL) so it can be public in
            // user-exported diagnostic logs.
            let nsError = error as NSError
            let detail = (error as? M3UError)?.logDescription ?? "\(nsError.domain) \(nsError.code)"
            let sourceID = source.id
            Logger.database.warning("EPG source \(sourceID, privacy: .public) sync failed: \(detail, privacy: .public)")
            markStatus(source.id, Task.isCancelled ? .idle : .error)
            return nil
        }
    }

    private struct SourceInfo {
        let id: UUID
        let url: String
        let playlist: UUID?
    }

    // MARK: - Status bookkeeping

    private func markStatus(_ sourceID: UUID, _ status: SyncStatus) {
        updateSource(sourceID) { $0.syncStatus = status }
    }

    private func markSynced(_ sourceID: UUID) {
        updateSource(sourceID) {
            $0.syncStatus = .idle
            $0.lastSyncDate = Date()
        }
    }

    private func updateSource(_ sourceID: UUID, _ mutate: (EPGSource) -> Void) {
        let context = ModelContext(modelContainer)
        context.autosaveEnabled = false
        guard let source = try? context.fetch(
            FetchDescriptor<EPGSource>(predicate: #Predicate { $0.id == sourceID })
        ).first else { return }
        mutate(source)
        try? context.save()
    }

    /// Resets any source left `.syncing` by a process that died mid-refresh.
    /// `.syncing` is runtime-only, so a value observed at launch is stale.
    static func recoverInterruptedSyncs(in context: ModelContext) {
        let syncingRaw = SyncStatus.syncing.rawValue
        let descriptor = FetchDescriptor<EPGSource>(
            predicate: #Predicate { $0.syncStatusRaw == syncingRaw }
        )
        guard let stuck = try? context.fetch(descriptor), !stuck.isEmpty else { return }
        for source in stuck {
            source.syncStatus = .idle
        }
        try? context.save()
    }
}
