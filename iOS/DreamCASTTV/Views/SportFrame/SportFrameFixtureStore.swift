import Foundation
import Combine
import Security

struct SportFrameScore: Equatable {
    let home: String?
    let away: String?
    let status: String?

    init(home: String?, away: String?, status: String?, progress: String? = nil) {
        self.home = home
        self.away = away
        if SportsZoneScoreRefreshPolicy.isFinal(progress) {
            self.status = progress
        } else if SportsZoneScoreRefreshPolicy.isScheduled(status),
                  SportsZoneScoreRefreshPolicy.isInPlay(progress) {
            self.status = progress
        } else {
            self.status = status
        }
    }
}

/// Shared poll rules for the current SportsZone screens.
enum SportsZoneScoreRefreshPolicy {
    static let liveInterval: TimeInterval = 60
    static let premiumInterval: TimeInterval = 60
    static let upcomingInterval: TimeInterval = 5 * 60

    static func matchStatus(_ status: String?, progress: String?) -> String? {
        SportFrameScore(home: nil, away: nil, status: status, progress: progress).status
    }

    static func isDue(since previous: Date, interval: TimeInterval, now: Date) -> Bool {
        now.timeIntervalSince(previous) >= interval
    }

    private static func normalized(_ raw: String?) -> String {
        (raw ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
    }

    static func isScheduled(_ raw: String?) -> Bool {
        ["", "NS", "NOT STARTED", "SCHEDULED", "TIMED", "UPCOMING"].contains(normalized(raw))
    }

    static func isInPlay(_ raw: String?) -> Bool {
        let status = normalized(raw)
        let periods = ["LIVE", "IN PLAY", "IN-PLAY", "IN PROGRESS", "1H", "2H", "HT",
                       "ET", "Q1", "Q2", "Q3", "Q4", "OT", "P1", "P2", "P3",
                       "1Q", "2Q", "3Q", "4Q", "HALFTIME", "HALF TIME"]
        return periods.contains(status) || status.hasPrefix("LIVE ") || status.range(of: #"^IN[0-9]+$"#, options: .regularExpression) != nil
    }

    /// Presentation override for fixtures whose provider never confirms a result.
    /// Completion windows are app policy, not a claim about a final score.
    static func isOverdue(start: Date?, end: Date?, sport: String?, status: String?, now: Date) -> Bool {
        guard let start, start <= now, !isInPlay(status) else { return false }
        let normalizedStatus = normalized(status)
        guard isScheduled(status) || normalizedStatus == "AWAITING_CONFIRMATION" else { return false }
        let hours: Double = switch (sport ?? "").lowercased() {
        case "soccer", "football": 2.5
        case "american football", "baseball": 4
        case "tennis", "cricket", "golf", "motorsport", "motorsports": 8
        default: 3
        }
        let deadline = end.flatMap { $0 >= start ? $0 : nil } ?? start.addingTimeInterval(hours * 3600)
        return now >= deadline
    }

    /// Require a confirmed final status. A missing LIVE marker alone does not
    /// prove the match has finished; it could have been postponed or paused.
    static func isFinal(_ raw: String?) -> Bool {
        guard let raw else { return false }
        let status = raw.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        return ["FT", "FULL TIME", "FINAL", "FINISHED", "MATCH FINISHED",
                "ENDED", "COMPLETED", "AET", "AFTER EXTRA TIME", "PEN",
                "AFTER PENALTIES", "FINAL/OT", "FINAL/SO"].contains(status)
    }
}

/// Read-only master API. Never attach a provider credential to these URLs.
enum SportsZoneMasterAPI {
    static let base = "https://dreamcast-tv-sports-api.skiblaq.workers.dev"

    static func url(_ path: String, date: String? = nil) -> URL {
        var parts = URLComponents(string: base + path)!
        if let date { parts.queryItems = [URLQueryItem(name: "date", value: date)] }
        return parts.url!
    }

    static func data(_ path: String, date: String? = nil) async throws -> Data {
        var request = URLRequest(url: url(path, date: date))
        request.timeoutInterval = 15
        let (data, response) = try await URLSession.shared.data(for: request)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else {
            throw URLError(.badServerResponse)
        }
        return data
    }

    /// Include all UTC dates intersecting the selected local day and its next day.
    static func dates(for date: Date, includeTomorrow: Bool, calendar: Calendar = .current, now: Date = .now) -> [String] {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(secondsFromGMT: 0)
        formatter.dateFormat = "yyyy-MM-dd"
        let start = calendar.startOfDay(for: date)
        guard let end = calendar.date(byAdding: .day, value: includeTomorrow ? 2 : 1, to: start) else { return [] }
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(secondsFromGMT: 0)!
        let lower = utc.date(byAdding: .day, value: -2, to: utc.startOfDay(for: now))!
        let upper = utc.date(byAdding: .day, value: 7, to: utc.startOfDay(for: now))!
        var day = utc.startOfDay(for: start)
        var dates: [String] = []
        while day < end {
            if day >= lower && day <= upper { dates.append(formatter.string(from: day)) }
            day = utc.date(byAdding: .day, value: 1, to: day)!
        }
        return dates
    }

    static func fixtures(date: String) async throws -> [SportEvent] {
        let payload = try JSONDecoder().decode(DayResponse.self, from: await data("/v1/events", date: date))
        guard let events = payload.events else { throw URLError(.cannotParseResponse) }
        return events
    }
}

@MainActor
final class FixtureStore: ObservableObject {
    @Published private(set) var events: [SportEvent] = []
    @Published private(set) var eventSports: [String: String] = [:]
    @Published private(set) var nextDayEvents: [SportEvent] = []
    @Published private(set) var nextDaySports: [String: String] = [:]
    @Published private(set) var scoreUpdates: [String: SportFrameScore] = [:]
    @Published private(set) var liveScores: [String: SportFrameScore] = [:]
    @Published private(set) var lastScheduleUpdate: Date?
    @Published private(set) var loadedDate: Date?
    @Published private(set) var loading = false
    @Published private(set) var error: String?

    // Delete only the retired personal sports credential. Never touch the YouTube account.
    init() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "com.skidazzit.dreamcasttv2.sportsdb",
            kSecAttrAccount as String: "sportFrameSportsDBPremiumKey"
        ]
        SecItemDelete(query as CFDictionary)
    }

