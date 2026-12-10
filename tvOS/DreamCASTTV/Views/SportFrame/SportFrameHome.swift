#if os(tvOS)
import SwiftData
import SwiftUI

/// Connection result for the currently selected TheSportsDB tier.
/// A stored key means Premium is configured, not that the key is valid.
private enum SportsZoneAPIConnectionStatus: Equatable {
    case unchecked
    case checking
    case connected
    case invalidKey
    case rateLimited
    case unavailable
    case unexpectedResponse

    var title: String {
        switch self {
        case .unchecked: "Not checked"
        case .checking: "Checking connection…"
        case .connected: "Connected"
        case .invalidKey: "Premium key rejected"
        case .rateLimited: "Rate limit reached"
        case .unavailable: "Connection failed"
        case .unexpectedResponse: "Unexpected API response"
        }
    }

    var detail: String {
        switch self {
        case .unchecked: "Test access to TheSportsDB."
        case .checking: "Contacting TheSportsDB…"
        case .connected: "The DreamCAST master sports feed is ready."
        case .invalidKey: "Check your key or remove it to switch to Free."
        case .rateLimited: "Too many requests. Try again shortly."
        case .unavailable: "Check your connection and try again."
        case .unexpectedResponse: "The server returned data we could not verify."
        }
    }

    var symbol: String {
        switch self {
        case .connected: "checkmark.circle.fill"
        case .checking: "arrow.clockwise"
        case .unchecked: "questionmark.circle"
        case .invalidKey, .rateLimited, .unexpectedResponse: "exclamationmark.triangle.fill"
        case .unavailable: "wifi.exclamationmark"
        }
    }

    var tint: Color {
        switch self {
        case .connected: .green
        case .checking, .unchecked: .secondary
        case .invalidKey, .rateLimited, .unexpectedResponse, .unavailable: .orange
        }
    }
}

/// One focusable tile in a horizontal match shelf.
private struct SportsHubMatchCard: View {
    let event: SportEvent
    let score: SportFrameScore
    let badge: String
    let onSelect: () -> Void
    let onCenterChange: (CGFloat) -> Void
    let focusRequest: Int
    @FocusState private var focused: Bool

    @State private var crestTints: [URL: String] = [:]

    private var crests: Set<URL> { Set([event.homeBadge, event.awayBadge].compactMap { $0 }) }

    private func teamTint(_ name: String?, crest: URL?) -> Color {
        if let crest, let tint = TeamPalette.usableTint(fromHex: crestTints[crest]) { return tint }
        let hue = (name ?? "").utf8.reduce(0) { ($0 * 31 + Int($1)) % 360 }
        return Color(hue: Double(hue) / 360, saturation: 0.60, brightness: 0.56)
    }

    private var centerLabel: String {
        if badge == "Upcoming" { return event.timeLabel }
        guard let home = score.home?.trimmingCharacters(in: .whitespacesAndNewlines),
              let away = score.away?.trimmingCharacters(in: .whitespacesAndNewlines),
              !home.isEmpty, !away.isEmpty else { return "—" }
        return home + "–" + away
    }

    var body: some View {
        Button(action: onSelect) {
            VStack(alignment: .leading, spacing: 8) {
                ZStack {
                    teamTint(event.strAwayTeam, crest: event.awayBadge)
                    GeometryReader { bounds in
                        Path { path in
                            let size = bounds.size
                            path.move(to: .zero)
                            path.addLine(to: CGPoint(x: size.width * 0.59, y: 0))
                            path.addLine(to: CGPoint(x: size.width * 0.37, y: size.height))
                            path.addLine(to: CGPoint(x: 0, y: size.height))
                            path.closeSubpath()
                        }.fill(teamTint(event.strHomeTeam, crest: event.homeBadge))
                    }
                    LinearGradient(colors: [.black.opacity(0.22), .black.opacity(0.49)],
                                   startPoint: .top, endPoint: .bottom)
                    HStack(spacing: 8) {
                        TVFixedFocusIcon(url: event.homeBadge, systemName: "shield", size: 48)
                        Text(centerLabel)
                            .font(.system(size: 23, weight: .bold).monospacedDigit())
                            .lineLimit(1)
                            .minimumScaleFactor(0.65)
                            .frame(maxWidth: .infinity)
                        TVFixedFocusIcon(url: event.awayBadge, systemName: "shield", size: 48)
                    }
                    .padding(.horizontal, 10)
                    .padding(.top, 12)
                }
                .aspectRatio(1.93, contentMode: .fit)
                .clipShape(RoundedRectangle(cornerRadius: 12))
                .overlay(alignment: .topTrailing) {
                    Text(badge).font(.system(size: 17, weight: .bold))
                        .padding(.horizontal, 8).padding(.vertical, 3)
                        .background(badge == "Live" ? Color(red: 0.73, green: 0.13, blue: 0.24) : Color.black.opacity(0.82), in: RoundedRectangle(cornerRadius: 7))
                        .padding(8)
                }
                Text(event.name).font(.system(size: 22, weight: .semibold))
                    .lineLimit(2).frame(height: 58, alignment: .topLeading)
                    .padding(.horizontal, 6)
                Text(event.league).font(.system(size: 18)).foregroundStyle(.white.opacity(0.74)).lineLimit(1)
                    .padding(.horizontal, 6)
            }
            .foregroundStyle(.white)
            .padding(8)
            .containerRelativeFrame(.horizontal, count: 4, span: 1, spacing: 16)
            .background {
                RoundedRectangle(cornerRadius: 19)
                    .fill(Color(red: 0.035, green: 0.10, blue: 0.13))
                    .overlay {
                        if focused {
                            RoundedRectangle(cornerRadius: 19)
                                .fill(TVNeonTheme.iceBlue.opacity(0.30))
                        }
                    }
            }
            .overlay {
                RoundedRectangle(cornerRadius: 19)
                    .strokeBorder(focused ? TVNeonTheme.iceBlue : .clear, lineWidth: 3)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(SportsMatchButtonStyle())
        .focusEffectDisabled()
        .focused($focused)
        .task(id: crests) {
            let cache = SportsCrestTintCache.shared
            let known = await cache.cachedTints(for: crests)
            guard !Task.isCancelled else { return }
            crestTints = known
            let unseen = await cache.unseen(crests)
            let learned = await cache.learnTints(for: unseen)
            guard !Task.isCancelled else { return }
            crestTints.merge(learned) { _, new in new }
        }
        .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).midY } action: { onCenterChange($0) }
        .onChange(of: focusRequest) { _, value in
            if value > 0 { focused = true }
        }
    }
}

/// DreamCAST's SportsFrame presentation, using Lume's own playback and EPG index.
struct SportFrameHome: View {
    @Environment(\.modelContext) private var modelContext
    @Environment(\.contentRestriction) private var restriction
    @Environment(\.scenePhase) private var scenePhase
    @Environment(TVBackFocusCoordinator.self) private var backFocus: TVBackFocusCoordinator?
    @StateObject private var fixtures = FixtureStore()
    @State private var refreshRequest = 0
    @StateObject private var catalog = SportFrameCatalog()
    @AppStorage("sportFrameFollowedSportsV2") private var followedValue = "Soccer|Basketball|American Football"
    @AppStorage("sportFrameSportOrderV2") private var orderValue = "Soccer|Basketball|American Football|Tennis|Motorsport|Ice Hockey|Cricket"
    @AppStorage("sportFrameLeagueSelectionsV2") private var leagueValue = "{}"
    @Environment(DeepLinkRouter.self) private var router
    @State private var showingMultiViewPaywall = false
    @State private var page = 0
    @State private var dayOffset = 0
    @State private var selectedSport = "All Sports"
    @State private var selectedLeague = "All Leagues"
    @State private var expandedLeagueSport: String?
    @State private var apiSettingsExpanded = false
    @State private var sportsFollowExpanded = false
    @Environment(\.openTVMatch) private var openTVMatch
    @State private var selectedEvent: SportEvent?
    @State private var openedLeague: SportFrameLeagueRoute?
    @State private var sportsPlayback = SportsZonePlaybackSession()
    @Environment(SportsZonePlaybackSession.self) private var sharedPlayback: SportsZonePlaybackSession?

    private var activePlayback: SportsZonePlaybackSession {
        sharedPlayback ?? sportsPlayback
    }
    @State private var pendingMedia: PlayableMedia?
    @State private var premiumKeyInput = ""
    @State private var keyMessage: String?
    @State private var apiConnectionStatus: SportsZoneAPIConnectionStatus = .unchecked
    @State private var apiLastChecked: Date?
    /// A new ID cancels the previous test when changing or checking the key.
    @State private var apiCheckID = 0
    @FocusState private var focusedControl: FocusControl?
    @State private var sidebarRowCenters: [String: CGFloat] = [:]
    @State private var hubContentCenters: [HubFocusTarget: CGFloat] = [:]

    @State private var focusedMatchID: String?
    @State private var focusedMatchSerial = 0

    private enum HubFocusTarget: Hashable {
        case league
        case window(Int)
        case refresh
        case scoreboard(String)
        case match(String)
    }

    private func rememberSidebarCenter(_ id: String, _ y: CGFloat) {
        if sidebarRowCenters[id] != y { sidebarRowCenters[id] = y }
    }

