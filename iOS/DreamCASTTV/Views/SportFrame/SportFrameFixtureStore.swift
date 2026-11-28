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
    static let liveInterval: TimeInterval = 160
    static let premiumInterval: TimeInterval = 160
    static let upcomingInterval: TimeInterval = 5 * 60

    static func isDue(since previous: Date, interval: TimeInterval, now: Date) -> Bool {
        now.timeIntervalSince(previous) >= interval
    }

    private static func normalized(_ raw: String?) -> String {
        (raw ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
    }

    static func isScheduled(_ raw: String?) -> Bool {
        ["", "NS", "NOT STARTED", "SCHEDULED", "TIMED"].contains(normalized(raw))
    }

    static func isInPlay(_ raw: String?) -> Bool {
        let status = normalized(raw)
        let periods = ["LIVE", "IN PLAY", "IN-PLAY", "IN PROGRESS", "1H", "2H", "HT",
                       "ET", "Q1", "Q2", "Q3", "Q4", "OT", "P1", "P2", "P3",
                       "1Q", "2Q", "3Q", "4Q", "HALFTIME", "HALF TIME"]
        return periods.contains(status) || status.hasPrefix("LIVE ")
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

enum SportsDBAccess {
    private static let keychainAccount = "sportFrameSportsDBPremiumKey"

    /// An on-device Settings key overrides a build-time .env key.
    /// When neither is set, the public demo API remains available.
    static var hasSavedKey: Bool { loadKey() != nil }
    static var hasPremiumKey: Bool { hasSavedKey || bundledKey != nil }
    static var apiKey: String { loadKey() ?? bundledKey ?? "123" }
    static var isUsingBundledKey: Bool { loadKey() == nil && bundledKey != nil }

    private static var bundledKey: String? {
        guard let raw = Bundle.main.object(forInfoDictionaryKey: "TheSportsDBAPIKey") as? String else {
            return nil
        }
        let cleaned = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        // Match the manual Keychain validation. Empty templates and the public
        // demo key must not be treated as a configured Premium subscription.
        guard !cleaned.isEmpty, cleaned != "123",
              cleaned.unicodeScalars.allSatisfy({
                  CharacterSet.alphanumerics.contains($0)
              }) else { return nil }
        return cleaned
    }

    private static var keyQuery: [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: "com.skidazzit.dreamcasttv2.sportsdb",
         kSecAttrAccount as String: keychainAccount]
    }

    private static func loadKey() -> String? {
        var query = keyQuery
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: AnyObject?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    static func save(_ key: String) -> Bool {
        let cleaned = key.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty, cleaned.unicodeScalars.allSatisfy({
            CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789").contains($0)
        }) else { return false }
        let values: [String: Any] = [kSecValueData as String: Data(cleaned.utf8),
                                     kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlock]
        let status = SecItemUpdate(keyQuery as CFDictionary, values as CFDictionary)
        if status == errSecSuccess { return true }
        guard status == errSecItemNotFound else { return false }
        var query = keyQuery
        query.merge(values) { _, new in new }
        return SecItemAdd(query as CFDictionary, nil) == errSecSuccess
    }

    static func remove() { SecItemDelete(keyQuery as CFDictionary) }
}

@MainActor
final class FixtureStore: ObservableObject {
    @Published private(set) var events: [SportEvent] = []
    @Published private(set) var eventSports: [String: String] = [:]
    @Published private(set) var nextDayEvents: [SportEvent] = []
    @Published private(set) var nextDaySports: [String: String] = [:]
    @Published private(set) var scoreUpdates: [String: SportFrameScore] = [:]
    @Published private(set) var liveScores: [String: SportFrameScore] = [:]
    private var displayedDate: Date?
    @Published private(set) var loading = false
    @Published private(set) var error: String?

    func fetch(sports: [String], date: Date, quietly: Bool = false) async {
        if !quietly { loading = true; error = nil }
        defer { if !quietly && !Task.isCancelled { loading = false } }
        guard !sports.isEmpty else { events = []; eventSports = [:]; nextDayEvents = []; nextDaySports = [:]; return }
        let day = DateFormatter()
        day.dateFormat = "yyyy-MM-dd"
        day.timeZone = .current
        let calendar = Calendar.current
        let tomorrow = calendar.date(byAdding: .day, value: 1, to: date) ?? date.addingTimeInterval(86_400)
        var results: [SportEvent] = []
        var sportMap: [String: String] = [:]
        var upcoming: [SportEvent] = []
        var upcomingSports: [String: String] = [:]
        var failures = 0
        for sport in sports {
            if Task.isCancelled { return }
            // UTC kickoff times can land on the following calendar day.
            // Fetch both API dates and sort them into the viewer's local day.
            for requestDate in [date, tomorrow] {
                if Task.isCancelled { return }
                var parts = URLComponents(string: "https://www.thesportsdb.com/api/v1/json/\(SportsDBAccess.apiKey)/eventsday.php")!
                parts.queryItems = [URLQueryItem(name: "d", value: day.string(from: requestDate)),
                                    URLQueryItem(name: "s", value: sport)]
                guard let url = parts.url else { failures += 1; continue }
                do {
                    let (data, response) = try await URLSession.shared.data(for: URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData))
                    guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
                    let dayEvents = try JSONDecoder().decode(DayResponse.self, from: data).events ?? []
                    for event in dayEvents {
                        if isOnLocalDay(event, date: date, calendar: calendar) {
                            sportMap[event.idEvent] = sport
                            results.append(event)
                        } else if calendar.isDateInToday(date) && isOnLocalDay(event, date: tomorrow, calendar: calendar) {
                            upcomingSports[event.idEvent] = sport
                            upcoming.append(event)
                        }
                    }
                } catch {
                    failures += 1
                }
            }
        }
        if Task.isCancelled { return }
        // One event may appear under multiple sport labels. Keep its first copy.
        var ids = Set<String>()
        let fetched = results.filter { ids.insert($0.idEvent).inserted }
        if failures == sports.count * 2, let displayedDate, calendar.isDate(displayedDate, inSameDayAs: date) {
            if !quietly { error = "Could not load sports schedules." }
            return
        }
        displayedDate = date
        // A fresh day response supersedes score-only data from an earlier poll.
        var updates = scoreUpdates
        for event in fetched where !SportsZoneScoreRefreshPolicy.isFinal(updates[event.idEvent]?.status) {
            updates.removeValue(forKey: event.idEvent)
        }
        if updates != scoreUpdates { scoreUpdates = updates }
        if eventFingerprint(events) != eventFingerprint(fetched) { events = fetched }
        if eventSports != sportMap { eventSports = sportMap }
        if !quietly && failures > 0 { error = failures == sports.count * 2 ? "Could not load sports schedules." : nil }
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
                                      status: event.strStatus, progress: event.strProgress)
        let sources = [live, schedule, fixture].compactMap { $0 }
        let preferred = sources.first { SportsZoneScoreRefreshPolicy.isFinal($0.status) }
            ?? sources.first { !SportsZoneScoreRefreshPolicy.isScheduled($0.status) }
        return SportFrameScore(home: preferred?.home ?? live?.home ?? schedule?.home ?? fixture.home,
                               away: preferred?.away ?? live?.away ?? schedule?.away ?? fixture.away,
                               status: preferred?.status ?? live?.status ?? schedule?.status ?? fixture.status)
    }

    func isFinal(_ event: SportEvent) -> Bool {
        SportsZoneScoreRefreshPolicy.isFinal(score(for: event).status)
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
        if isToday && SportsDBAccess.hasPremiumKey {
            await refreshLiveScores()
        }
        guard !Task.isCancelled else { return }

        initialRefreshEnded()
        var lastSchedule = Date()
        var lastLive = Date()
        var lastPremium = Date()
        var verifiedFinalIDs = Set(events.filter {
            SportsZoneScoreRefreshPolicy.isFinal(score(for: $0).status)
        }.map(\.idEvent))

        while !Task.isCancelled {
            try? await Task.sleep(for: .seconds(5))
            guard !Task.isCancelled else { return }
            let now = Date()
            let scheduleDue = SportsZoneScoreRefreshPolicy.isDue(
                since: lastSchedule, interval: SportsZoneScoreRefreshPolicy.upcomingInterval, now: now
            )
            let liveDue = isToday && events.contains { event in
                isLive(event) || (SportsZoneScoreRefreshPolicy.isScheduled(score(for: event).status)
                    && (event.startDate ?? .distantFuture) <= now)
            }
                && SportsZoneScoreRefreshPolicy.isDue(
                    since: lastLive, interval: SportsZoneScoreRefreshPolicy.liveInterval, now: now
                )
            let premiumDue = isToday && SportsDBAccess.hasPremiumKey
                && SportsZoneScoreRefreshPolicy.isDue(
                    since: lastPremium, interval: SportsZoneScoreRefreshPolicy.premiumInterval, now: now
                )

            if scheduleDue {
                await fetch(sports: sports, date: date, quietly: true)
                lastSchedule = now
            }
            guard !Task.isCancelled else { return }
            if liveDue && !scheduleDue {
                await refreshScores(sports: sports, date: date)
            }
            if liveDue { lastLive = now }
            guard !Task.isCancelled else { return }
            if premiumDue {
                await refreshLiveScores()
                lastPremium = now
            }
            guard !Task.isCancelled else { return }

            // A live match that becomes FINAL gets exactly one last V1 score
            // check. Never keep polling that finished match every cycle.
            let finalIDs = Set(events.filter {
                SportsZoneScoreRefreshPolicy.isFinal(score(for: $0).status)
            }.map(\.idEvent))
            // Verify a new final once, even if the API skipped directly
            // from Scheduled to Final between the five-minute polls.
            let newlyFinal = finalIDs.subtracting(verifiedFinalIDs)
            if !newlyFinal.isEmpty {
                verifiedFinalIDs.formUnion(newlyFinal)
                await refreshScores(sports: sports, date: date)
                guard !Task.isCancelled else { return }
            }
        }
    }

    // Refresh scores without changing the event list, card IDs, or loading state.
    func refreshScores(sports: [String], date: Date) async {
        guard !sports.isEmpty else { return }
        let formatter = DateFormatter()
        formatter.dateFormat = "yyyy-MM-dd"
        formatter.timeZone = .current
        let tomorrow = Calendar.current.date(byAdding: .day, value: 1, to: date) ?? date.addingTimeInterval(86_400)
        var updates: [String: SportFrameScore] = [:]
        for sport in sports {
            for requestDate in [date, tomorrow] {
                if Task.isCancelled { return }
                var parts = URLComponents(string: "https://www.thesportsdb.com/api/v1/json/\(SportsDBAccess.apiKey)/eventsday.php")!
                parts.queryItems = [URLQueryItem(name: "d", value: formatter.string(from: requestDate)),
                                    URLQueryItem(name: "s", value: sport)]
                guard let url = parts.url else { continue }
                do {
                    let (data, response) = try await URLSession.shared.data(for: URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData))
                    guard (response as? HTTPURLResponse)?.statusCode == 200 else { continue }
                    for event in try JSONDecoder().decode(DayResponse.self, from: data).events ?? [] {
                        updates[event.idEvent] = SportFrameScore(home: event.intHomeScore, away: event.intAwayScore, status: event.strStatus, progress: event.strProgress)
                    }
                } catch { continue }
            }
        }
        if !Task.isCancelled && !updates.isEmpty && updates != scoreUpdates { scoreUpdates = updates }
    }

    // Premium V2 is polled every 160 seconds by the SportsZone page loop.
    func refreshLiveScores() async {
        guard SportsDBAccess.hasPremiumKey,
              let url = URL(string: "https://www.thesportsdb.com/api/v2/json/livescore/all") else { return }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData)
        request.setValue(SportsDBAccess.apiKey, forHTTPHeaderField: "X_API_KEY")
        do {
            let (data, response) = try await URLSession.shared.data(for: request)
            guard (response as? HTTPURLResponse)?.statusCode == 200,
                  let payload = try JSONSerialization.jsonObject(with: data) as? [String: Any] else { throw URLError(.badServerResponse) }
            let rows = payload.values.compactMap { $0 as? [[String: Any]] }.first ?? []
            var scores: [String: SportFrameScore] = [:]
            for row in rows {
                let eventID = (row["idEvent"] as? String) ?? (row["idEvent"] as? Int).map { String($0) }
                guard let eventID else { continue }
                func field(_ key: String) -> String? {
                    if let value = row[key] as? String { return value }
                    if let value = row[key] as? NSNumber { return value.stringValue }
                    return nil
                }
                scores[eventID] = SportFrameScore(home: field("intHomeScore"), away: field("intAwayScore"), status: field("strStatus"), progress: field("strProgress"))
            }
            guard !Task.isCancelled else { return }
            if scores != liveScores { liveScores = scores }
        } catch {
            if !Task.isCancelled && self.error == nil { self.error = "Could not refresh live scores." }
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
            "\($0.idEvent)|\($0.strStatus ?? "")|\($0.strProgress ?? "")|\($0.intHomeScore ?? "")|\($0.intAwayScore ?? "")|\($0.strTimestamp ?? "")"
        }
    }
}