    func fetch(sports: [String], date: Date, quietly: Bool = false) async {
        if !quietly { loading = true; error = nil }
        defer { if !quietly { loading = false } }
        guard !sports.isEmpty else { events = []; eventSports = [:]; nextDayEvents = []; nextDaySports = [:]; return }
        let calendar = Calendar.current
        let isToday = calendar.isDateInToday(date)
        let tomorrow = calendar.date(byAdding: .day, value: 1, to: date) ?? date.addingTimeInterval(86_400)
        let dates = SportsZoneMasterAPI.dates(for: date, includeTomorrow: isToday)
        let followed = Set(sports.map { $0.lowercased() })
        var results: [SportEvent] = []
        var sportMap: [String: String] = [:]
        var upcoming: [SportEvent] = []
        var upcomingSports: [String: String] = [:]
        guard !dates.isEmpty else {
            if !quietly { error = "This date is outside the shared sports schedule." }
            return
        }
        do {
            for requestDate in dates {
                if Task.isCancelled { return }
                for event in try await SportsZoneMasterAPI.fixtures(date: requestDate) {
                    guard let sport = event.strSport, followed.contains(sport.lowercased()) else { continue }
                    if isOnLocalDay(event, date: date, calendar: calendar) {
                        sportMap[event.idEvent] = sport
                        results.append(event)
                    } else if isToday && isOnLocalDay(event, date: tomorrow, calendar: calendar) {
                        upcomingSports[event.idEvent] = sport
                        upcoming.append(event)
                    }
                }
            }
        } catch {
            if !quietly && !Task.isCancelled { self.error = "Could not load shared sports schedules. Last saved data is retained." }
            return
        }
        if Task.isCancelled { return }
        var ids = Set<String>()
        let fetched = results.filter { ids.insert($0.idEvent).inserted }
        loadedDate = date
        lastScheduleUpdate = Date()
        if eventFingerprint(events) != eventFingerprint(fetched) { events = fetched }
        if eventSports != sportMap { eventSports = sportMap }
        var upcomingIDs = Set<String>()
        let nextEvents = calendar.isDateInToday(date) ? upcoming.filter { upcomingIDs.insert($0.idEvent).inserted } : []
        let nextSports = calendar.isDateInToday(date) ? upcomingSports : [:]
        if eventFingerprint(nextDayEvents) != eventFingerprint(nextEvents) { nextDayEvents = nextEvents }
        if nextDaySports != nextSports { nextDaySports = nextSports }
    }