    private func rememberContentCenter(_ target: HubFocusTarget, _ y: CGFloat) {
        if hubContentCenters[target] != y { hubContentCenters[target] = y }
    }

    private func nearestTarget<T: Hashable>(
        from y: CGFloat?, candidates: [T], centers: [T: CGFloat]
    ) -> T? {
        guard let first = candidates.first else { return nil }
        guard let y else { return first }
        return candidates.filter { centers[$0] != nil }.min {
            abs(centers[$0]! - y) < abs(centers[$1]! - y)
        } ?? first
    }

    private func moveFromSidebar(_ id: String, displayed: [SportEvent]) {
        let candidates: [HubFocusTarget] =
            [.league, .refresh, .window(-1), .window(0), .window(1)]
            + displayed.map { .match($0.idEvent) }
            + displayed.map { .scoreboard($0.idEvent) }
        guard let target = nearestTarget(
            from: sidebarRowCenters[id], candidates: candidates, centers: hubContentCenters
        ) else { return }
        switch target {
        case .league: focusedControl = .leagueMenu
        case .window(let window): focusedControl = .hubWindow(window)
        case .refresh: focusedControl = .refresh
        case .scoreboard(let id): focusedControl = .fixture(id)
        case .match(let id):
            focusedMatchID = id
            focusedMatchSerial += 1
        }
    }

    private enum FocusControl: Hashable {
        case tab(Int)
        case hubWindow(Int)
        case date
        case refresh
        case sport(String)
        case leagueMenu
        case fixture(String)
        case selectAll
        case selectNone
        case sportSetting(String)
    }

    @AppStorage(DreamCASTAccentTheme.storageKey)
    private var sportsAccentThemeRaw = DreamCASTAccentTheme.defaultValue.rawValue
    private var accent: Color {
        DreamCASTAccentTheme.resolve(sportsAccentThemeRaw).selectionAccent
    }
    private let fallbackSports = ["Soccer", "Basketball", "American Football", "Tennis", "Motorsport", "Ice Hockey", "Cricket", "Baseball", "Rugby", "Golf"]

    private var sportOrder: [String] {
        var seen = Set<String>()
        return (orderValue.split(separator: "|").map(String.init) + catalog.sports + fallbackSports)
            .filter { seen.insert($0).inserted }
    }

    private var followedSports: [String] {
        let saved = Set(followedValue.split(separator: "|").map(String.init))
        return sportOrder.filter { saved.contains($0) }
    }

    /// The sidebar only shows sports selected in SportsZone Settings.
    /// Their names and choices still come from the TheSportsDB catalog.
    private var sidebarSports: [String] {
        followedSports
    }

    /// Avoid requesting every category on the All Sports landing page.
    /// A chosen category loads on demand, even when it isn't followed.
    private var sportsForHub: [String] {
        selectedSport == "All Sports" ? followedSports : [selectedSport]
    }

    // Honor saved sports even if TheSportsDB has not loaded their catalog data.
    private var followedSportsForLeagueEditor: [String] {
        Array(Set(followedValue.split(separator: "|").map(String.init)))
            .sorted { $0.localizedStandardCompare($1) == .orderedAscending }
    }

    private var leagueSelections: [String: [String]] {
        guard let data = leagueValue.data(using: .utf8) else { return [:] }
        return (try? JSONDecoder().decode([String: [String]].self, from: data)) ?? [:]
    }

    private func selectedLeagueNames(for sport: String, available: [SportsCatalogLeague]) -> Set<String> {
        if let saved = leagueSelections[sport] { return Set(saved) }
        return Set(available.map(\.strLeague))
    }

    private func saveLeagueChoices(_ names: Set<String>?, for sport: String) {
        var choices = leagueSelections
        if let names { choices[sport] = names.sorted() }
        else { choices.removeValue(forKey: sport) }
        guard let data = try? JSONEncoder().encode(choices),
              let value = String(data: data, encoding: .utf8) else { return }
        leagueValue = value
    }

    /// Parse each kickoff once per sort, instead of constructing a date
    /// formatter during every O(n log n) comparison in All Sports.
    private func sortedHubEvents(_ events: [SportEvent], newestFirst: Bool = false) -> [SportEvent] {
        let fallback = newestFirst ? Date.distantPast : Date.distantFuture
        let keyed = events.map { (event: $0, kickoff: $0.startDate ?? fallback) }
        return keyed.sorted { lhs, rhs in
            if lhs.kickoff != rhs.kickoff {
                return newestFirst ? lhs.kickoff > rhs.kickoff : lhs.kickoff < rhs.kickoff
            }
            return lhs.event.idEvent < rhs.event.idEvent
        }.map { $0.event }
    }

    private var visibleEvents: [SportEvent] {
        // These values must be decoded/collected once, not for each event.
        // This matters when All Sports contains matches across many leagues.
        let selectedSports = Set(sportsForHub)
        let chosenLeagues = leagueSelections.mapValues { Set($0) }
        let allSports = selectedSport == "All Sports"
        let allLeagues = selectedLeague == "All Leagues"
        let matching = fixtures.events.filter { event in
            guard let sport = fixtures.eventSports[event.idEvent],
                  selectedSports.contains(sport) else { return false }
            guard allSports || selectedSport == sport else { return false }
            guard allLeagues || selectedLeague == event.league else { return false }
            return chosenLeagues[sport]?.contains(event.league) ?? true
        }
        return sortedHubEvents(matching)
    }

    private var visibleLeagues: [(String, [SportEvent])] {
        let grouped = Dictionary(grouping: visibleEvents, by: \.league)
        return grouped.keys.sorted { lhs, rhs in
            let left = grouped[lhs]?.first?.startDate ?? .distantFuture
            let right = grouped[rhs]?.first?.startDate ?? .distantFuture
            return left == right ? lhs < rhs : left < right
        }.map { ($0, grouped[$0] ?? []) }
    }

    private var availableLeagues: [String] {
        let sports = selectedSport == "All Sports" ? followedSports : [selectedSport]
        let names = sports.flatMap { sport -> [String] in
            // Explicit picks are shown even when a league has no match today.
            if let saved = leagueSelections[sport] { return saved }
            return fixtures.events.filter { fixtures.eventSports[$0.idEvent] == sport }.map(\.league)
        }
        return Array(Set(names)).sorted()
    }

