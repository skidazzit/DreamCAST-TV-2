#if os(tvOS)
import SwiftData
import SwiftUI

/// Opened from a league heading without changing SportsZone's main tab focus.
struct SportFrameLeagueRoute: Identifiable {
    let leagueID: String?
    let leagueName: String
    let sport: String
    let badgeURL: URL?
    var id: String { "\(sport)|\(leagueID ?? leagueName)" }
}

struct SportFrameLeagueDetailTV: View {
    let league: SportFrameLeagueRoute
    let playback: SportsZonePlaybackSession
    let onBack: () -> Void
    @ObservedObject var scores: FixtureStore

    @StateObject private var store = SportFrameLeagueDetailStore()
    @Environment(\.modelContext) private var modelContext
    @Environment(\.openTVMatch) private var openTVMatch
    @State private var selectedMatch: SportEvent?
    @State private var pendingMedia: PlayableMedia?
    @State private var highlightMatch: SportEvent?
    @State private var youtubeUnavailable = false



    var body: some View {
        ZStack {
            // Inherit the app root’s ambient background across navigation.
            Color.clear
            ScrollView {
                VStack(alignment: .leading, spacing: 34) {
                    header
                    fixtures
                    standings
                    highlights
                }
                .padding(.horizontal, 90)
                .padding(.vertical, 45)
            }
        }
        .fullScreenCover(item: $selectedMatch, onDismiss: presentPendingMedia) { event in
            SportFrameMatchSheet(event: event, onPlay: queueChannelPlayback)
        }
        .fullScreenCover(item: $highlightMatch) { event in
            TVMatchHighlights(event: event) { highlightMatch = nil }
        }
        .alert("Couldn’t open YouTube", isPresented: $youtubeUnavailable) {
            Button("OK") {}
        }
        .task(id: league.id) {
            await store.refresh(
                leagueID: league.leagueID, leagueName: league.leagueName,
                sport: league.sport
            )
            while !Task.isCancelled {
                store.recheckCompletion(scores: scores)
                do { try await Task.sleep(for: .seconds(60)) } catch { return }
            }
        }
        .onExitCommand {
            onBack()
        }
    }

    /// Uses the same PlayableMedia and full-screen engine as Live TV.
    /// Present when the match sheet finishes closing to avoid a double-start.
    private func queueChannelPlayback(_ channel: ResolvedChannel, matches: [ResolvedChannel]) {
        guard pendingMedia == nil,
              let media = SportsPlayback.media(for: channel, in: modelContext) else { return }
        if ExternalPlayback.open(media) {
            selectedMatch = nil
            return
        }
        playback.rememberMatches(matches, selected: channel)
        pendingMedia = media
        selectedMatch = nil
    }

    private func presentPendingMedia() {
        guard let media = pendingMedia else { return }
        pendingMedia = nil
        // The shared tvOS mini-player stays live across all six app tabs.
        playback.tune(media, previewMode: .small)
    }

    private var header: some View {
        HStack(spacing: 25) {
            AsyncImage(url: store.badgeURL ?? league.badgeURL) { image in
                image.resizable().scaledToFit()
            } placeholder: {
                Image(systemName: "sportscourt").foregroundStyle(.secondary)
            }
            .frame(width: 110, height: 110)
            VStack(alignment: .leading, spacing: 8) {
                Text(league.leagueName).font(.system(size: 49, weight: .bold))
                Text([league.sport, store.season].compactMap { $0 }.joined(separator: " • "))
                    .font(.title3).foregroundStyle(.secondary)
            }
            Spacer()
            Button("Refresh") {
                Task {
                    await store.refresh(
                        leagueID: league.leagueID, leagueName: league.leagueName,
                        sport: league.sport
                    )
                }
            }
            .buttonStyle(TVSettingsActionButtonStyle())
            Button("Back") { onBack() }
                .buttonStyle(TVSettingsActionButtonStyle(prominent: true))
        }
        .padding(.bottom, 20)
        .focusSection()
    }