    func score(for event: SportEvent) -> SportFrameScore {
        let schedule = scoreUpdates[event.idEvent]
        let live = liveScores[event.idEvent]
        let fixture = SportFrameScore(home: event.intHomeScore, away: event.intAwayScore,
                                     status: event.dreamcastStatus == "awaiting_confirmation" ? "AWAITING_CONFIRMATION" : SportsZoneScoreRefreshPolicy.matchStatus(event.strStatus, progress: event.strProgress))
        // A confirmed result takes precedence when feeds update at different times.
        if let result = [live, schedule, fixture].compactMap({ $0 }).first(where: { SportsZoneScoreRefreshPolicy.isFinal($0.status) }) {
            return SportFrameScore(home: result.home ?? live?.home ?? schedule?.home ?? fixture.home,
                                   away: result.away ?? live?.away ?? schedule?.away ?? fixture.away,
                                   status: result.status)
        }
        return SportFrameScore(home: live?.home ?? schedule?.home ?? event.intHomeScore,
                               away: live?.away ?? schedule?.away ?? event.intAwayScore,
                               status: live?.status ?? schedule?.status ?? fixture.status)
    }

    func isFinal(_ event: SportEvent) -> Bool {
        SportsZoneScoreRefreshPolicy.isFinal(score(for: event).status)
    }