    var body: some View {
        ZStack {
            // The app root paints a single continuous glow for all tabs.
            VStack(spacing: 0) {
                // A single player host remains mounted while the main page
                // and league pages exchange their scrollable content.
                // It occupies the same fixed, top position as the Live TV guide.
                // The tvOS app root hosts the same video on every tab.
                // Keep this local host only for standalone previews and iOS.
                if sharedPlayback == nil {
                    SportsZoneMiniPlayer(session: sportsPlayback)
                        .padding(.horizontal, 55)
                }

                if let openedLeague {
                    SportFrameLeagueDetailTV(
                        league: openedLeague,
                        playback: activePlayback,
                        onBack: { self.openedLeague = nil },
                        scores: fixtures
                    )
                } else if page == 0 {
                    // The mockup's stable two-column SportsZone hub. The
                    // player is owned by MainTabView and embedded in its hero.
                    sportsHubPage
                } else {
                    VStack(alignment: .leading, spacing: 22) {
                        // Keep the anchor outside the settings scroll view so the
                        // root player never follows a scrolled row over the menu.
                        HStack(alignment: .top, spacing: 40) {
                            VStack(alignment: .leading, spacing: 14) {
                                Text("SportsZone Settings")
                                    .font(.system(size: 36, weight: .bold))
                                Text("Manage sports, leagues and the sports data connection.")
                                    .font(.system(size: 21))
                                    .foregroundStyle(.secondary)
                                pageButton("Sports Hub", index: 0)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            if activePlayback.miniMedia != nil {
                                TVEmbeddedPlayerSlot()
                            }
                        }
                        .focusSection()

                        ScrollView {
                            settingsPage
                                .font(.system(size: 20))
                                .padding(4)
                                .padding(.bottom, 30)
                        }
                        .focusSection()
                    }
                    .padding(.horizontal, 55)
                    .padding(.top, 20)
                }
            }
        }
        // Match the Live TV guide's scene and handoff lifecycle. On a
        // non-adoptable engine, its cooldown prevents overlapping streams.
        // On an adopted KS/AV decoder, the video surface stays mounted.
        .guidePreviewSuspension(
            sportsPlayback.guidePreview,
            playingMedia: Binding(
                get: { sportsPlayback.fullScreenMedia },
                set: { sportsPlayback.fullScreenMedia = $0 }
            )
        )
        .fullScreenCover(item: $selectedEvent, onDismiss: presentPendingMedia) { event in
            SportFrameMatchSheet(event: event, onPlay: queueChannelPlayback)
        }
        .fullScreenCover(item: Binding(
            get: { sportsPlayback.fullScreenMedia },
            set: { sportsPlayback.fullScreenMedia = $0 }
        ), onDismiss: {
            sportsPlayback.returnedFromFullScreen()
        }) { media in
            FullScreenPlayerView(media: media, adopting: sportsPlayback.handle)
                .environment(sportsPlayback)
        }
        .paywall(isPresented: $showingMultiViewPaywall, highlight: .multiView)
        .task { await catalog.refresh() }
        .task(id: "\(refreshRequest)|\(dayOffset)|\(followedValue)|\(selectedSport)|\(page)|\(scenePhase == .active)") {
            guard page == 0, scenePhase == .active else { return }
            let selectedDay = Calendar.current.date(byAdding: .day, value: dayOffset, to: .now) ?? .now
            await fixtures.pollSportsZone(sports: sportsForHub, date: selectedDay)
        }
        .onChange(of: followedValue) { _, _ in
            // Reset the rail selection if the active sport was unfollowed.
            // All Sports and the in-page Settings entry remain accessible.
            if selectedSport != "All Sports" && !followedSports.contains(selectedSport) {
                selectedSport = "All Sports"
                selectedLeague = "All Leagues"
            } else if selectedLeague != "All Leagues" && !availableLeagues.contains(selectedLeague) {
                selectedLeague = "All Leagues"
            }
        }
        .onChange(of: leagueValue) { _, _ in
            if selectedLeague != "All Leagues" && !availableLeagues.contains(selectedLeague) {
                selectedLeague = "All Leagues"
            }
        }
        .onChange(of: page) { _, newPage in
            focusedControl = newPage == 0 ? .hubWindow(dayOffset) : .tab(newPage)
        }
        .onExitCommand {
            NotificationCenter.default.post(name: .dreamCASTReturnToTopMenu, object: nil)
        }
        // tvOS handles directional moves through the focus sections below.
        // No programmatic Up/Down moves compete with the system focus engine.
    }

    // MARK: - SportsZone NFL-hub layout

    /// Use real followed sports, saved league picks and live fixtures. The
    /// mockup's NFL / NBA / NHL labels are shortcuts, not hardcoded data.
    private func hubSportSymbol(_ sport: String) -> String {
        switch sport {
        case "American Football": "sportscourt"
        case "Basketball": "basketball"
        case "Baseball": "baseball"
        case "Ice Hockey": "hockey.puck"
        case "Soccer": "soccerball"
        case "Tennis": "tennis.racket"
        case "Golf": "figure.golf"
        case "Motorsport": "flag.checkered"
        case "Boxing": "figure.boxing"
        case "Mixed Martial Arts": "figure.martial.arts"
        default: "sportscourt"
        }
    }

    /// A league shortcut only becomes a league filter when the catalog
    /// actually has that league and the viewer follows it.
    private var hubRailItems: [TVSidebarRailItem] {
        // Only the sports marked as followed appear in the sidebar.
        var items: [TVSidebarRailItem] = [
            TVSidebarRailItem(
                id: "all", title: Text("All Sports"),
                icon: "square.grid.2x2",
                header: "Sports"
            ) {
                page = 0
                selectedSport = "All Sports"
                selectedLeague = "All Leagues"
            }
        ]

        for sport in sidebarSports {
            let id = "sport:" + sport
            items.append(TVSidebarRailItem(
                id: id, title: Text(sport),
                // Sport categories use sport symbols, not an unrelated
                // league badge such as NBA for all of Basketball.
                icon: hubSportSymbol(sport)
            ) {
                page = 0
                selectedSport = sport
                // A sport category must display all its chosen leagues.
                // Never silently turn Basketball into NBA, or Football into NFL.
                selectedLeague = "All Leagues"
            })
        }

        items.append(TVSidebarRailItem(
            id: "multiview", title: Text("Multi-View"), icon: "rectangle.split.2x2"
        ) {
            openMultiView()
        })
        items.append(TVSidebarRailItem(
            id: "settings", title: Text("SportsZone Settings"), icon: "gearshape"
        ) {
            page = 1
        })
        return items
    }

    private func openMultiView() {
        guard PremiumManager.shared.isPremium else {
            showingMultiViewPaywall = true
            return
        }
        let seed = activePlayback.miniMedia.map { [$0] } ?? []
        let matches = visibleEvents.filter {
            !SportsZoneScoreRefreshPolicy.isFinal(fixtures.score(for: $0).status)
        }
        router.multiViewLaunch = MultiViewLaunch(seed: seed, sportsEvents: matches)
    }

    private var hubSelectedRailID: String {
        page == 1 ? "settings" :
            (selectedSport == "All Sports" ? "all" : "sport:" + selectedSport)
    }

    private var sportsHubPage: some View {
        let selectedDate = Calendar.current.date(byAdding: .day, value: dayOffset, to: .now) ?? .now
        let events = fixtures.loadedDate.map { Calendar.current.isDate($0, inSameDayAs: selectedDate) } == true
            ? visibleEvents : []
        let live = events.filter { fixtures.isLive($0) }
        let remaining = events.filter { !fixtures.isLive($0) }
        let upcoming = remaining.filter { ($0.startDate ?? .distantFuture) > .now && !SportsZoneScoreRefreshPolicy.isFinal(fixtures.score(for: $0).status) }
        return HStack(alignment: .top, spacing: TVSidebarRail.paneSpacing) {
            TVSidebarRail(
                items: hubRailItems,
                selectedID: hubSelectedRailID,
                preserveGeometricEntry: true,
                onMoveRight: { id in moveFromSidebar(id, displayed: events) },
                onRowCenterChange: { id, y in rememberSidebarCenter(id, y) }
            )
            VStack(alignment: .leading, spacing: 22) {
                sportsHubHero(date: selectedDate)
                ScrollView(.vertical) {
                    LazyVStack(alignment: .leading, spacing: 22) {
                        if fixtures.loading {
                            ProgressView("Loading sports fixtures…")
                        }
                        if let error = fixtures.error {
                            Text(error).foregroundStyle(.orange).font(.system(size: 18))
                        }
                        if dayOffset == 0 || !live.isEmpty {
                            matchShelf("Happening Now", events: live, badge: "Live")
                        }
                        if dayOffset >= 0 || !upcoming.isEmpty {
                            matchShelf("Coming Up", events: upcoming, badge: "Upcoming")
                        }
                        if dayOffset < 0 && events.isEmpty && !fixtures.loading {
                            Text("No matches").foregroundStyle(.secondary)
                        }
                        let bySport = Dictionary(grouping: events) { fixtures.eventSports[$0.idEvent] ?? $0.strSport ?? "" }
                        ForEach(sportsForHub, id: \.self) { sport in
                            if let matches = bySport[sport] {
                                scoreboardShelf(sport: sport, matches: matches)
                            }
                        }
                    }
                    .padding(.bottom, 78)
                }
                .focusSection()
            }
            .padding(.horizontal, 6)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
        .padding(.horizontal, 35)
        .padding(.top, 14)
        .padding(.bottom, 18)
    }

    private func selectFixture(_ event: SportEvent) {
        var match = event
        if SportsZoneScoreRefreshPolicy.isFinal(fixtures.score(for: event).status) {
            match.strStatus = "FT"
        }
        if let openTVMatch { openTVMatch(match) } else { selectedEvent = match }
    }

    private func scoreboardShelf(sport: String, matches: [SportEvent]) -> some View {
        let leagues = Dictionary(grouping: matches, by: \.league)
        return VStack(alignment: .leading, spacing: 12) {
            Text("\(sport) scoreboards").font(.system(size: 29, weight: .bold))
            ScrollView(.horizontal) {
                HStack(alignment: .top, spacing: 16) {
                    ForEach(leagues.keys.sorted(), id: \.self) { league in
                        if let games = leagues[league], let first = games.first {
                            let badge = first.leagueBadge ?? catalog.badgeURL(for: league, sport: sport, idLeague: first.idLeague)
                            VStack(alignment: .leading, spacing: 4) {
                                Button {
                                    openedLeague = SportFrameLeagueRoute(leagueID: first.idLeague ?? catalog.leagueID(for: league, sport: sport),
                                                                        leagueName: league, sport: sport, badgeURL: badge)
                                } label: {
                                    HStack(spacing: 10) {
                                        TVFixedFocusIcon(url: badge, systemName: "trophy", size: 29)
                                        Text(league).font(.system(size: 21, weight: .bold)).fixedSize(horizontal: false, vertical: true)
                                        Spacer(minLength: 0)
                                    }
                                }
                                .buttonStyle(ScoreboardButtonStyle())
                                ScoreboardMatchList(games: games) { event in
                                    scoreboardRow(event)
                                }
                            }
                            .padding(8)
                            .frame(width: 559.5, alignment: .leading)
                            .background(.black.opacity(0.40), in: RoundedRectangle(cornerRadius: 18))
                            .overlay { RoundedRectangle(cornerRadius: 18).strokeBorder(accent.opacity(0.65)) }
                        }
                    }
                }
            }
            .scrollIndicators(.hidden)
            .focusSection()
        }
    }

    private func scoreboardRow(_ event: SportEvent) -> some View {
        let score = fixtures.score(for: event)
        return Button {
            selectFixture(event)
        } label: {
            HStack(spacing: 7) {
                TVFixedFocusIcon(url: event.homeBadge, systemName: "shield", size: 26)
                TVFixedFocusIcon(url: event.awayBadge, systemName: "shield", size: 26)
                Group {
                    if let home = event.strHomeTeam, !home.isEmpty,
                       let away = event.strAwayTeam, !away.isEmpty {
                        Text("\(home) vs \(away)")
                    } else {
                        Text(event.name)
                    }
                }
                .lineLimit(nil)
                .multilineTextAlignment(.leading)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
                HStack(spacing: 6) {
                    if SportsZoneScoreRefreshPolicy.isFinal(score.status) {
                        Text("FT").font(.caption.bold())
                    }
                    if let home = score.home, let away = score.away {
                        Text(home + "–" + away)
                    } else if !SportsZoneScoreRefreshPolicy.isFinal(score.status) {
                        Text(event.timeLabel)
                    }
                }
                .fixedSize()
                .monospacedDigit()
                .foregroundStyle(fixtures.isLive(event) ? accent : Color.white)
            }
            .font(.system(size: 18))
        }
        .buttonStyle(ScoreboardButtonStyle())
        .focused($focusedControl, equals: .fixture(event.idEvent))
        .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).midY } action: {
            rememberContentCenter(.scoreboard(event.idEvent), $0)
        }
        .onDisappear { hubContentCenters.removeValue(forKey: .scoreboard(event.idEvent)) }
    }