    private var fixtures: some View {
        VStack(alignment: .leading, spacing: 18) {
            Text("Live & upcoming matches").font(.system(size: 38, weight: .bold))
                .modifier(LeagueReadOnlyFocus())
            if store.loadingMatches { ProgressView("Loading league matches…") }
            if let error = store.matchError {
                Text(error).foregroundStyle(.orange)
            }
            if !store.loadingMatches && store.liveUpcoming.isEmpty
                && store.espnMatches.isEmpty && store.matchError == nil {
                missing("No live or upcoming matches found for this league.")
            }
            LazyVGrid(columns: [.init(.flexible()), .init(.flexible())], spacing: 16) {
                ForEach(store.upcomingMatches) { match in
                    switch match {
                    case .sportsDB(let event):
                        Button {
                            if SportsZoneScoreRefreshPolicy.isFinal(scores.score(for: event).status) {
                                highlightMatch = event
                            } else if let openTVMatch { openTVMatch(event) } else { selectedMatch = event }
                        } label: {
                            sportsDBFixture(event)
                        }
                        .buttonStyle(TVDashboardCardStyle())
                    case .espn(let event):
                        espnFixture(event)
                    }
                }
            }
            if !store.recentResults.isEmpty {
                Text("Completed matches").font(.title2.bold()).foregroundStyle(.secondary)
                    .modifier(LeagueReadOnlyFocus())
                recentResultsTable
            }
        }
        .focusSection()
    }