    /// Includes overdue unconfirmed fixtures without changing provider scores or finality.
    func isCompleted(_ event: SportEvent, now: Date = .now) -> Bool {
        let providerStatus = (event.strStatus ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if ["PST", "POSTPONED", "CANC", "CANCELLED", "CANCELED", "SUSP", "SUSPENDED", "ABD", "ABANDONED"].contains(providerStatus) {
            return isFinal(event)
        }
        return isFinal(event) || SportsZoneScoreRefreshPolicy.isOverdue(
            start: event.startDate, end: event.scheduledEndDate,
            sport: eventSports[event.idEvent] ?? event.strSport,
            status: score(for: event).status, now: now
        )
    }

    func isLive(_ event: SportEvent) -> Bool {
        // The live-score endpoint also returns scheduled fixtures. Require a
        // real in-play status and never label a future kickoff as live.
        if let startDate = event.startDate, startDate > Date() { return false }
        return SportsZoneScoreRefreshPolicy.isInPlay(score(for: event).status)
    }

    /// A single visible SportsZone page owns this loop. SwiftUI cancels it
    /// when the tab is hidden, Settings opens, or the app backgrounds.
    /// Scores only touch @Published score maps; the fixtures and player retain
    /// their identities between five-minute schedule refreshes.
    func pollSportsZone(sports: [String], date: Date, initialRefreshEnded: () -> Void = {}) async {
        await fetch(sports: sports, date: date)
        guard !Task.isCancelled else { return }
        guard !sports.isEmpty else { initialRefreshEnded(); return }
        let isToday = Calendar.current.isDateInToday(date)
        if isToday { await refreshLiveScores() }
        guard !Task.isCancelled else { return }
        initialRefreshEnded()
        var lastSchedule = Date()
        var lastLive = Date()
        while !Task.isCancelled {
            do { try await Task.sleep(for: .seconds(5)) } catch { return }
            guard !Task.isCancelled else { return }
            let now = Date()
            if SportsZoneScoreRefreshPolicy.isDue(since: lastSchedule, interval: SportsZoneScoreRefreshPolicy.upcomingInterval, now: now) {
                await fetch(sports: sports, date: date, quietly: true)
                lastSchedule = now
            }
            guard !Task.isCancelled else { return }
            if isToday && SportsZoneScoreRefreshPolicy.isDue(since: lastLive, interval: SportsZoneScoreRefreshPolicy.liveInterval, now: now) {
                await refreshLiveScores()
                lastLive = now
            }
        }
    }

    // Retain this entry point for callers outside the main polling loop.
    func refreshScores(sports: [String], date: Date) async {
        guard !sports.isEmpty else { return }
        var updates: [String: SportFrameScore] = [:]
        do {
            for day in SportsZoneMasterAPI.dates(for: date, includeTomorrow: false) {
                for event in try await SportsZoneMasterAPI.fixtures(date: day) {
                    updates[event.idEvent] = SportFrameScore(home: event.intHomeScore, away: event.intAwayScore,
                        status: event.dreamcastStatus == "awaiting_confirmation" ? "AWAITING_CONFIRMATION" : SportsZoneScoreRefreshPolicy.matchStatus(event.strStatus, progress: event.strProgress))
                }
            }
        } catch { return }
        if !Task.isCancelled && !updates.isEmpty && updates != scoreUpdates { scoreUpdates = updates }
    }

    func refreshLiveScores() async {
        do {
            let data = try await SportsZoneMasterAPI.data("/v1/live")
            guard let payload = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let rows = payload["events"] as? [[String: Any]],
                  let pending = payload["awaitingConfirmation"] as? [[String: Any]],
                  let completed = payload["recentResults"] as? [[String: Any]] else { return }
            var scores: [String: SportFrameScore] = [:]
            let stale = payload["stale"] as? Bool == true
            for (group, uncertain) in [(rows, stale), (pending, true), (completed, false)] {
                for row in group {
                    func field(_ key: String) -> String? {
                        if let value = row[key] as? String { return value }
                        if let value = row[key] as? NSNumber { return value.stringValue }
                        return nil
                    }
                    guard let eventID = field("idEvent") else { continue }
                    let status = uncertain ? "AWAITING_CONFIRMATION" : SportsZoneScoreRefreshPolicy.matchStatus(field("strStatus"), progress: field("strProgress"))
                    scores[eventID] = SportFrameScore(home: field("intHomeScore"), away: field("intAwayScore"), status: status)
                }
            }
            guard !Task.isCancelled else { return }
            // Preserve confirmed results even if the rolling master window drops them.
            for (id, old) in liveScores where SportsZoneScoreRefreshPolicy.isFinal(old.status) && !SportsZoneScoreRefreshPolicy.isFinal(scores[id]?.status) {
                scores[id] = old
            }
            if scores != liveScores { liveScores = scores }
        } catch {
            // Preserve the last known values during a temporary network failure.
        }
    }

    private func isOnLocalDay(_ event: SportEvent, date: Date, calendar: Calendar) -> Bool {
        if let kickoff = event.startDate { return calendar.isDate(kickoff, inSameDayAs: date) }
        // Older fixtures have no timestamp. Use their supplied date as a fallback.
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd"
        formatter.timeZone = calendar.timeZone
        guard let rawDate = event.dateEvent, let fallback = formatter.date(from: rawDate) else { return false }
        return calendar.isDate(fallback, inSameDayAs: date)
    }

    private func eventFingerprint(_ events: [SportEvent]) -> [String] {
        events.map {
            "\($0.idEvent)|\($0.strStatus ?? "")|\($0.strProgress ?? "")|\($0.intHomeScore ?? "")|\($0.intAwayScore ?? "")|\($0.strTimestamp ?? "")|\($0.dreamcastStatus ?? "")|\($0.dateEvent ?? "")|\($0.strTime ?? "")|\($0.strTimestampEnd ?? "")|\($0.dateEventEnd ?? "")|\($0.strTimeEnd ?? "")|\($0.strHomeTeamBadge ?? "")|\($0.strAwayTeamBadge ?? "")|\($0.strLeagueBadge ?? "")"
        }
    }
}

struct SportFrameBroadcaster: Identifiable {
    let id: String?
    let strChannel: String?
    let strLogo: String?
    var name: String { strChannel ?? "TV Channel" }
    var logoURL: URL? { strLogo.flatMap(URL.init(string:)) }
    var stableID: String { id ?? name }
}

@MainActor
enum SportFrameBroadcasts {
    static func fetch(event: SportEvent) async -> [SportFrameBroadcaster] {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(secondsFromGMT: 0)
        formatter.dateFormat = "yyyy-MM-dd"
        let today = formatter.string(from: .now)
        let tomorrow = formatter.string(from: Date().addingTimeInterval(86_400))
        let preferred = event.dateEvent ?? event.startDate.map { formatter.string(from: $0) }
        let dates = preferred == tomorrow ? [tomorrow, today] : [today, tomorrow]
        var seen = Set<String>()
        var results: [SportFrameBroadcaster] = []
        for date in dates {
            guard !Task.isCancelled else { return [] }
            guard let data = try? await SportsZoneMasterAPI.data("/v1/broadcasts", date: date),
                  let payload = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
                  let records = payload["tvevents"] as? [[String: Any]] else { continue }
            for row in records {
                func field(_ key: String) -> String? {
                    if let value = row[key] as? String { return value }
                    if let value = row[key] as? NSNumber { return value.stringValue }
                    return nil
                }
                guard field("idEvent") == event.idEvent,
                      let name = ["strChannel", "strTVStation", "strTVChannel"]
                        .compactMap({ field($0) }).first(where: { !$0.isEmpty }),
                      seen.insert(ChannelMatcher.normalize(name)).inserted else { continue }
                results.append(SportFrameBroadcaster(id: field("idChannel") ?? field("idTV"),
                                                     strChannel: name, strLogo: nil))
            }
        }
        return results
    }
}

