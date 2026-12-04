//
//  MainTabView.swift
//  Lume
//
//  Main tab-based navigation for the app
//

import OSLog
import SwiftData
import SwiftUI

struct MainTabView: View {
    #if os(iOS)
    @Environment(\.verticalSizeClass) private var verticalSizeClass
    @Environment(\.colorScheme) private var deviceScheme
    @AppStorage(AppAppearance.storageKey) private var displayModeRaw = AppAppearance.defaultValue.rawValue
    @AppStorage(DreamCASTVisualSettings.transparencyKey)
    private var surfaceTransparency = DreamCASTVisualSettings.defaultTransparency
    private var isLightDisplay: Bool {
        let mode = AppAppearance.resolve(displayModeRaw)
        return mode == .light || (mode == .system && deviceScheme == .light)
    }
    #endif
    @Environment(\.modelContext) private var modelContext
    @Environment(\.scenePhase) private var scenePhase
    // Optional so previews (which don't inject it) don't crash.
    @Environment(PlaylistSwitchModel.self) private var playlistSwitch: PlaylistSwitchModel?
    @Environment(ProfileManager.self) private var profileManager: ProfileManager?
    @Query private var playlists: [Playlist]
    /// Categories marked restricted, and categories hidden in Content
    /// Management. Fetched once here so a single source feeds the restriction
    /// context every content surface reads from the environment.
    @Query(filter: #Predicate<Category> { $0.isRestricted }) private var restrictedCategories: [Category]
    @Query(filter: #Predicate<Category> { $0.isHidden }) private var hiddenCategories: [Category]

    @AppStorage(SyncFrequency.storageKey) private var syncFrequencyRaw: String = SyncFrequency.defaultValue.rawValue
    @AppStorage(PlaylistSelectionStore.key) private var selectedPlaylistID: String = ""
    /// Whether the Sports tab appears in the tab bar (Settings toggle). When off,
    /// the hub is still reachable from the Home rail header.
    @AppStorage(SportsSyncService.tabEnabledKey) private var sportsTabEnabled = SportsSyncService.tabEnabledDefault

    /// Selected tab and the Movies/Series navigation stacks, shared so an
    /// `onOpenURL` deep link can switch tabs and push a detail screen.
    @State private var router = DeepLinkRouter()
    #if os(iOS)
    /// One owner for live streams across every iPhone tab and navigation page.
    /// Never create a player inside an unmounting tab.
    @State private var sharedLivePlayback = SportsZonePlaybackSession()
    @AppStorage("dreamcast.tv.autoResumeLastChannel") private var autoResumeLastChannel = true
    @State private var restoredLastLiveOnLaunch = false
    #endif

    /// The stream a `lume://resume` or `lume://play/...` (widget, Top Shelf)
    /// deep link asked to open. Presented directly here — the link can arrive
    /// on any tab — independent of any tab's own player cover.
    @State private var linkedMedia: PlayableMedia?

    /// Whether a `lume://downloads` deep link (a download Live Activity tap)
    /// asked for the downloads list. Presented as a sheet from here rather than
    /// pushed into Settings, so the link doesn't disturb whatever the user had
    /// open.
    @State private var showsDownloads = false
    #if os(macOS)
        @Environment(\.openWindow) private var openWindow
    #endif

    @State private var autoSyncQueue = AutoSyncQueue()
    @State private var premium = PremiumManager.shared

    /// Memo behind `contentRestriction` — see `ContentRestrictionMemo`.
    @State private var restrictionMemo = ContentRestrictionMemo()

    private var syncFrequency: SyncFrequency {
        SyncFrequency.resolve(syncFrequencyRaw)
    }

    /// The playlists the content tabs are showing, resolved rather than read
    /// raw: the stored id can name a deleted playlist, or Combined can fall back
    /// to its priority-1 member, and auto-sync has to follow every surface there.
    private var catalogScope: CatalogScope {
        playlists.scope(for: selectedPlaylistID, isPremium: premium.isPremium)
    }

    /// The content tabs in the tab bar: an isolated playlist's own choice
    /// (Settings › Library › Tabs), or in Combined every type a member
    /// contributes.
    private func visibleTabs(in scope: CatalogScope) -> Set<PlaylistTab> {
        scope.visibleTabs(isolatedHidden: playlists.primaryMember(of: scope)?.hiddenTabs ?? [])
    }

    private func showsTab(_ tab: AppTab) -> Bool {
        visibleTabs(in: catalogScope).showsTab(tab)
    }

    /// Whether the browse UI is covered: the sync cover, downloads, the add-device sheet (not a link
    /// still waiting for it), or a playlist / profile switch. Players, paywalls and Settings (a toolbar sheet this root can't see) report themselves.
    private var hasBlockingPresentation: Bool {
        hasOwnPresentation || router.presentedCloudPairing != nil
    }

    /// All of the above but the add-device sheet, which waits for these to clear.
    private var hasOwnPresentation: Bool {
        autoSyncQueue.coverPlaylist != nil
            || showsDownloads
            || playlistSwitch?.isSwitching == true
            || profileManager?.isSwitching == true
    }

    /// Hides categories (and their content) from every browse, Home and Search
    /// surface: the ones hidden in Content Management always, the restricted
    /// ones while a child profile is active.
    ///
    /// Routed through a memo: this root's body re-evaluates whenever any catalog
    /// write moves one of its `@Query`s, and constructing a `ContentRestriction`
    /// digests every excluded id — 433 of them on a real hidden-category set.
    /// The two id sets are cheap to rebuild and compare; the digest is not.
    private var contentRestriction: ContentRestriction {
        restrictionMemo.restriction(
            isActive: profileManager?.activeProfileIsChild ?? false,
            restricted: Set(restrictedCategories.map(\.id)),
            hidden: Set(hiddenCategories.map(\.id))
        )
    }

    /// The embedded player is a real stack row, NOT a safe-area overlay.
    /// Keep one video surface mounted above the TabView. Every tab and its
    /// navigation pages receive the remaining height, so no content sits
    /// underneath playback and tab switches cannot destroy the decoder.
    @ViewBuilder
    private func appPagesWithEmbeddedPlayer(
        selection: Binding<AppTab>, tabs: Set<PlaylistTab>
    ) -> some View {
        #if os(iOS)
            VStack(spacing: 0) {
                // Landscape needs the freed space for guide rows and drag gestures.
                // Keep the same live player mounted; only its layout becomes compact.
                if verticalSizeClass != .compact {
                    DreamCASTMobilePageHeading(title: mobileTitle(for: selection.wrappedValue))
                }
                if sharedLivePlayback.miniMedia != nil {
                    // This host never moves between page views. Keep the same
                    // decoder while the custom dock changes the content below.
                    SportsZoneMiniPlayer(session: sharedLivePlayback)
                        .frame(maxWidth: .infinity)
                }
                dreamCASTMobileContent(selection: selection, tabs: tabs)
                    // The guide owns the flexible height when the phone rotates.
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .layoutPriority(1)
                dreamCASTMobileDock(selection: selection, tabs: tabs)
            }
            .background { DreamCASTThemeBackground() }
        #else
            tabView(selection: selection, tabs: tabs)
        #endif
    }

    #if os(iOS)
    private func mobileTitle(for tab: AppTab) -> String {
        switch tab {
        case .liveTV: "Live TV"
        case .sports: "SportsZone"
        case .movies: "Movies"
        case .series: "Series"
        case .search: "Search"
        case .settings: "Settings"
        default: "DreamCAST TV"
        }
    }

    /// Portrait iOS navigation follows the six-tab tvOS design. Unlike the
    /// stock iPhone TabView, the sixth tab never disappears into a More menu.
    @ViewBuilder
    private func dreamCASTMobileContent(
        selection: Binding<AppTab>, tabs: Set<PlaylistTab>
    ) -> some View {
        switch selection.wrappedValue {
        case .liveTV:
            if tabs.showsTab(.liveTV) { LiveTVView() }
        case .sports:
            SportFrameMobile()
        case .movies:
            if tabs.showsTab(.movies) { MoviesView() }
        case .series:
            if tabs.showsTab(.series) { SeriesView() }
        case .search:
            SearchView().castMiniControllerInset()
        case .settings:
            SettingsView()
        default:
            LiveTVView()
        }
    }

    private func dreamCASTMobileDock(
        selection: Binding<AppTab>, tabs: Set<PlaylistTab>
    ) -> some View {
        let available: [(AppTab, String, String)] = [
            (.liveTV, "Live TV", "tv"),
            (.sports, "SportsZone", "trophy"),
            (.movies, "Movies", "film"),
            (.series, "Series", "square.stack"),
            (.search, "Search", "magnifyingglass"),
            (.settings, "Settings", "gearshape")
        ].filter { entry in
            switch entry.0 {
            case .liveTV, .movies, .series: tabs.showsTab(entry.0)
            default: true
            }
        }
        return HStack(spacing: 3) {
            ForEach(available.indices, id: \.self) { index in
                let (tab, title, symbol) = available[index]
                Button {
                    selection.wrappedValue = tab
                } label: {
                    VStack(spacing: verticalSizeClass == .compact ? 1 : 4) {
                        Image(systemName: symbol)
                            .font(.system(size: verticalSizeClass == .compact ? 16 : 19, weight: .semibold))
                        Text(title)
                            .font(.system(size: 9.5, weight: .semibold))
                            .lineLimit(1)
                            .minimumScaleFactor(0.75)
                    }
                    .foregroundStyle(selection.wrappedValue == tab || !isLightDisplay ? Color.white : Color.black)
                    .frame(maxWidth: .infinity, minHeight: verticalSizeClass == .compact ? 35 : 55)
                    .background {
                        if selection.wrappedValue == tab {
                            RoundedRectangle(cornerRadius: 15)
                                .fill(DreamCASTVisualSettings.theme.selectionAccent.opacity(max(0.38, 1 - surfaceTransparency * 0.65)))
                        }
                    }
                    .dreamCASTGlass(highlighted: selection.wrappedValue == tab, radius: 15)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(title)
                .accessibilityAddTraits(selection.wrappedValue == tab ? [.isSelected] : [])
            }
        }
        .padding(verticalSizeClass == .compact ? 2 : 5)
        .dreamCASTGlass(radius: 22)
        .padding(.horizontal, 10)
        .padding(.bottom, verticalSizeClass == .compact ? 0 : 4)
    }
    #endif

    #if os(iOS)
    @State private var launchStarted = Date()
    @State private var launchRefreshing = false
    @State private var startupFinished = false

    private var hasSavedChannels: Bool {
        var request = FetchDescriptor<LiveStream>(predicate: catalogScope.liveStreamPredicate())
        request.fetchLimit = 1
        return ((try? modelContext.fetchIdentifiers(request))?.isEmpty == false)
    }

    private func showCatalog() {
        guard !startupFinished else { return }
        startupFinished = true
        Logger.database.info("Launch channel browser ready: \(Date().timeIntervalSince(self.launchStarted)) seconds")
        if let launchURL { handleDeepLink(launchURL) }
    }

    @State private var launchURL: URL?
    #endif

    var body: some View {
        #if os(iOS)
        ZStack {
            if startupFinished || CommandLine.arguments.contains("-ui-testing") {
                browseBody
            } else {
                ZStack {
                    Color(red: 0.015, green: 0.035, blue: 0.075).ignoresSafeArea()
                    VStack(spacing: 24) {
                        Image("DreamCASTHeaderLogo")
                            .resizable()
                            .scaledToFit()
                            .frame(maxWidth: 220, maxHeight: 110)
                            .accessibilityLabel("DreamCAST TV")
                        ProgressView()
                            .tint(.white)
                        Text("Loading channels and TV guide…")
                            .foregroundStyle(.white)
                    }
                }
                .onOpenURL { launchURL = $0 }
                .task {
                    while !Task.isCancelled && !startupFinished {
                        if hasSavedChannels {
                            showCatalog()
                            return
                        }
                        do { try await Task.sleep(for: .milliseconds(350)) } catch { return }
                    }
                }
            }
        }
        .task {
            guard !CommandLine.arguments.contains("-ui-testing") else { return }
            let guide = EPGSyncService.shared
            guide.beginLaunchTiming(at: launchStarted)
            launchRefreshing = true
            guide.setAutoSyncQueued(true)
            guide.configure(container: modelContext.container)
            defer {
                launchRefreshing = false
                guide.setAutoSyncQueued(autoSyncQueue.isBusy)
                if !Task.isCancelled { enqueueDueSyncs(playlists.members(of: catalogScope)) }
            }
            if hasSavedChannels { showCatalog() }
            await Task.yield()
            let members = playlists.members(of: catalogScope).filter { !playlists.isLocked($0) }
            let started = Date()
            await autoSyncQueue.refreshForLaunch(members, container: modelContext.container)
            Logger.database.info("Launch playlist refresh: \(Date().timeIntervalSince(started)) seconds")
            guard !Task.isCancelled else { return }
            showCatalog()
            guide.finishLaunchRefresh()
        }
        #else
        browseBody
        #endif
    }

    private var browseBody: some View {
        @Bindable var router = router
        @Bindable var autoSyncQueue = autoSyncQueue
        let scope = catalogScope
        let tabs = visibleTabs(in: scope)
        return appPagesWithEmbeddedPlayer(selection: $router.selectedTab, tabs: tabs)
        #if os(tvOS)
            .disabled(blockingOverlayOwnsScreen || router.isQuickSwitchPresented)
            // Attached OUTSIDE `.disabled` so the same button closes the modal it
            // opened, and above the tabs but below every player: the engines are
            // presented as `fullScreenCover`s from inside a tab, so their own
            // `onPlayPauseCommand` sits above this one in the focused chain and is
            // never shadowed. The guard covers the plain overlays instead, which
            // tvOS focus reaches straight through.
            .onPlayPauseCommand {
                guard playPauseTogglesQuickSwitch else { return }
                router.isQuickSwitchPresented.toggle()
            }
        #endif
            .environment(router)
            .environment(autoSyncQueue)
            .environment(\.contentRestriction, contentRestriction)
            .catalogScope(scope, playlists: playlists)
            // A tab switch is the one browse interaction that has no scroll
            // view of its own to stamp from, and it is the moment a merge is
            // most expensive — the incoming tab is re-running its queries.
            .onChange(of: router.selectedTab) {
                ContentIndexingService.shared.noteUserInteraction()
            }
            // Hiding the tab on screen, or switching to a playlist (or a
            // Combined set) without it, would leave the selection pointing at
            // nothing.
            .onChange(of: PlaylistTab.encode(tabs), initial: true) {
                #if os(tvOS)
                    // Home is removed from the Apple TV tab bar.
                    if !isVisibleTVTab(router.selectedTab, tabs: tabs) {
                        router.selectedTab = [AppTab.liveTV, .movies, .series, .sports, .search, .settings]
                            .first { isVisibleTVTab($0, tabs: tabs) } ?? .settings
                    }
                #elseif os(iOS)
                    // The iPhone app starts on Live TV, with Home removed.
                    if router.selectedTab == .home || !showsTab(router.selectedTab) {
                        router.selectedTab = [AppTab.liveTV, .movies, .series]
                            .first(where: { showsTab($0) }) ?? .search
                    }
                #else
                    if !showsTab(router.selectedTab) {
                        router.selectedTab = .home
                    }
                #endif
            }
        #if os(iOS)
            .environment(sharedLivePlayback)
            .fullScreenCover(item: $sharedLivePlayback.fullScreenMedia, onDismiss: {
                sharedLivePlayback.returnedFromFullScreen()
            }) { media in
                FullScreenPlayerView(media: media, adopting: sharedLivePlayback.handle)
                    .environment(sharedLivePlayback)
            }
            .tabBarMinimizeOnScrollDownIfAvailable()
            .castMiniController { openLinkedMedia($0) }
        #endif
            .onOpenURL { url in
                handleDeepLink(url)
            }
        #if !os(macOS) && !os(iOS)
            // On iPhone the shared root session is the ONLY media presenter.
            // Other platforms retain their existing independent deep-link UI.
            .fullScreenCover(item: $linkedMedia) { media in
                FullScreenPlayerView(media: media)
            }
        #endif
            #if os(iOS)
            .task {
                // Apply saved user state after an existing catalog is opened.
                _ = try? DreamCASTLocalSettingsBackup.applyPendingViewingState(in: modelContext)
            }
            .onChange(of: playlists.map { "\($0.id)|\($0.syncStatusRaw)" }) { _, _ in
                // Sync imports content after restore. Retry saved favorites and
                // watch state when a playlist's sync phase changes.
                _ = try? DreamCASTLocalSettingsBackup.applyPendingViewingState(in: modelContext)
            }
            #endif
            #if os(iOS) || os(tvOS)
            .task(id: "\(scope.token)|\(playlists.map { "\($0.id)|\($0.syncStatusRaw)" }.joined(separator: ";"))") {
                // Run at launch, and retry after a catalog import finishes.
                // Do not replay an old live channel when VOD played last.
                restoreLastLiveChannelOnLaunch()
            }
            #endif
            // Check while the app stays open, not only on launch or foreground.
            // The queue and the saved sync interval decide which playlists are due.
            // SwiftUI cancels this task when the library view disappears.
            .task(id: playlists.map(\.id)) {
                while !Task.isCancelled {
                    do {
                        try await Task.sleep(for: .seconds(60))
                    } catch {
                        break
                    }
                    guard !Task.isCancelled else { break }
                    if scenePhase == .active {
                        enqueueDueSyncs(playlists)
                    }
                }
            }
            #if os(iOS)
            .onChange(of: playlists.map(\.id)) {
                enqueueDueSyncs(playlists)
            }
            #else
            .task(id: playlists.count) {
                // On launch (and whenever a playlist is added) sync the active
                // playlist if it is due, plus any playlist that has never synced.
                enqueueDueSyncs(playlists)
            }
            #endif
            .onChange(of: scope.token) {
                // On playlist switch, sync the newly selected one — or every due
                // Combined member — unless the switch asked to land in the
                // cached catalog instead. This is also where a playlist deferred
                // at launch for not being on screen gets its turn. Keyed on the
                // resolved scope rather than the stored selection, so a member
                // joining Combined, or Pro unlocking it, counts as a switch too.
                let deferred = playlistSwitch?.consumeDeferredDueSync() == true
                enqueueDueSyncs(deferred ? [] : playlists.members(of: catalogScope))
            }
            .onChange(of: scenePhase) { _, phase in
                // Returning to the foreground re-checks staleness — for a long-lived
                // app this is the practical equivalent of "on launch".
                if phase == .active {
                    enqueueDueSyncs(playlists)
                }
                // Coming back to `.active` also refreshes stale sports data.
                SportsSyncService.shared.isForeground = phase == .active
            }
            .syncCover(item: $autoSyncQueue.coverPlaylist) {
                autoSyncQueue.promoteNextIfIdle(scope: catalogScope, context: modelContext)
            }
            .onChange(of: autoSyncQueue.isBusy, initial: true) { _, busy in
                #if os(iOS)
                EPGSyncService.shared.setAutoSyncQueued(launchRefreshing || busy)
                #else
                EPGSyncService.shared.setAutoSyncQueued(busy)
                #endif
            }
            .onDisappear {
                // The queue goes with this view (deleting the last playlist
                // swaps the root back to onboarding); don't leave the guide
                // waiting on it.
                EPGSyncService.shared.setAutoSyncQueued(false)
            }
            .downloadsSheet(isPresented: $showsDownloads)
            .lumeCloudPairingSheet(router: router, rootIsCovered: hasOwnPresentation)
            .switchProgressOverlay(playlist: playlistSwitch, profile: profileManager)
            // The one fire point for the rating sheet. Here rather than at the
            // eleven player presentation sites: this view is the browse root,
            // so reaching it *is* the "player gone, nothing over it" condition.
            .appStoreReviewPrompt(isBlocked: hasBlockingPresentation)
            .reportsBrowseRootCovered(hasBlockingPresentation)
        #if os(tvOS)
            .overlay { tvOverlays }
        #endif
    }

    #if os(tvOS)
        /// The plain overlays layered over the tabs. One always-mounted container,
        /// so the fade is a transaction over this layer instead of over every
        /// animatable attribute in every live tab.
        private var tvOverlays: some View {
            ZStack {
                if let launch = router.multiViewLaunch {
                    MultiViewScreen(
                        seed: launch.seed,
                        onClose: { router.multiViewLaunch = nil }
                    )
                    // A launch's own id, so a grid started from a channel is a
                    // new view rather than the previous one re-rendered — which
                    // would keep the earlier session and drop the seed.
                    .id(launch.id)
                    .transition(.opacity)
                }

                if router.isQuickSwitchPresented {
                    // Built only while presented: a permanently mounted list of
                    // focusable rows would regrow the focus/AX responder walk
                    // that `activeOnly(_:selection:)` exists to contain.
                    TVQuickSwitchOverlay(router: router, playlists: playlists, scope: catalogScope)
                        .transition(.opacity)
                }
            }
            .animation(.easeInOut(duration: 0.2), value: router.isQuickSwitchPresented)
        }

        /// Checks tab visibility for Apple TV's compact top bar.
        private func isVisibleTVTab(_ tab: AppTab, tabs: Set<PlaylistTab>) -> Bool {
            switch tab {
            case .home: false
            case .liveTV, .movies, .series: tabs.showsTab(tab)
            case .sports: sportsTabEnabled
            case .search, .settings: true
            @unknown default: false
            }
        }

        private func tabView(selection: Binding<AppTab>, tabs: Set<PlaylistTab>) -> some View {
            TabView(selection: selection) {
                if tabs.showsTab(.liveTV) {
                    Tab(value: AppTab.liveTV) {
                        activeOnly(.liveTV, selection: selection.wrappedValue) { LiveTVView() }
                    } label: {
                        Text("Live TV")
                    }
                }

                if tabs.showsTab(.movies) {
                    Tab(value: AppTab.movies) {
                        activeOnly(.movies, selection: selection.wrappedValue) { MoviesView() }
                    } label: {
                        Text("Movies")
                    }
                }

                if tabs.showsTab(.series) {
                    Tab(value: AppTab.series) {
                        activeOnly(.series, selection: selection.wrappedValue) { SeriesView() }
                    } label: {
                        Text("Series")
                    }
                }

                if sportsTabEnabled {
                    Tab(value: AppTab.sports) {
                        activeOnly(.sports, selection: selection.wrappedValue) { SportFrameHome() }
                    } label: {
                        Text("Sports")
                    }
                }

                Tab(value: AppTab.search) {
                    activeOnly(.search, selection: selection.wrappedValue) { SearchView() }
                } label: {
                    Image(systemName: "magnifyingglass")
                }

                Tab(value: AppTab.settings) {
                    activeOnly(.settings, selection: selection.wrappedValue) { SettingsView() }
                } label: {
                    Image(systemName: "gear")
                }
            }
        }

        /// Whether something layered over the tabs owns the screen: tvOS focus is
        /// not clipped by z-order, so the tab bar and the cards behind a plain
        /// overlay would still take presses. The playlist switch is deliberately
        /// absent — it settles in under half a second, and disabling the tabs for
        /// it would move focus and hand it back somewhere else.
        private var blockingOverlayOwnsScreen: Bool {
            router.isMultiViewPresented
                || autoSyncQueue.coverPlaylist != nil
                || profileManager?.isSwitching == true
        }

        /// Whether Play/Pause may toggle the quick-switch modal right now. Off
        /// while a blocking overlay owns the screen, and off when neither column
        /// would have a focusable row — an empty modal over a disabled tab bar has
        /// nothing to hand focus to, and so nothing to deliver Menu either.
        private var playPauseTogglesQuickSwitch: Bool {
            if router.isQuickSwitchPresented {
                return true
            }
            guard !blockingOverlayOwnsScreen else { return false }
            return !playlists.isEmpty || profileManager?.isReady == true
        }

        /// tvOS `TabView` keeps every *visited* tab's view hierarchy alive, and
        /// each remote press triggers a focus/accessibility responder walk over
        /// the whole window — a device trace showed those walks dominating the
        /// EPG guide's scroll time once Home (hero + card rails) had been
        /// visited. Rendering only the selected tab keeps the walked hierarchy
        /// small; tab-local view state resets on switch, which is the usual
        /// tvOS behaviour anyway (navigation paths live in `DeepLinkRouter`
        /// and survive).
        @ViewBuilder
        private func activeOnly(_ tab: AppTab, selection: AppTab, @ViewBuilder content: () -> some View) -> some View {
            if selection == tab {
                content()
            } else {
                Color.clear
            }
        }
    #elseif os(iOS)
        /// Phone-first navigation. TV code above remains unchanged; macOS and
        /// visionOS retain the original tab layout below.
        private func tabView(selection: Binding<AppTab>, tabs: Set<PlaylistTab>) -> some View {
            TabView(selection: selection) {
                if tabs.showsTab(.liveTV) {
                    Tab("Live TV", systemImage: "antenna.radiowaves.left.and.right", value: AppTab.liveTV) {
                        IdleUnmountingTab(isSelected: selection.wrappedValue == .liveTV) { LiveTVView() }
                    }
                }

                // SportsZone stays second on the iPhone bottom dock.
                // The Apple TV tab order is defined in a separate tvOS branch.
                Tab("SportsZone", systemImage: "sportscourt", value: AppTab.sports) {
                    IdleUnmountingTab(isSelected: selection.wrappedValue == .sports) { SportFrameMobile() }
                }

                if tabs.showsTab(.movies) {
                    Tab("Movies", systemImage: "film", value: AppTab.movies) {
                        IdleUnmountingTab(isSelected: selection.wrappedValue == .movies) { MoviesView() }
                    }
                }

                if tabs.showsTab(.series) {
                    Tab("Shows", systemImage: "tv", value: AppTab.series) {
                        IdleUnmountingTab(isSelected: selection.wrappedValue == .series) { SeriesView() }
                    }
                }

                // Use a regular fifth tab, not the special search role. This
                // keeps all five destinations visible on iPhone.
                Tab("Search", systemImage: "magnifyingglass", value: AppTab.search) {
                    SearchView().castMiniControllerInset()
                }
            }
        }
    #else
        /// Search stays mounted: it holds only the query the viewer typed and a
        /// playlist lookup. The content tabs unmount after sitting unshown — see
        /// `IdleUnmountingTab`.
        private func tabView(selection: Binding<AppTab>, tabs: Set<PlaylistTab>) -> some View {
            TabView(selection: selection) {
                Tab("Home", systemImage: "house", value: AppTab.home) {
                    IdleUnmountingTab(isSelected: selection.wrappedValue == .home) { HomeView() }
                }

                if tabs.showsTab(.movies) {
                    Tab("Movies", systemImage: "film", value: AppTab.movies) {
                        IdleUnmountingTab(isSelected: selection.wrappedValue == .movies) { MoviesView() }
                    }
                }

                if tabs.showsTab(.series) {
                    Tab("Series", systemImage: "tv", value: AppTab.series) {
                        IdleUnmountingTab(isSelected: selection.wrappedValue == .series) { SeriesView() }
                    }
                }

                if tabs.showsTab(.liveTV) {
                    Tab("Live TV", systemImage: "antenna.radiowaves.left.and.right", value: AppTab.liveTV) {
                        IdleUnmountingTab(isSelected: selection.wrappedValue == .liveTV) { LiveTVView() }
                    }
                }

                if sportsTabEnabled {
                    Tab("Sports", systemImage: "sportscourt", value: AppTab.sports) {
                        IdleUnmountingTab(isSelected: selection.wrappedValue == .sports) { SportsHubView() }
                    }
                }

                // macOS 15's tab bar drops a `role: .search` tab entirely — even
                // with an explicit label (the previous workaround), the search tab
                // never renders, leaving no way to reach Search there. macOS 26
                // renders the role correctly, as do iOS/visionOS 18+, so only
                // macOS 15 falls back to a plain tab and every other system keeps
                // the dedicated search treatment.
                if #unavailable(macOS 26) {
                    Tab("Search", systemImage: "magnifyingglass", value: AppTab.search) {
                        SearchView()
                    }
                } else {
                    Tab(value: AppTab.search, role: .search) {
                        SearchView().castMiniControllerInset()
                    } label: {
                        Label("Search", systemImage: "magnifyingglass")
                    }
                }
            }
        }
    #endif

    // MARK: - Deep links

    /// Resolves a `lume://movie/{tmdbId}` / `lume://series/{tmdbId}` link to a
    /// catalog item, switches to the matching tab and pushes its detail screen.
    /// `play`/`open` links (from widgets and the Top Shelf) launch playback or
    /// a detail screen by catalog id. Silently ignores unknown links and titles
    /// not present in the catalog (e.g. a tmdbId that was never synced or
    /// enriched).
    private func handleDeepLink(_ url: URL) {
        guard let link = DeepLink(url: url) else { return }
        switch link {
        case let .movie(tmdbId):
            guard let movie = resolveMovie(tmdbId: tmdbId) else { return }
            openMovieDetail(movie)
        case let .series(tmdbId):
            guard let series = resolveSeries(tmdbId: tmdbId) else { return }
            openSeriesDetail(series)
        case .playMovie, .playEpisode, .playLive, .openSeries, .openMovie:
            handleWidgetLink(link)
        case .resume:
            // When a player session is already up, foregrounding the app is
            // all that's needed; otherwise reopen the last played stream where
            // it left off.
            guard NowPlayingService.shared.currentMedia == nil,
                  let media = PlaybackResumeStore.load() else { return }
            #if os(macOS)
                MacPlayerWindowRouter.shared.play(media, using: openWindow)
            #else
                openLinkedMedia(media)
            #endif
        case .downloads:
            // The download Live Activity was tapped.
            showsDownloads = true
        case let .cloudPair(code):
            // Ignored on tvOS: no camera to scan a pairing QR with.
            #if !os(tvOS)
                showsDownloads = false
                router.requestCloudPairing(code: code)
            #endif
        }
    }

    /// Handles a widget / Top Shelf link: `play` launches playback, `open`
    /// pushes a movie or series detail screen — both by catalog id.
    private func handleWidgetLink(_ link: DeepLink) {
        switch WidgetLinkResolver.resolve(link, in: modelContext, restriction: contentRestriction) {
        case let .play(media):
            // Mirrors the in-app play paths: external player hand-off first,
            // then a player window (macOS) or a full-screen cover.
            if ExternalPlayback.open(media) { return }
            #if os(macOS)
                MacPlayerWindowRouter.shared.play(media, using: openWindow)
            #else
                openLinkedMedia(media)
            #endif
        case let .openSeries(series):
            openSeriesDetail(series)
        case let .openMovie(movie):
            openMovieDetail(movie)
        case nil:
            break
        }
    }

    /// Every iOS source — live, movies, series, widgets and casts — enters
    /// the same app-root media session. VOD starts in the fixed video area,
    /// while live playback links preserve their previous full-screen action.
    private func openLinkedMedia(_ media: PlayableMedia) {
        #if os(iOS)
            sharedLivePlayback.tune(media, previewMode: .small)
            if media.isLive {
                sharedLivePlayback.openFullScreen()
            }
        #else
            linkedMedia = media
        #endif
    }

    /// Pushes a movie detail screen on the Movies tab — a no-op when the
    /// profile hides that tab.
    private func openMovieDetail(_ movie: Movie) {
        guard showsTab(.movies) else { return }
        router.selectedTab = .movies
        router.moviesPath = NavigationPath()
        router.moviesPath.append(movie)
    }

    /// Pushes a series detail screen on the Series tab — a no-op when the
    /// profile hides that tab.
    private func openSeriesDetail(_ series: Series) {
        guard showsTab(.series) else { return }
        router.selectedTab = .series
        router.seriesPath = NavigationPath()
        router.seriesPath.append(series)
    }

    /// Finds a movie by `tmdbId`, preferring a copy from the playlists on
    /// screen but falling back to any other playlist's copy the plan unlocks.
    /// Restricted categories stay hidden for a child profile.
    private func resolveMovie(tmdbId: Int) -> Movie? {
        let descriptor = FetchDescriptor<Movie>(predicate: #Predicate { $0.tmdbId == tmdbId })
        let restriction = contentRestriction
        let matcher = CatalogScope.Matcher(catalogScope)
        let matches = ((try? modelContext.fetch(descriptor)) ?? [])
            .filter { !restriction.hides(categoryID: $0.categoryId) && !playlists.isLocked(contentID: $0.id) }
        return matches.first { matcher.contains($0.id, .movies) } ?? matches.first
    }

    private func resolveSeries(tmdbId: Int) -> Series? {
        let descriptor = FetchDescriptor<Series>(predicate: #Predicate { $0.tmdbId == tmdbId })
        let restriction = contentRestriction
        let matcher = CatalogScope.Matcher(catalogScope)
        let matches = ((try? modelContext.fetch(descriptor)) ?? [])
            .filter { !restriction.hides(categoryID: $0.categoryId) && !playlists.isLocked(contentID: $0.id) }
        return matches.first { matcher.contains($0.id, .series) } ?? matches.first
    }

    // MARK: - Cold launch Live TV restore

    #if os(iOS) || os(tvOS)
    /// The app-root player is mounted across every tab. Restore at most once,
    /// after cached or freshly synced rows are available, without opening
    /// full screen or replacing any playback the viewer already started.
    private func restoreLastLiveChannelOnLaunch() {
        #if os(iOS)
        guard autoResumeLastChannel else { return }
        #endif
        guard !restoredLastLiveOnLaunch,
              LiveChannelHistory.shouldResumeLiveOnLaunch(),
              sharedLivePlayback.miniMedia == nil,
              sharedLivePlayback.fullScreenMedia == nil,
              !sharedLivePlayback.userStopped,
              visibleTabs(in: catalogScope).showsTab(.liveTV),
              let lastID = LiveChannelHistory.currentChannelId(),
              let stream = PlayerContentLookup.liveStream(lastID, in: modelContext),
              !stream.isHidden,
              !contentRestriction.hides(categoryID: stream.categoryId),
              let owner = playlists.owner(ofContentID: stream.id),
              catalogScope.members(for: .liveTV).contains(owner.id),
              let media = PlayableMedia.from(
                  stream: stream,
                  ownedByOneOf: playlists,
                  surfScope: LiveSurfScope(catalogScope)
              ) else { return }
        restoredLastLiveOnLaunch = true
        sharedLivePlayback.tune(media, previewMode: .small)
    }
    #endif

    // MARK: - Automatic sync

    /// A playlist the free plan locks never syncs.
    private func enqueueDueSyncs(_ candidates: [Playlist]) {
        #if os(iOS)
        guard !launchRefreshing else { return }
        #endif
        autoSyncQueue.enqueueDue(
            candidates.filter { !playlists.isLocked($0) },
            scope: catalogScope,
            frequency: syncFrequency,
            context: modelContext
        )
    }
}

// MARK: - Downloads sheet presentation

private extension View {
    /// Presents the downloads list as a sheet, in the same navigation + dismiss
    /// chrome Settings gives it. The download Live Activity's tap target, so it
    /// is reachable without disturbing whatever tab the user had open.
    @ViewBuilder
    func downloadsSheet(isPresented: Binding<Bool>) -> some View {
        #if os(tvOS)
            // tvOS has no downloads feature to show.
            self
        #else
            sheet(isPresented: isPresented) {
                NavigationStack {
                    DownloadsView()
                        .toolbar {
                            ToolbarItem(placement: .confirmationAction) {
                                Button("Done") { isPresented.wrappedValue = false }
                            }
                        }
                }
                #if os(macOS)
                // A `List` in a frameless macOS sheet collapses to zero
                // height, leaving the sheet rendering as a bare toolbar.
                .frame(minWidth: 480, minHeight: 440)
                #endif
            }
        #endif
    }
}

// MARK: - Sync cover presentation

private extension View {
    /// Presents the auto-sync progress UI as a blocking cover: a full-screen
    /// cover on iOS/tvOS (no swipe-to-dismiss), a sheet on macOS where
    /// `fullScreenCover` is unavailable.
    @ViewBuilder
    func syncCover(item: Binding<Playlist?>, onDismiss: @escaping () -> Void) -> some View {
        #if os(macOS)
            sheet(item: item, onDismiss: onDismiss) { playlist in
                SyncProgressView(playlist: playlist, autoStart: true)
                    .frame(minWidth: 420, minHeight: 480)
            }
        #else
            fullScreenCover(item: item, onDismiss: onDismiss) { playlist in
                SyncProgressView(playlist: playlist, autoStart: true)
            }
        #endif
    }
}

#Preview("No Playlists") {
    MainTabView()
}

#Preview("With Playlists") {
    MainTabView()
        .modelContainer(for: Playlist.self, inMemory: true) { result in
            if case let .success(container) = result {
                let playlist = Playlist(name: "My IPTV", serverURL: "http://example.com:8080", username: "user", password: "pass")
                container.mainContext.insert(playlist)
            }
        }
}
