//
//  AutoSyncQueue.swift
//  Lume
//
//  The playlists waiting to be auto-synced, run one at a time: in the blocking
//  progress cover, or behind the library for a Combined member that already
//  has content (`AutoSync.presentsCover`). `MainTabView` feeds it on launch,
//  switch and foreground; the library toolbar's Sync feeds it while Combined is
//  on screen.
//

import Foundation
import SwiftData

@MainActor
@Observable
final class AutoSyncQueue {
    /// The playlist shown in the blocking progress cover. Auto-sync is
    /// presented (not silent) so the user sees progress and waits for it to
    /// finish — most importantly right after adding a playlist, when the app
    /// would otherwise look empty and broken.
    var coverPlaylist: Playlist?

    /// The Combined member refreshing behind the library.
    private(set) var backgroundPlaylist: Playlist?

    private var pending: [Playlist] = []

    /// Keep a short retry delay after each attempt, rather than blocking a
    /// playlist for the entire app session. Long-running sessions must refresh
    /// again when their selected sync interval expires.
    private var attemptedAt: [UUID: Date] = [:]
    private let retryDelay: TimeInterval = 15 * 60

    /// The scope the latest request was made for; a background sync finishing
    /// promotes the next playlist against it.
    private var isCombined = false

    /// UI tests seed a fake playlist; auto-sync would present a blocking cover
    /// that can never succeed against the stub server, so skip it there.
    private let isDisabled = CommandLine.arguments.contains("-ui-testing")

    /// Whether anything is queued, in the cover or refreshing in the background.
    var isBusy: Bool {
        coverPlaylist != nil || backgroundPlaylist != nil || !pending.isEmpty
    }

    /// Record launch attempts in the same retry window as scheduled refreshes.
    func refreshForLaunch(_ members: [Playlist], container: ModelContainer) async {
        for playlist in members where playlist.syncEnabled {
            guard !Task.isCancelled else { return }
            await AutoSync.syncInBackground(playlist, container: container)
            attemptedAt[playlist.id] = Date()
        }
    }

    /// Enqueues every due playlist and starts the first one — the playlists on
    /// screen, plus any the viewer just added (see `AutoSync.shouldSync`).
    /// Covers the never-synced first launch (where `lastSyncDate == nil` makes a
    /// playlist due) as well as periodic refreshes. Combined members queue in
    /// priority order and run one at a time, never all at once.
    func enqueueDue(_ candidates: [Playlist], scope: CatalogScope, frequency: SyncFrequency, context: ModelContext) {
        guard !isDisabled else { return }
        let now = Date()
        // Do not enqueue an item already waiting or actively syncing, even if
        // its last attempt was long ago.
        let queued = Set(pending.map(\.id))
            .union([coverPlaylist?.id, backgroundPlaylist?.id].compactMap(\.self))
        for playlist in candidates.inPriorityOrder(of: scope) where AutoSync.shouldSync(
            playlist.autoSyncCandidate(in: scope),
            frequency: frequency,
            alreadyStarted: queued.contains(playlist.id)
                || attemptedAt[playlist.id].map { now.timeIntervalSince($0) < retryDelay } == true,
            now: now
        ) {
            attemptedAt[playlist.id] = now
            pending.append(playlist)
        }
        promoteNextIfIdle(scope: scope, context: context)
    }

    /// The library toolbar's Sync while Combined is on screen: the due members
    /// (or all of them when none is) through the same sequential queue.
    func enqueueManualMembers(scope: CatalogScope, playlists: [Playlist], frequency: SyncFrequency, context: ModelContext) {
        guard !isDisabled else { return }
        let queued = Set(pending.map(\.id))
            .union([coverPlaylist?.id, backgroundPlaylist?.id].compactMap(\.self))
        for playlist in AutoSync.manualMemberSyncs(playlists.members(of: scope), frequency: frequency)
            where !queued.contains(playlist.id)
        {
            attemptedAt[playlist.id] = Date()
            pending.append(playlist)
        }
        promoteNextIfIdle(scope: scope, context: context)
    }

    /// Starts the next queued playlist's sync when none is running. The
    /// `SyncProgressView` auto-starts the sync and dismisses itself on success;
    /// the cover's `onDismiss` calls back here to advance the queue, as does a
    /// finished background sync.
    func promoteNextIfIdle(scope: CatalogScope, context: ModelContext) {
        isCombined = scope.isCombined
        promoteNextIfIdle(context: context)
    }

    private func promoteNextIfIdle(context: ModelContext) {
        guard coverPlaylist == nil, backgroundPlaylist == nil, !pending.isEmpty else { return }
        let next = pending.removeFirst()
        // Keep the guide and playback usable during scheduled refreshes.
        // Only a playlist with no cached content needs the initial sync cover.
        let presentsCover = !AutoSync.hasContent(next.id, in: context)
        if presentsCover {
            coverPlaylist = next
        } else {
            backgroundPlaylist = next
            Task {
                await AutoSync.syncInBackground(next, container: context.container)
                backgroundPlaylist = nil
                promoteNextIfIdle(context: context)
            }
        }
    }
}