    /// One focusable table row per result, ordered by kickoff.
    private var recentResultsTable: some View {
        VStack(spacing: 0) {
            HStack(spacing: 20) {
                Text("Matchup").frame(maxWidth: .infinity, alignment: .leading)
                Text("Score").frame(width: 200, alignment: .center)
                Text("Date & time").frame(width: 210, alignment: .leading)
            }
            .font(.system(size: 21, weight: .semibold)).foregroundStyle(.secondary)
            .padding(.horizontal, 26).padding(.vertical, 18)

            ForEach(store.recentResults) { event in
                Button { highlightMatch = event } label: {
                    HStack(spacing: 20) {
                        VStack(alignment: .leading, spacing: 10) {
                            team(event.strHomeTeam ?? "Home", logo: event.homeBadge)
                            team(event.strAwayTeam ?? "Away", logo: event.awayBadge)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)

                        Group {
                            if !scores.isFinal(event) {
                                Text("Completed")
                            } else if let home = scores.score(for: event).home, let away = scores.score(for: event).away {
                                Text("\(home) – \(away)")
                            } else {
                                Text("Result")
                            }
                        }
                        .font(.system(size: 28, weight: .semibold).monospacedDigit())
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                        .frame(width: 200, alignment: .center)

                        VStack(alignment: .leading, spacing: 5) {
                            Text(event.startDate?.formatted(date: .abbreviated, time: .omitted)
                                 ?? event.dateEvent ?? "Date TBA")
                            Text(event.timeLabel).foregroundStyle(.secondary)
                        }
                        .font(.system(size: 21))
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .frame(width: 210, alignment: .leading)
                    }
                    .padding(.horizontal, 26).padding(.vertical, 14)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .buttonStyle(TVDashboardCardStyle())
                Divider().overlay(.white.opacity(0.10))
            }
        }
        .background(TVNeonTheme.glass, in: RoundedRectangle(cornerRadius: 16))
        .focusSection()
    }

    private func sportsDBFixture(_ event: SportEvent) -> some View {
        let matchScore = scores.score(for: event)
        let live = scores.isLive(event)
        return HStack(spacing: 18) {
            VStack(alignment: .leading, spacing: 14) {
                team(event.strHomeTeam ?? "Home", logo: event.homeBadge)
                team(event.strAwayTeam ?? "Away", logo: event.awayBadge)
            }
            Spacer(minLength: 6)
            VStack(alignment: .trailing, spacing: 8) {
                if let home = matchScore.home, let away = matchScore.away {
                    Text("\(home) – \(away)").font(.title3.bold())
                } else {
                    Text(event.timeLabel).font(.title3.bold())
                }
                Text(live ? "LIVE" : (matchScore.status ?? "DreamCAST"))
                    .font(.subheadline).foregroundStyle(live ? .green : .secondary)
            }
        }
        .padding(18)
        .frame(maxWidth: .infinity, minHeight: 125)
    }

    private func espnFixture(_ event: SportsZoneESPNMatch) -> some View {
        HStack(spacing: 18) {
            VStack(alignment: .leading, spacing: 14) {
                team(event.home, logo: event.homeLogo)
                team(event.away, logo: event.awayLogo)
            }
            Spacer(minLength: 5)
            VStack(alignment: .trailing, spacing: 8) {
                if event.isLive || event.isFinal {
                    Text("\(event.homeScore ?? "-") – \(event.awayScore ?? "-")")
                        .font(.title3.bold())
                } else {
                    Text(event.start.formatted(date: .omitted, time: .shortened))
                        .font(.title3.bold())
                }
                Text(event.isLive ? "LIVE • ESPN" : "ESPN")
                    .font(.subheadline)
                    .foregroundStyle(event.isLive ? .green : .secondary)
                Text(event.start.formatted(date: .abbreviated, time: .omitted))
                    .font(.caption).foregroundStyle(.secondary)
            }
        }
        .padding(18)
        .frame(maxWidth: .infinity, minHeight: 125)
        .background(TVNeonTheme.glass, in: RoundedRectangle(cornerRadius: 15))
    }

    private func team(_ name: String, logo: URL?) -> some View {
        HStack(spacing: 12) {
            AsyncImage(url: logo) { image in image.resizable().scaledToFit() } placeholder: {
                Image(systemName: "shield").foregroundStyle(.secondary)
            }
            .frame(width: 37, height: 37)
            Text(name).font(.system(size: 23, weight: .medium)).lineLimit(2)
        }
    }

    private var standings: some View {
        VStack(alignment: .leading, spacing: 18) {
            HStack {
                Text("League standings").font(.system(size: 38, weight: .bold))
                    .modifier(LeagueReadOnlyFocus())
                Spacer()
                if !store.standings.isEmpty {
                    Text("Source: \(store.standingsSource)")
                        .font(.subheadline).foregroundStyle(.secondary)
                }
            }
            if store.loadingStandings { ProgressView("Loading standings…") }
            if let error = store.tableError { Text(error).foregroundStyle(.orange) }
            if !store.loadingStandings && store.standings.isEmpty && store.tableError == nil {
                missing("No table available from DreamCAST or ESPN for this league.")
            }
            ForEach(store.tableGroups) { group in
                VStack(alignment: .leading, spacing: 12) {
                    Text(group.name).font(.title3.bold())
                        .modifier(LeagueReadOnlyFocus())
                    tableHeader
                    ForEach(group.standings) { row in standing(row) }
                }
                .padding(24)
                .background(TVNeonTheme.glass, in: RoundedRectangle(cornerRadius: 16))
            }
            if !store.standings.isEmpty
                && store.standingsSource == "DreamCAST" && store.standings.count <= 5 {
                Text("Shared standings may be incomplete.")
                    .foregroundStyle(.secondary).font(.subheadline)
            }
        }
        .focusSection()
    }

    private var usesRecordColumns: Bool {
        store.standingsSource == "ESPN" &&
            ["Basketball", "Baseball", "American Football"].contains(league.sport)
    }

    private var tableHeader: some View {
        HStack(spacing: 14) {
            Text("#").frame(width: 45)
            Text("Team").frame(maxWidth: .infinity, alignment: .leading)
            Text("P").frame(width: 55)
            Text("W").frame(width: 55)
            Text("D").frame(width: 55)
            Text("L").frame(width: 55)
            Text(usesRecordColumns ? "PCT" : "GD").frame(width: 65)
            Text(usesRecordColumns ? "GB" : "Pts").frame(width: 70)
        }
        .font(.subheadline.bold()).foregroundStyle(.secondary)
    }

    private func standing(_ row: SportFrameLeagueStanding) -> some View {
        HStack(spacing: 14) {
            Text(row.intRank ?? "-").frame(width: 45)
            HStack(spacing: 12) {
                AsyncImage(url: row.badgeURL) { image in image.resizable().scaledToFit() } placeholder: {
                    Image(systemName: "shield").foregroundStyle(.secondary)
                }
                .frame(width: 32, height: 32)
                Text(row.strTeam).lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Text(row.intPlayed ?? "-").frame(width: 55)
            Text(row.intWin ?? "-").frame(width: 55)
            Text(row.intDraw ?? "-").frame(width: 55)
            Text(row.intLoss ?? "-").frame(width: 55)
            Text(row.intGoalDifference ?? "-").frame(width: 65)
            Text(row.intPoints ?? "-").fontWeight(.bold).frame(width: 70)
        }
        .font(.system(size: 22))
        .padding(.vertical, 7)
        .modifier(LeagueReadOnlyFocus())
        .overlay(alignment: .top) {
            Rectangle().fill(.white.opacity(0.1)).frame(height: 1)
        }
    }

    private var highlights: some View {
        VStack(alignment: .leading, spacing: 18) {
            Text("Recent match highlights").font(.system(size: 38, weight: .bold))
                .modifier(LeagueReadOnlyFocus())
            if store.loadingHighlights { ProgressView("Loading highlights…") }
            if let error = store.highlightError { Text(error).foregroundStyle(.orange) }
            if !store.loadingHighlights && store.highlights.isEmpty {
                if store.highlightError == nil {
                    missing("No recent video highlights are listed for this league.")
                }
                ForEach(Array(store.recentResults.prefix(6))) { event in
                    Button {
                        highlightMatch = event
                    } label: {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("Find highlights: \(event.name)")
                                .font(.system(size: 23, weight: .semibold))
                                .lineLimit(2)
                            Text(event.dateEvent ?? "")
                                .font(.system(size: 20))
                                .foregroundStyle(.secondary)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(18)
                    }
                    .buttonStyle(TVDashboardCardStyle())
                }
            }
            LazyVGrid(columns: [.init(.flexible()), .init(.flexible())], spacing: 15) {
                ForEach(store.highlights) { video in
                    Button {
                        if let id = TVMatchHighlights.videoID(video.videoURL) {
                            openVideo(TitleVideo(key: id, name: video.title, type: "Highlight")) { youtubeUnavailable = true }
                        } else {
                            youtubeUnavailable = true
                        }
                    } label: {
                        HStack(spacing: 16) {
                            AsyncImage(url: video.thumbnailURL) { image in
                                image.resizable().scaledToFill()
                            } placeholder: {
                                Image(systemName: "play.rectangle")
                                    .resizable().scaledToFit().foregroundStyle(.secondary)
                            }
                            .frame(width: 130, height: 90).clipped()
                            VStack(alignment: .leading, spacing: 7) {
                                Text(video.title).font(.title3.bold()).lineLimit(2)
                                Text(video.dateLabel).font(.subheadline).foregroundStyle(.secondary)
                            }
                            Spacer()
                            Image(systemName: "play.circle.fill").foregroundStyle(TVNeonTheme.iceBlue)
                        }
                        .padding(14)
                    }
                    .buttonStyle(TVDashboardCardStyle())
                }
            }
        }
        .focusSection()
    }

    private func missing(_ label: String) -> some View {
        Text(label).font(.title3).foregroundStyle(.secondary).padding(20)
            .modifier(LeagueReadOnlyFocus())
    }
}

/// Read-only rows keep remote navigation without the system's white focus plate.
private struct LeagueReadOnlyFocus: ViewModifier {
    @FocusState private var isFocused: Bool

    func body(content: Content) -> some View {
        content
            .focusable()
            .focused($isFocused)
            .dashboardFocusHighlight(isFocused)
            .focusEffectDisabled()
    }
}

struct TVMatchHighlights: View {
    let event: SportEvent
    let onBack: () -> Void
    @State private var linked: TitleVideo?
    @State private var videos: [TitleVideo] = []
    @State private var status = ""
    @State private var retry = 0
    @State private var unavailable = false
    @State private var editKey = false
    @State private var input = ""
    @State private var keyError = ""

    private var query: String {
        [event.strEvent ?? [event.strHomeTeam, event.strAwayTeam].compactMap { $0 }.joined(separator: " vs "),
         event.strLeague, event.dateEvent, "highlights"].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " ")
    }

    static func validID(_ id: String) -> Bool {
        id.utf8.count == 11 && id.utf8.allSatisfy {
            (65...90).contains($0) || (97...122).contains($0) || (48...57).contains($0) || $0 == 95 || $0 == 45
        }
    }

    static func videoID(_ url: URL) -> String? {
        let parts = url.pathComponents.filter { $0 != "/" }
        let id: String?
        switch url.host?.lowercased() {
        case "youtu.be": id = parts.first
        case "youtube.com", "www.youtube.com", "m.youtube.com":
            if parts.first == "watch" {
                id = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "v" }?.value
            } else if ["embed", "shorts", "live"].contains(parts.first ?? ""), parts.count == 2 {
                id = parts.last
            } else { return nil }
        default: return nil
        }
        return id.flatMap { validID($0) ? $0 : nil }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 22) {
            Text(event.name).font(.title)
            Text("Match highlights").font(.headline)
            HStack {
                Button("Back", action: onBack)
                Button("Search in YouTube") {
                    var url = URLComponents()
                    url.scheme = "youtube"
                    url.host = "www.youtube.com"
                    url.path = "/results"
                    url.queryItems = [URLQueryItem(name: "search_query", value: query)]
                    if let link = url.url {
                        UIApplication.shared.open(link) { success in unavailable = !success }
                    }
                }
                Button("Retry") { retry += 1 }
                Button("YouTube API key") { input = ""; keyError = ""; editKey = true }
            }
            Text(status).font(.callout)
            ScrollView {
                VStack(alignment: .leading) {
                    if let linked { videoButton(linked) }
                    ForEach(videos.filter { $0.key != linked?.key }) { video in videoButton(video) }
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .padding(60)
        .background(DreamCASTThemeBackground())
        .onExitCommand(perform: onBack)
        .task(id: event.id) {
            linked = nil
            var id = event.strVideo.flatMap(URL.init(string:)).flatMap(Self.videoID)
            if id == nil {
                let url = await SportFrameLeagueDetailStore().highlightDestination(for: event)
                id = Self.videoID(url)
            }
            if !Task.isCancelled, let id { linked = TitleVideo(key: id, name: event.name, type: "Highlight") }
        }
        .task(id: retry) { await search() }
        .alert("Couldn’t open YouTube", isPresented: $unavailable) {
            Button("OK") {}
        } message: { Text("Check that YouTube is installed on this Apple TV.") }
        .sheet(isPresented: $editKey) {
            VStack(spacing: 28) {
                SecureField("YouTube Data API key", text: $input)
                if !keyError.isEmpty { Text(keyError) }
                Button("Save key") {
                    if SportsZoneYouTubeCredentials.save(input) {
                        editKey = false
                        retry += 1
                    } else { keyError = "Couldn’t save this key." }
                }
                Button("Use shared search") {
                    SportsZoneYouTubeCredentials.remove()
                    editKey = false
                    retry += 1
                }
                Button("Cancel") { editKey = false }
            }.padding(80)
        }
    }

    private func videoButton(_ video: TitleVideo) -> some View {
        Button {
            openVideo(video) { unavailable = true }
        } label: {
            HStack(spacing: 20) {
                AsyncImage(url: video.thumbnailURL) { image in
                    image.resizable().scaledToFit()
                } placeholder: { Color.black }
                .frame(width: 160, height: 90)
                VStack(alignment: .leading) {
                    Text(video.name)
                    Text(video.type).font(.caption)
                }
                Spacer()
            }
        }
    }

    private struct SearchPage: Decodable {
        struct Item: Decodable {
            struct ID: Decodable { let videoId: String? }
            struct Snippet: Decodable { let title: String; let channelTitle: String }
            let id: ID
            let snippet: Snippet
        }
        let items: [Item]
    }

    private func search() async {
        let key = SportsZoneYouTubeCredentials.loadKey()
        var url = URLComponents()
        url.scheme = "https"
        url.host = key == nil ? "dreamcast-sports-proxy.onrender.com" : "www.googleapis.com"
        url.path = key == nil ? "/youtube/search" : "/youtube/v3/search"
        var parameters = [URLQueryItem(name: "q", value: query)]
        if key != nil {
            for (name, value) in [("part", "snippet"), ("type", "video"), ("videoEmbeddable", "true"),
                                  ("videoSyndicated", "true"), ("maxResults", "12")] {
                parameters.append(URLQueryItem(name: name, value: value))
            }
        }
        url.queryItems = parameters
        guard let address = url.url else { return }
        var request = URLRequest(url: address, timeoutInterval: 12)
        request.setValue(key, forHTTPHeaderField: "X-Goog-Api-Key")
        videos = []
        status = "Searching YouTube…"
        do {
            let (data, response) = try await URLSession.shared.data(for: request)
            try Task.checkCancellation()
            guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
            let page = try JSONDecoder().decode(SearchPage.self, from: data)
            var seen = Set<String>()
            videos = page.items.compactMap { item in
                guard let id = item.id.videoId, Self.validID(id), seen.insert(id).inserted else { return nil }
                return TitleVideo(key: id, name: item.snippet.title, type: item.snippet.channelTitle)
            }
            status = videos.isEmpty ? "No search results for this match." : ""
        } catch {
            if !Task.isCancelled { status = "Search failed. Retry, open YouTube, or enter a YouTube API key." }
        }
    }
}
#endif