    private func matchShelf(_ title: String, events: [SportEvent], badge: String) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(title).font(.system(size: 32, weight: .bold))
            if events.isEmpty && !fixtures.loading {
                Text("No matches").font(.system(size: 19)).foregroundStyle(.secondary)
            } else {
                ScrollView(.horizontal) {
                    LazyHStack(alignment: .top, spacing: 16) {
                        ForEach(events) { event in
                            let score = fixtures.score(for: event)
                            SportsHubMatchCard(event: event, score: score,
                                badge: badge,
                                onSelect: {
                                    selectFixture(event)
                                }, onCenterChange: { y in
                                    if event.idEvent == events.first?.idEvent {
                                        rememberContentCenter(.match(event.idEvent), y)
                                    }
                                }, focusRequest: focusedMatchID == event.idEvent ? focusedMatchSerial : 0)
                        }
                    }
                    .scrollTargetLayout()
                }
                .scrollTargetBehavior(.viewAligned)
                .scrollIndicators(.hidden)
                .focusSection()
            }
        }
    }

    private func sportsHubHero(date: Date) -> some View {
        HStack(alignment: .top, spacing: 18) {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Text(date, format: .dateTime.month(.abbreviated).day().year())
                    if let updated = fixtures.lastScheduleUpdate {
                        Text("· Updated \(updated.formatted(date: .omitted, time: .shortened))")
                    }
                }
                .font(.system(size: 19))
                HubToolbarLayout {
                    Menu {
                        Button("All leagues") { selectedLeague = "All Leagues" }
                        ForEach(availableLeagues, id: \.self) { league in
                            Button(league) { selectedLeague = league }
                        }
                    } label: {
                        Text(selectedLeague)
                    }
                    .buttonStyle(HubToolbarStyle())
                    .focused($focusedControl, equals: .leagueMenu)
                    .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).midY } action: { rememberContentCenter(.league, $0) }

                    Button { refreshRequest += 1 } label: { Label("Refresh", systemImage: "arrow.clockwise") }
                        .buttonStyle(HubToolbarStyle())
                        .focused($focusedControl, equals: .refresh)
                        .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).midY } action: { rememberContentCenter(.refresh, $0) }

                    dayButton("Yesterday", offset: -1)
                    dayButton("Today", offset: 0)
                    dayButton("Tomorrow", offset: 1)
                }
                .focusSection()
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            Group {
                if activePlayback.miniMedia != nil {
                    TVEmbeddedPlayerSlot()
                } else {
                    VStack(spacing: 15) {
                        Image(systemName: "play.tv")
                            .font(.system(size: 52))
                        Text("Select a matched channel to watch")
                            .font(.system(size: 20, weight: .semibold))
                    }
                    .foregroundStyle(.white.opacity(0.64))
                    .frame(width: TVEmbeddedPlayerSlot.picture.videoWidth, height: TVEmbeddedPlayerSlot.picture.height)
                    .background(TVNeonTheme.glass, in: Rectangle())
                    .overlay {
                        Rectangle()
                            .strokeBorder(TVNeonTheme.iceBlue.opacity(0.42), lineWidth: 1)
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .topLeading)
    }

    private func dayButton(_ title: String, offset: Int) -> some View {
        Button { dayOffset = offset } label: { Label(title, systemImage: offset < 0 ? "clock.arrow.circlepath" : "calendar") }
            .buttonStyle(HubToolbarStyle(selected: dayOffset == offset))
            .focused($focusedControl, equals: .hubWindow(offset))
            .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).midY } action: { rememberContentCenter(.window(offset), $0) }
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 25) {
            HStack {
                Spacer()
                HStack(spacing: 24) {
                    pageButton("Sports", index: 0)
                    pageButton("Settings", index: 1)
                }
                Spacer()
            }
            .padding(.bottom, 10)
            .focusSection()

            HStack(alignment: .center) {
                VStack(alignment: .leading, spacing: 5) {
                    Text("SportsZone").font(.system(size: 53, weight: .bold, design: .rounded))
                    Text("Happening now & coming up").font(.title3).foregroundStyle(.secondary)
                }
                Spacer()
                if page == 0 {
                    Picker("Day", selection: $dayOffset) {
                        Text("Yesterday").tag(-1)
                        Text("Today").tag(0)
                        Text("Tomorrow").tag(1)
                    }
                    .pickerStyle(.segmented)
                    .frame(width: 650)
                    .focused($focusedControl, equals: .date)
                }
                Button { refreshRequest += 1 } label: {
                    Text(Image(systemName: "arrow.clockwise"))
                        .font(.system(size: 24, weight: .semibold))
                        .frame(width: 32, height: 34)
                }
                    .accessibilityLabel("Refresh sports")
                    .buttonStyle(SportsZonePillStyle())
                    .focused($focusedControl, equals: .refresh)
            }
            .focusSection()
            if page == 0 {
                HStack(spacing: 20) {
                    ScrollView(.horizontal) {
                        HStack(spacing: 12) {
                            sportButton("All Sports")
                            ForEach(followedSports, id: \.self) { sport in sportButton(sport) }
                        }
                    }
                    .scrollIndicators(.hidden)

                    Menu {
                        Button("All Leagues") { selectedLeague = "All Leagues" }
                        ForEach(availableLeagues, id: \.self) { league in
                            Button(league) { selectedLeague = league }
                        }
                    } label: {
                        HStack(spacing: 18) {
                            Text(selectedLeague)
                                .lineLimit(1)
                            Image(systemName: "chevron.down")
                        }
                        .frame(maxWidth: 275)
                    }
                    .buttonStyle(SportsZonePillStyle())
                    .focused($focusedControl, equals: .leagueMenu)
                }
                .focusSection()
            }
        }
    }

    private func pageButton(_ name: String, index: Int) -> some View {
        Button(name) { page = index }
            .buttonStyle(SportsZonePillStyle(isSelected: page == index))
            .focused($focusedControl, equals: .tab(index))
    }

    private func sportButton(_ sport: String) -> some View {
        let selected = selectedSport == sport
        return Button(sport) {
            selectedSport = sport
            selectedLeague = "All Leagues"
        }
        .buttonStyle(SportsZonePillStyle(isSelected: selected))
        .focused($focusedControl, equals: .sport(sport))
    }

    private var matchesPage: some View {
        VStack(alignment: .leading, spacing: 25) {
            if fixtures.loading { ProgressView("Loading matches…") }
            if let error = fixtures.error { Text(error).foregroundStyle(.orange) }
            if visibleEvents.isEmpty && !fixtures.loading {
                Text("No fixtures available. Choose more sports in Settings.")
                    .foregroundStyle(.secondary).padding(30)
            }

            // Two league tables per row, each anchored to the top of its grid cell.
            LazyVGrid(columns: [.init(.flexible(), alignment: .top), .init(.flexible(), alignment: .top)],
                      alignment: .leading, spacing: 24) {
                ForEach(visibleLeagues, id: \.0) { league, events in
                    VStack(alignment: .leading, spacing: 12) {
                        let first = events[0]
                        let sport = fixtures.eventSports[first.idEvent] ?? first.strSport ?? ""
                        let leagueID = first.idLeague ?? catalog.leagueID(for: league, sport: sport)
                        let logoURL = first.leagueBadge ?? catalog.badgeURL(
                            for: league, sport: sport, idLeague: leagueID
                        )
                        Button {
                            openedLeague = SportFrameLeagueRoute(
                                leagueID: leagueID, leagueName: league,
                                sport: sport, badgeURL: logoURL
                            )
                        } label: {
                            HStack(spacing: 17) {
                                AsyncImage(url: logoURL) { image in
                                    image.resizable().scaledToFit()
                                } placeholder: {
                                    Image(systemName: "shield.lefthalf.filled")
                                }
                                .frame(width: 62, height: 62)
                                Text(league).font(.system(size: 30, weight: .bold)).lineLimit(1)
                                Spacer(minLength: 0)
                                Image(systemName: "chevron.right").font(.title3)
                            }
                            .padding(.horizontal, 22)
                            .frame(height: 92)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(
                                LinearGradient(
                                    colors: [accent.opacity(0.67), DreamCASTVisualSettings.theme.color.opacity(0.16)],
                                    startPoint: .leading, endPoint: .trailing
                                ),
                                in: RoundedRectangle(cornerRadius: 18)
                            )
                        }
                        .buttonStyle(TVCardButtonStyle(focusScale: 1.02))
                        .accessibilityLabel("Open \(league) league page")
                        .task(id: leagueID ?? league) {
                            if first.leagueBadge == nil {
                                await catalog.loadBadge(for: league, sport: sport, idLeague: leagueID)
                            }
                        }

                        ForEach(events) { event in
                            Button {
                                selectFixture(event)
                            } label: {
                                SportFrameFixtureCard(
                                    event: event,
                                    score: fixtures.score(for: event),
                                    isLive: fixtures.isLive(event)
                                )
                            }
                                .buttonStyle(TVCardButtonStyle(focusScale: 1.03))
                                .focused($focusedControl, equals: .fixture(event.idEvent))
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .topLeading)
                }
            }
            .focusSection()
        }
    }

    private var settingsPage: some View {
        VStack(alignment: .leading, spacing: 22) {
            sportsDBAPISettings
            Divider()

            Button {
                sportsFollowExpanded.toggle()
                // When collapsing, remove focus from any child now hidden.
                if !sportsFollowExpanded { focusedControl = nil }
            } label: {
                HStack(spacing: 18) {
                    Text("Which sports you follow").font(.system(size: 25, weight: .semibold))
                    Spacer()
                    Text("\(followedSports.count) selected")
                        .font(.system(size: 20)).foregroundStyle(.secondary)
                    Text(Image(systemName: sportsFollowExpanded ? "chevron.up" : "chevron.down"))
                        .font(.system(size: 21, weight: .semibold))
                }
                .padding(15)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .buttonStyle(TVSelectionRowButtonStyle())
            .focusSection()

            if sportsFollowExpanded {
                HStack {
                    Button("Select All") { followedValue = sportOrder.joined(separator: "|") }
                        .buttonStyle(TVSelectionRowButtonStyle())
                        .focused($focusedControl, equals: .selectAll)
                    Button("Select None") { followedValue = "" }
                        .buttonStyle(TVSelectionRowButtonStyle())
                        .focused($focusedControl, equals: .selectNone)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .focusSection()
                LazyVGrid(columns: [.init(.flexible()), .init(.flexible()), .init(.flexible())], spacing: 12) {
                    ForEach(sportOrder, id: \.self) { sport in
                        let selected = followedSports.contains(sport)
                        Button {
                            var saved = Set(followedValue.split(separator: "|").map(String.init))
                            if selected { saved.remove(sport) } else { saved.insert(sport) }
                            followedValue = sportOrder.filter { saved.contains($0) }.joined(separator: "|")
                        } label: {
                            HStack(spacing: 9) {
                                Text(Image(systemName: selected ? "checkmark.circle.fill" : "circle"))
                                    .font(.system(size: 20))
                                    .frame(width: 26, height: 27)
                                Text(sport)
                            }
                                .frame(maxWidth: .infinity, alignment: .leading).padding(8)
                        }
                        .buttonStyle(TVSelectionRowButtonStyle())
                        .focused($focusedControl, equals: .sportSetting(sport))
                    }
                }
                .focusSection()
            }
            Text("Which leagues you follow").font(.system(size: 25, weight: .semibold)).padding(.top, 22)
            Text("Choose a sport to pick its leagues. All leagues are followed until you change them.")
                .foregroundStyle(.secondary)
            if let message = catalog.message {
                Text(message).foregroundStyle(.orange)
            }
            ForEach(followedSportsForLeagueEditor, id: \.self) { sport in
                let leagues = catalog.leagues(for: sport)
                VStack(alignment: .leading, spacing: 12) {
                    Button {
                        expandedLeagueSport = expandedLeagueSport == sport ? nil : sport
                    } label: {
                        HStack(spacing: 16) {
                            Text(sport).font(.system(size: 23, weight: .semibold))
                            Spacer()
                            let selectedCount = selectedLeagueNames(for: sport, available: leagues).count
                            Text(leagues.isEmpty ? "No leagues found" : "\(selectedCount) of \(leagues.count) leagues")
                                .foregroundStyle(.secondary)
                            Text(Image(systemName: expandedLeagueSport == sport ? "chevron.up" : "chevron.down"))
                        }
                        .padding(14)
                    }
                    .buttonStyle(TVSelectionRowButtonStyle())

                    if expandedLeagueSport == sport {
                        if leagues.isEmpty {
                            Text("No leagues are listed for this sport yet.").foregroundStyle(.secondary)
                        } else {
                            HStack {
                                Button("Select All") { saveLeagueChoices(nil, for: sport) }
                                    .buttonStyle(TVSelectionRowButtonStyle())
                                Button("Select None") { saveLeagueChoices([], for: sport) }
                                    .buttonStyle(TVSelectionRowButtonStyle())
                            }
                            LazyVGrid(columns: [.init(.flexible()), .init(.flexible()), .init(.flexible())], spacing: 10) {
                                ForEach(leagues) { league in
                                    let selected = selectedLeagueNames(for: sport, available: leagues)
                                        .contains(league.strLeague)
                                    Button {
                                        var names = selectedLeagueNames(for: sport, available: leagues)
                                        if selected { names.remove(league.strLeague) }
                                        else { names.insert(league.strLeague) }
                                        saveLeagueChoices(names.count == leagues.count ? nil : names, for: sport)
                                    } label: {
                                        Label(league.strLeague,
                                              systemImage: selected ? "checkmark.circle.fill" : "circle")
                                            .lineLimit(2)
                                            .frame(maxWidth: .infinity, alignment: .leading)
                                            .padding(8)
                                    }
                                    .buttonStyle(TVSelectionRowButtonStyle())
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /// First section of the tvOS SportsZone settings page. It tests the
    /// selected tier rather than treating a saved key as proof of access.
    private var sportsDBAPISettings: some View {
        VStack(alignment: .leading, spacing: 16) {
            Button {
                apiSettingsExpanded.toggle()
            } label: {
                HStack(spacing: 20) {
                    Text("\(Image(systemName: "network"))  DreamCAST Sports API")
                        .font(.system(size: 25, weight: .semibold))
                    Spacer()
                    Text("Shared")
                        .font(.system(size: 20, weight: .semibold))
                        .foregroundStyle(accent)
                        .padding(.horizontal, 18)
                        .padding(.vertical, 10)
                        .background(accent.opacity(0.18), in: Capsule())
                    Image(systemName: apiSettingsExpanded ? "chevron.up" : "chevron.down")
                        .font(.system(size: 21, weight: .semibold))
                        .accessibilityHidden(true)
                }
                .padding(15)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .buttonStyle(TVSelectionRowButtonStyle())
            .onMoveCommand { direction in
                guard direction == .up, activePlayback.miniMedia != nil else { return }
                // The player lives outside this scroll view's focus hierarchy.
                Task { @MainActor in
                    backFocus?.requestPlayerFocus()
                }
            }
            .accessibilityValue(apiSettingsExpanded ? "Expanded" : "Collapsed")

            if apiSettingsExpanded {
                HStack(alignment: .center, spacing: 16) {
                    Image(systemName: apiConnectionStatus.symbol)
                        .font(.system(size: 21, weight: .semibold))
                        .foregroundStyle(apiConnectionStatus.tint)
                    VStack(alignment: .leading, spacing: 6) {
                        Text(apiConnectionStatus.title)
                            .font(.system(size: 20, weight: .semibold))
                        Text(apiConnectionStatus.detail)
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                    if apiConnectionStatus == .checking { ProgressView() }
                }

                if let apiLastChecked {
                    Text("Last checked: \(apiLastChecked.formatted(date: .abbreviated, time: .shortened))")
                        .font(.system(size: 18))
                        .foregroundStyle(.secondary)
                }

                Text("Shared scores and schedules do not require a personal API key. The optional key below is for league details, broadcast listings, artwork and highlights until those features move to the shared server.")
                    .foregroundStyle(.secondary)

                SecureField("Optional legacy API key", text: $premiumKeyInput)
                    .textContentType(.password)

                HStack(spacing: 16) {
                    Button("Save Key") {
                        if SportsDBAccess.save(premiumKeyInput) {
                            premiumKeyInput = ""
                            keyMessage = "Premium key saved."
                            apiCheckID += 1
                        } else {
                            keyMessage = "Enter a valid Premium API key."
                        }
                    }
                    Button("Remove Key") {
                        SportsDBAccess.remove()
                        premiumKeyInput = ""
                        keyMessage = "Legacy key removed. Shared scores and schedules are unchanged."
                        apiCheckID += 1
                    }
                    Button("Test Connection") {
                        apiCheckID += 1
                    }
                    .disabled(apiConnectionStatus == .checking)
                }
                .buttonStyle(TVSelectionRowButtonStyle())
                .focusSection()

                if let keyMessage {
                    Text(keyMessage).foregroundStyle(.secondary)
                }
            }
        }
        .padding(24)
        .background(.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 20))
        // The panel is mounted only on the Settings page. Re-test on entry,
        // and after Save, Remove, or an explicit Test Connection action.
        .task(id: apiCheckID) {
            await checkSportsDBConnection()
        }
    }

    @MainActor
    private func checkSportsDBConnection() async {
        apiConnectionStatus = .checking
        apiLastChecked = nil

        var request = URLRequest(url: SportsZoneMasterAPI.url("/health"))
        request.timeoutInterval = 12
        request.cachePolicy = .reloadIgnoringLocalCacheData

        do {
            let (data, response) = try await URLSession.shared.data(for: request)
            guard !Task.isCancelled else { return }
            guard let response = response as? HTTPURLResponse else {
                apiConnectionStatus = .unexpectedResponse
                apiLastChecked = .now
                return
            }

            switch response.statusCode {
            case 200:
                let payload = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
                apiConnectionStatus = payload?["ready"] as? Bool == true ? .connected : .unexpectedResponse
            case 401, 403:
                apiConnectionStatus = .unavailable
            case 429:
                apiConnectionStatus = .rateLimited
            default:
                apiConnectionStatus = .unavailable
            }
            apiLastChecked = .now
        } catch {
            guard !Task.isCancelled else { return }
            apiConnectionStatus = .unavailable
            apiLastChecked = .now
        }
    }

    /// Live TV and SportsZone both resolve channels through PlayableMedia.
    /// Wait for the match sheet's real dismissal rather than a fixed timer:
    /// presenting during dismissal can start the same stream twice.
    private func queueChannelPlayback(_ channel: ResolvedChannel, matches: [ResolvedChannel]) {
        guard pendingMedia == nil,
              let media = SportsPlayback.media(for: channel, in: modelContext) else { return }
        if ExternalPlayback.open(media) {
            selectedEvent = nil
            return
        }
        activePlayback.rememberMatches(matches, selected: channel)
        pendingMedia = media
        selectedEvent = nil
    }

    private func presentPendingMedia() {
        guard let media = pendingMedia else { return }
        pendingMedia = nil
        #if os(tvOS)
        activePlayback.tune(media, previewMode: .small)
        #else
        activePlayback.tune(
            media,
            previewMode: GuidePreviewMode(storedValue:
                UserDefaults.standard.string(forKey: PlayerSettings.tvGuidePreviewModeKey))
        )
        #endif
    }
}

private struct SportsMatchButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .clipShape(RoundedRectangle(cornerRadius: 19))
            .focusEffectDisabled()
    }
}

private struct ScoreboardMatchList<Row: View>: View {
    let games: [SportEvent]
    @ViewBuilder let row: (SportEvent) -> Row
    @State private var atBottom = false

    private let visibleRows = 4
    private let rowHeight: CGFloat = 64
    private let spacing: CGFloat = 4

    var body: some View {
        if games.count <= visibleRows {
            ForEach(games) { event in row(event) }
        } else {
            ScrollView(.vertical) {
                VStack(spacing: spacing) {
                    ForEach(games) { event in
                        row(event).frame(height: rowHeight)
                    }
                }
                .scrollTargetLayout()
            }
            .frame(height: CGFloat(visibleRows) * rowHeight + CGFloat(visibleRows - 1) * spacing)
            .scrollTargetBehavior(.viewAligned)
            .onScrollGeometryChange(for: Bool.self) { geometry in
                geometry.visibleRect.maxY >= geometry.contentSize.height - 1
            } action: { _, reachedBottom in
                atBottom = reachedBottom
            }

            Label("More matches below", systemImage: "chevron.down")
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(.secondary)
                .frame(maxWidth: .infinity)
                .opacity(atBottom ? 0 : 1)
                .accessibilityHidden(atBottom)
        }
    }
}

private struct ScoreboardButtonStyle: ButtonStyle {
    @Environment(\.isFocused) private var focused

    func makeBody(configuration: Configuration) -> some View {
        let accent = DreamCASTVisualSettings.theme.color
        configuration.label
            .padding(.horizontal, 6)
            .padding(.vertical, 4)
            .frame(minHeight: 48)
            .background(focused ? accent.opacity(0.28) : .clear, in: RoundedRectangle(cornerRadius: 10))
            .overlay { RoundedRectangle(cornerRadius: 10).strokeBorder(focused ? accent : .clear, lineWidth: 2) }
            .contentShape(Rectangle())
            .focusEffectDisabled()
    }
}

/// Keep each pill at its label width and start another row beside the player as needed.
private struct HubToolbarLayout: Layout {
    private let gap: CGFloat = 8

    private func frames(width: CGFloat, subviews: Subviews) -> [CGRect] {
        var frames: [CGRect] = []
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowHeight: CGFloat = 0
        for view in subviews {
            let ideal = view.sizeThatFits(.unspecified)
            let size = view.sizeThatFits(ProposedViewSize(width: min(width, ideal.width), height: nil))
            if x > 0, x + size.width > width {
                x = 0
                y += rowHeight + gap
                rowHeight = 0
            }
            frames.append(CGRect(origin: CGPoint(x: x, y: y), size: size))
            x += size.width + gap
            rowHeight = max(rowHeight, size.height)
        }
        return frames
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        let items = frames(width: width, subviews: subviews)
        return CGSize(width: width.isFinite ? width : (items.last?.maxX ?? 0),
                      height: items.map(\.maxY).max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, frame) in zip(subviews, frames(width: bounds.width, subviews: subviews)) {
            view.place(at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY),
                       anchor: .topLeading, proposal: ProposedViewSize(frame.size))
        }
    }
}

private struct HubToolbarStyle: ButtonStyle {
    var selected = false
    @Environment(\.isFocused) private var focused

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 19, weight: .semibold))
            .lineLimit(nil)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 12)
            .frame(minHeight: 50)
            .background(DreamCASTVisualSettings.theme.color.opacity(selected || focused ? 0.45 : 0.12), in: Capsule())
            .overlay { Capsule().strokeBorder(DreamCASTVisualSettings.theme.color, lineWidth: focused ? 3 : 1) }
    }
}

/// Match the app's neon blue focus styling without the old white plate.
private struct SportsZonePillStyle: ButtonStyle {
    var isSelected = false

    func makeBody(configuration: Configuration) -> some View {
        FocusedPill(configuration: configuration, isSelected: isSelected)
    }

    private struct FocusedPill: View {
        let configuration: ButtonStyleConfiguration
        let isSelected: Bool
        @Environment(\.isFocused) private var isFocused

        var body: some View {
            configuration.label
                .font(.system(size: 23, weight: .semibold))
                .foregroundStyle(Color.white)
                .padding(.horizontal, 24)
                .padding(.vertical, 14)
                .background {
                    Capsule().fill(
                        isFocused || isSelected
                            ? TVNeonTheme.electricBlue
                            : Color.white.opacity(0.10)
                    )
                }
                .overlay {
                    Capsule().strokeBorder(
                        isFocused ? TVNeonTheme.iceBlue : .clear,
                        lineWidth: isFocused ? 2 : 0
                    )
                }
                .shadow(color: isFocused ? TVNeonTheme.electricBlue.opacity(0.45) : .clear,
                        radius: isFocused ? 10 : 0)
                .animation(.easeOut(duration: 0.16), value: isFocused)
                .contentShape(Capsule())
                .focusEffectDisabled()
        }
    }
}

private struct SportFrameFixtureCard: View {
    let event: SportEvent
    let score: SportFrameScore
    let isLive: Bool
    @Environment(\.isFocused) private var focused
    private var accent: Color { DreamCASTVisualSettings.theme.color }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(alignment: .center, spacing: 15) {
                VStack(alignment: .leading, spacing: 16) {
                    team(event.strHomeTeam ?? "Home", badge: event.homeBadge)
                    team(event.strAwayTeam ?? "Away", badge: event.awayBadge)
                }
                Spacer(minLength: 8)
                VStack(alignment: .trailing, spacing: 9) {
                    if score.home != nil && score.away != nil {
                        Text(scoreText).font(.system(size: 29, weight: .bold))
                    } else {
                        Text(event.timeLabel).font(.system(size: 23, weight: .bold))
                    }
                    Text(isLive ? "LIVE" : (score.status ?? "Scheduled"))
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(isLive ? .green : .secondary)
                    if score.home != nil && score.away != nil {
                        Text(event.timeLabel).font(.subheadline).foregroundStyle(.secondary)
                    }
                }
                .frame(minWidth: 115, alignment: .trailing)
            }
            Divider().overlay(.white.opacity(0.15))
            SportFrameFixtureBroadcasters(eventID: event.idEvent)
        }
        .padding(22)
        .frame(maxWidth: .infinity, minHeight: 205, alignment: .topLeading)
        .background(.white.opacity(focused ? 0.17 : 0.07), in: RoundedRectangle(cornerRadius: 20))
        .overlay(RoundedRectangle(cornerRadius: 20).stroke(focused ? accent : .clear, lineWidth: 3))
    }

    private var scoreText: String {
        if let home = score.home, let away = score.away { return "\(home) : \(away)" }
        return "vs"
    }

    private func team(_ name: String, badge: URL?) -> some View {
        HStack(spacing: 13) {
            AsyncImage(url: badge) { image in image.resizable().scaledToFit() }
                placeholder: { Image(systemName: "shield").resizable().scaledToFit().foregroundStyle(.secondary) }
                .frame(width: 47, height: 47)
            Text(name).font(.system(size: 21, weight: .semibold)).lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct SportFrameBroadcaster: Decodable, Identifiable {
    let id: String?
    let strChannel: String?
    let strLogo: String?
    var name: String { strChannel ?? "TV Channel" }
    var logoURL: URL? { strLogo.flatMap(URL.init(string:)) }
    var stableID: String { id ?? name }
}

private struct SportFrameBroadcastResponse: Decodable { let tvevent: [SportFrameBroadcaster]? }

@MainActor
private enum SportFrameBroadcasts {
    static func fetch(eventID: String) async -> [SportFrameBroadcaster] {
        guard let url = URL(string: "https://www.thesportsdb.com/api/v1/json/\(SportsDBAccess.apiKey)/lookuptv.php?id=\(eventID)") else { return [] }
        do {
            var request = URLRequest(url: url)
            request.timeoutInterval = 8
            let (data, response) = try await URLSession.shared.data(for: request)
            guard (response as? HTTPURLResponse)?.statusCode == 200 else { return [] }
            let records = try JSONDecoder().decode(SportFrameBroadcastResponse.self, from: data).tvevent ?? []
            var seen = Set<String>()
            return records.filter { seen.insert(ChannelMatcher.normalize($0.name)).inserted }
        } catch { return [] }
    }
}

private struct SportFrameFixtureBroadcasters: View {
    let eventID: String
    @State private var listings: [SportFrameBroadcaster] = []
    @State private var loaded = false

    var body: some View {
        HStack(spacing: 12) {
            if !loaded { ProgressView().controlSize(.small) }
            else if listings.isEmpty { Text("No broadcasters listed").foregroundStyle(.secondary) }
            ForEach(listings.prefix(3), id: \.stableID) { listing in
                HStack(spacing: 6) {
                    AsyncImage(url: listing.logoURL) { image in image.resizable().scaledToFit() }
                        placeholder: { Image(systemName: "tv") }
                        .frame(width: 35, height: 25)
                    Text(listing.name).font(.system(size: 15)).lineLimit(1)
                }
            }
            if listings.count > 3 { Text("+\(listings.count - 3)").foregroundStyle(.secondary) }
        }
        .task(id: eventID) {
            loaded = false
            listings = await SportFrameBroadcasts.fetch(eventID: eventID)
            loaded = true
        }
    }
}

/// Search the actual IPTV channel list, excluding unrelated sister networks.
/// Match only the selected network plus safe region/quality feed labels.
nonisolated private enum SportsZoneBroadcasterSearch {
    static func find(name: String, container: ModelContainer, restriction: ContentRestriction) async -> [ResolvedChannel] {
        guard let lookup = SportsZoneBroadcasterMatcher.Lookup(broadcaster: name) else { return [] }
        return await Task.detached(priority: .userInitiated) {
            let context = ModelContext(container)
            let descriptor = SportsChannelResolver.candidateStreamDescriptor(restriction: restriction)
            let streams = (try? context.fetch(descriptor)) ?? []
            var results: [(channel: ResolvedChannel, match: SportsZoneBroadcasterMatcher.Match)] = []
            for stream in streams {
                if Task.isCancelled { return [ResolvedChannel]() }
                guard let match = lookup.match(channelName: stream.name),
                      let playlistID = UUID(uuidString: String(stream.id.prefix(36))) else { continue }
                results.append((
                    ResolvedChannel(
                        stream: ResolvedStreamSummary(id: stream.id, name: stream.name,
                                                      streamIcon: stream.streamIcon, epgChannelId: stream.epgChannelId),
                        playlistID: playlistID,
                        matchedTitle: nil,
                        matchedStart: nil,
                        score: match.score,
                        source: .channelName,
                        isConfident: false
                    ), match
                ))
            }
            return results.sorted {
                if $0.match.score != $1.match.score { return $0.match.score > $1.match.score }
                return $0.channel.stream.name.localizedStandardCompare($1.channel.stream.name) == .orderedAscending
            }.map(\.channel)
        }.value
    }
}

/// Broadcaster-first lookup from DreamCAST, with Lume's indexed EPG search below it.
/// Screen-space row centers, used only for horizontal tvOS focus moves.
private struct MatchBroadcasterRowCenters: PreferenceKey {
    static var defaultValue: [String: CGFloat] { [:] }
    static func reduce(value: inout [String: CGFloat], nextValue: () -> [String: CGFloat]) {
        value.merge(nextValue(), uniquingKeysWith: { _, newest in newest })
    }
}

private struct MatchChannelRowCenters: PreferenceKey {
    static var defaultValue: [String: CGFloat] { [:] }
    static func reduce(value: inout [String: CGFloat], nextValue: () -> [String: CGFloat]) {
        value.merge(nextValue(), uniquingKeysWith: { _, newest in newest })
    }
}

extension EnvironmentValues {
    @Entry var openTVMatch: (@MainActor (SportEvent) -> Void)?
}

struct SportFrameMatchSheet: View {
    let event: SportEvent
    var onBack: (() -> Void)? = nil
    @Environment(SportsZonePlaybackSession.self) private var playback: SportsZonePlaybackSession?
    let onPlay: (ResolvedChannel, [ResolvedChannel]) -> Void
    @Environment(\.modelContext) private var modelContext
    @Environment(\.contentRestriction) private var restriction
    @Environment(\.dismiss) private var dismiss
    @State private var broadcasters: [SportFrameBroadcaster] = []
    @State private var selectedBroadcaster: String?
    @State private var foundChannels: [ResolvedChannel] = []
    @State private var broadcasterChannels: [ResolvedChannel] = []
    @State private var channelGroupNames: [String: String] = [:]
    @State private var searchingBroadcaster = false
    @State private var loading = true
    @FocusState private var focusedBroadcaster: String?
    @FocusState private var focusedChannel: String?
    @State private var broadcasterRowCenters: [String: CGFloat] = [:]
    @State private var channelRowCenters: [String: CGFloat] = [:]

    private var broadcasterMatches: [ResolvedChannel] {
        broadcasterChannels
    }

    private var epgMatches: [ResolvedChannel] {
        let used = Set(broadcasterMatches.map(\.id))
        return foundChannels.filter { !used.contains($0.id) }
    }

    /// Pick the row nearest the current row's on-screen height.
    /// Unlike index matching, this also handles different row heights,
    /// unequal list lengths, and headings above the IPTV results.
    private func focusNearestRightChannel(from broadcaster: String?) {
        let rows = broadcasterMatches + epgMatches
        guard let first = rows.first else { return }
        let y = broadcaster.flatMap { broadcasterRowCenters[$0] }
        let destination = y.flatMap { sourceY in
            rows.filter { channelRowCenters[$0.id] != nil }.min {
                abs(channelRowCenters[$0.id]! - sourceY) < abs(channelRowCenters[$1.id]! - sourceY)
            }
        } ?? first
        focusedBroadcaster = nil
        focusedChannel = destination.id
    }

    private func focusNearestLeftBroadcaster(from channel: String?) {
        guard let first = broadcasters.first else {
            // A match with no listed networks still keeps the right pane usable.
            return
        }
        let y = channel.flatMap { channelRowCenters[$0] }
        let destination = y.flatMap { sourceY in
            broadcasters.filter { broadcasterRowCenters[$0.name] != nil }.min {
                abs(broadcasterRowCenters[$0.name]! - sourceY)
                    < abs(broadcasterRowCenters[$1.name]! - sourceY)
            }
        } ?? first
        focusedChannel = nil
        focusedBroadcaster = destination.name
    }

    // Fetch source groups only for the visible matches, not the entire IPTV catalog.
    private var matchGroupLookupKey: String {
        (broadcasterMatches + epgMatches).map(\.id).sorted().joined(separator: "|")
    }

    private func refreshChannelGroups() {
        let ids = Array(Set((broadcasterMatches + epgMatches).map(\.id)))
        guard !ids.isEmpty else {
            channelGroupNames = [:]
            return
        }
        var streamDescriptor = FetchDescriptor<LiveStream>(
            predicate: #Predicate { ids.contains($0.id) }
        )
        streamDescriptor.propertiesToFetch = [\.id, \.categoryId]
        let streams = (try? modelContext.fetch(streamDescriptor)) ?? []
        let categoryIDs = Array(Set(streams.compactMap(\.categoryId)))
        var categoryDescriptor = FetchDescriptor<Category>(
            predicate: #Predicate { categoryIDs.contains($0.id) }
        )
        categoryDescriptor.propertiesToFetch = [\.id, \.name]
        let categories = (try? modelContext.fetch(categoryDescriptor)) ?? []
        let names = Dictionary(uniqueKeysWithValues: categories.map { ($0.id, $0.name) })
        channelGroupNames = Dictionary(uniqueKeysWithValues: streams.compactMap { stream in
            guard let id = stream.categoryId, let name = names[id],
                  !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
            return (stream.id, name)
        })
    }

    var body: some View {
        if SportsZoneScoreRefreshPolicy.isFinal(event.strStatus) {
            TVMatchHighlights(event: event) {
                if let onBack { onBack() } else { dismiss() }
            }
        } else {
            matchChannels
        }
    }

    private var matchChannels: some View {
        ZStack {
            DreamCASTThemeBackground()
            VStack(alignment: .leading, spacing: 25) {
                HStack(spacing: 24) {
                    VStack(alignment: .leading, spacing: 7) {
                        Text("Match channels").font(.system(size: 29, weight: .semibold)).foregroundStyle(.secondary)
                        Text("\(event.strHomeTeam ?? "Home") vs \(event.strAwayTeam ?? "Away")")
                            .font(.system(size: 39, weight: .bold))
                            .lineLimit(2)
                            .minimumScaleFactor(0.8)
                    }
                    Spacer(minLength: 16)
                    Button("Back") {
                        if let onBack { onBack() } else { dismiss() }
                    }
                        .buttonStyle(.borderedProminent)
                    if onBack != nil, playback?.miniMedia != nil {
                        TVEmbeddedPlayerSlot()
                    }
                }

                HStack(alignment: .top, spacing: 32) {
                    VStack(alignment: .leading, spacing: 15) {
                        Text("Broadcasters").font(.system(size: 28, weight: .bold))
                        Text("Choose a network to search your IPTV channels.")
                            .font(.system(size: 18)).foregroundStyle(.secondary)
                        ScrollView {
                            LazyVStack(alignment: .leading, spacing: 10) {
                                if loading { ProgressView("Loading broadcasters…") }
                                else if broadcasters.isEmpty {
                                    Text("No broadcasters listed.").foregroundStyle(.secondary)
                                }
                                ForEach(broadcasters, id: \.stableID) { broadcaster in
                                    Button {
                                        selectedBroadcaster = broadcaster.name
                                    } label: {
                                        HStack(spacing: 15) {
                                            Color.clear.frame(width: 52, height: 36)
                                            Text(broadcaster.name).font(.system(size: 21)).lineLimit(2)
                                            Spacer(minLength: 0)
                                            if selectedBroadcaster == broadcaster.name {
                                                Text(Image(systemName: "checkmark.circle.fill"))
                                                    .foregroundStyle(TVNeonTheme.iceBlue)
                                            }
                                        }
                                        .padding(10)
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                        .background {
                                            RoundedRectangle(cornerRadius: 14)
                                                .fill(focusedBroadcaster == broadcaster.name ||
                                                      selectedBroadcaster == broadcaster.name
                                                      ? TVNeonTheme.selection : TVNeonTheme.glass)
                                        }
                                        .overlay {
                                            RoundedRectangle(cornerRadius: 14)
                                                .strokeBorder(focusedBroadcaster == broadcaster.name
                                                              ? TVNeonTheme.iceBlue : .clear,
                                                              lineWidth: 2)
                                        }
                                    }
                                    .buttonStyle(.borderless)
                                    .focusEffectDisabled()
                                    .focused($focusedBroadcaster, equals: broadcaster.name)
                                    .background {
                                        GeometryReader { geometry in
                                            Color.clear.preference(
                                                key: MatchBroadcasterRowCenters.self,
                                                value: [broadcaster.name: geometry.frame(in: .named("matchRows")).midY]
                                            )
                                        }
                                    }
                                    .onMoveCommand { direction in
                                        // The left pane may have no chosen broadcaster.
                                        // Either horizontal direction can enter the
                                        // ready-to-play IPTV matches on the right.
                                        if direction == .right ||
                                            (direction == .left && selectedBroadcaster == nil) {
                                            focusNearestRightChannel(from: broadcaster.name)
                                        }
                                    }
                                    .overlay(alignment: .leading) {
                                        TVFixedFocusIcon(url: broadcaster.logoURL,
                                                         systemName: "tv", size: 36)
                                            .frame(width: 52, height: 36)
                                            .padding(.leading, 10)
                                            .allowsHitTesting(false)
                                    }
                                }
                            }
                        }
                    }
                    .frame(width: 440)
                    .onPreferenceChange(MatchBroadcasterRowCenters.self) { value in
                        broadcasterRowCenters = value
                    }
                    .focusSection()

                    VStack(alignment: .leading, spacing: 15) {
                        ScrollView {
                            LazyVStack(alignment: .leading, spacing: 15) {
                                if let selectedBroadcaster {
                                    Text("Channels matching \(selectedBroadcaster)")
                                        .font(.system(size: 27, weight: .bold)).lineLimit(2)
                                    if searchingBroadcaster { ProgressView("Searching IPTV channels…") }
                                    else if broadcasterMatches.isEmpty {
                                        Text("No matching network found. Check the other game matches below.").foregroundStyle(.secondary)
                                    }
                                    ForEach(broadcasterMatches) { channel in channelRow(channel) }
                                } else {
                                    Text("Select a broadcaster on the left")
                                        .font(.title3).foregroundStyle(.secondary)
                                }
                                Divider().padding(.vertical, 10)
                                Text("More matches from your IPTV guide")
                                    .font(.system(size: 27, weight: .bold)).lineLimit(2)
                                if epgMatches.isEmpty && !loading {
                                    Text("No other match-name results found.").foregroundStyle(.secondary)
                                }
                                ForEach(epgMatches) { channel in channelRow(channel) }
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .onPreferenceChange(MatchChannelRowCenters.self) { value in
                        channelRowCenters = value
                    }
                    .focusSection()
                }
                .frame(maxHeight: .infinity, alignment: .top)
                .coordinateSpace(name: "matchRows")
            }
            .padding(.horizontal, 75)
            .padding(.vertical, 55)
        }
        .task(id: matchGroupLookupKey) {
            refreshChannelGroups()
        }
        .task(id: event.idEvent) {
            loading = true
            broadcasters = await SportFrameBroadcasts.fetch(eventID: event.idEvent)
            guard !Task.isCancelled else { return }
            let fixture = makeFixture()
            let matches = await SportsChannelResolver.resolve(
                container: modelContext.container, fixtures: [fixture], now: Date(), restriction: restriction
            )
            guard !Task.isCancelled else { return }
            foundChannels = matches[fixture.id] ?? []
            loading = false
        }
        .task(id: selectedBroadcaster) {
            broadcasterChannels = []
            guard let selectedBroadcaster else { return }
            searchingBroadcaster = true
            let channels = await SportsZoneBroadcasterSearch.find(
                name: selectedBroadcaster, container: modelContext.container, restriction: restriction
            )
            guard !Task.isCancelled else { return }
            broadcasterChannels = channels
            searchingBroadcaster = false
        }
    }

    private func channelRow(_ channel: ResolvedChannel) -> some View {
        let focused = focusedChannel == channel.id
        return Button { onPlay(channel, broadcasterMatches + epgMatches) } label: {
            HStack(spacing: 13) {
                Color.clear.frame(width: 60, height: 40)
                VStack(alignment: .leading, spacing: 4) {
                    Text(channel.stream.name)
                        .font(.system(size: 21))
                        .lineLimit(2)
                    Text("Group: \(channelGroupNames[channel.id] ?? "Unknown Group")")
                        .font(.system(size: 16))
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                }
                Spacer()
                Text(Image(systemName: "play.fill"))
                    .font(.system(size: 20))
                    .frame(width: 28, height: 30)
            }
            .padding(.horizontal, 13)
            .frame(minHeight: 82)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background {
                RoundedRectangle(cornerRadius: 14)
                    .fill(focused ? TVNeonTheme.selection : TVNeonTheme.glass)
            }
            .overlay {
                RoundedRectangle(cornerRadius: 14)
                    .strokeBorder(focused ? TVNeonTheme.iceBlue : .white.opacity(0.1),
                                  lineWidth: focused ? 2 : 1)
            }
        }
        .buttonStyle(.borderless)
        .focusEffectDisabled()
        .focused($focusedChannel, equals: channel.id)
        .background {
            GeometryReader { geometry in
                Color.clear.preference(
                    key: MatchChannelRowCenters.self,
                    value: [channel.id: geometry.frame(in: .named("matchRows")).midY]
                )
            }
        }
        .onMoveCommand { direction in
            if direction == .left {
                // Moving back toward Broadcasters must not require choosing
                // one first. If none exist, keep the right list accessible.
                focusNearestLeftBroadcaster(from: channel.id)
            }
        }
        .overlay(alignment: .leading) {
            TVFixedFocusIcon(url: channel.stream.streamIcon.flatMap(URL.init(string:)),
                             systemName: "play.tv", size: 40)
                .frame(width: 60, height: 40)
                .padding(.leading, 13)
                .allowsHitTesting(false)
        }
    }

    private func makeFixture() -> SportsFixture {
        let leagueID = "sportsdb:\(event.idLeague ?? "unknown")"
        func competitor(_ name: String?, badge: URL?, score: String?) -> SportsCompetitor? {
            guard let name else { return nil }
            let team = SportsTeam(leagueId: leagueID, teamId: ChannelMatcher.normalize(name),
                                  name: name, shortName: name, abbreviation: String(name.prefix(3)), logoURL: badge)
            return SportsCompetitor(team: team, score: score.flatMap(Int.init))
        }
        let state: SportsFixtureState = event.isLive ? .inProgress : .scheduled
        return SportsFixture(id: "sportsdb:\(event.idEvent)", leagueId: leagueID,
                             leagueName: event.league, leagueAbbreviation: event.league,
                             startDate: event.startDate ?? Date(),
                             status: SportsFixtureStatus(state: state, detail: event.strStatus ?? ""),
                             home: competitor(event.strHomeTeam, badge: event.homeBadge, score: event.intHomeScore),
                             away: competitor(event.strAwayTeam, badge: event.awayBadge, score: event.intAwayScore),
                             broadcasters: broadcasters.map(\.name), name: event.name)
    }
}
#endif
