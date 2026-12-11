import Foundation

struct SportEvent: Decodable, Identifiable {
    let idEvent: String
    let strEvent: String?
    let strHomeTeam: String?
    let strAwayTeam: String?
    let strLeague: String?
    let idLeague: String?
    let strLeagueBadge: String?
    let strSport: String?
    let strHomeTeamBadge: String?
    let strAwayTeamBadge: String?
    let dateEvent: String?
    let strTime: String?
    let strTimestamp: String?
    let strStatus: String?
    let strProgress: String?
    let intHomeScore: String?
    let intAwayScore: String?

    var strVideo: String? = nil
    var dreamcastStatus: String? = nil
    var strEventTime: String? = nil
    var strTimeEnd: String? = nil
    var dateEventEnd: String? = nil
    var strTimestampEnd: String? = nil

    /// Prefer a supplied UTC end time; otherwise use the app's completion window.
    var scheduledEndDate: Date? {
        if let strTimestampEnd {
            let formatter = ISO8601DateFormatter()
            if let date = formatter.date(from: strTimestampEnd) { return date }
            formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
            if let date = formatter.date(from: strTimestampEnd) { return date }
        }
        if let strTimeEnd, let date = dateEventEnd ?? dateEvent {
            let formatter = DateFormatter()
            formatter.locale = Locale(identifier: "en_US_POSIX")
            formatter.timeZone = TimeZone(secondsFromGMT: 0)
            formatter.dateFormat = strTimeEnd.count == 5 ? "yyyy-MM-dd HH:mm" : "yyyy-MM-dd HH:mm:ss"
            if let end = formatter.date(from: "\(date) \(strTimeEnd)") {
                if let startDate, end < startDate {
                    return end.addingTimeInterval(24 * 60 * 60)
                }
                return end
            }
        }
        return nil
    }

    var id: String { idEvent }

    /// Sort full kickoff timestamps, newest first. Unknown dates go last.
    /// The event ID keeps the order stable when kickoffs are equal.
    static func newestFirst(_ lhs: SportEvent, _ rhs: SportEvent) -> Bool {
        let left = lhs.startDate ?? .distantPast
        let right = rhs.startDate ?? .distantPast
        if left != right { return left > right }
        return lhs.idEvent < rhs.idEvent
    }

    /// Sort by full kickoff date and time, earliest first.
    /// Unknown kickoff dates stay last and IDs break ties consistently.
    static func oldestFirst(_ lhs: SportEvent, _ rhs: SportEvent) -> Bool {
        let left = lhs.startDate ?? .distantFuture
        let right = rhs.startDate ?? .distantFuture
        if left != right { return left < right }
        return lhs.idEvent < rhs.idEvent
    }

    var name: String {
        if let strEvent, !strEvent.isEmpty { return strEvent }
        let teams = [strHomeTeam, strAwayTeam].compactMap { $0 }.joined(separator: " vs ")
        return teams.isEmpty ? "Upcoming event" : teams
    }
    var league: String { strLeague ?? "Other league" }
    var leagueBadge: URL? { strLeagueBadge.flatMap(URL.init(string:)) }
    var homeBadge: URL? { strHomeTeamBadge.flatMap(URL.init(string:)) }
    var awayBadge: URL? { strAwayTeamBadge.flatMap(URL.init(string:)) }
    var kickoff: String { [dateEvent, strTime].compactMap { $0 }.joined(separator: "  ") }

    var startDate: Date? {
        let iso = ISO8601DateFormatter()
        if let strTimestamp {
            if let date = iso.date(from: strTimestamp) { return date }
            iso.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
            if let date = iso.date(from: strTimestamp) { return date }
            // The master API also supplies UTC timestamps without a Z suffix.
            iso.formatOptions = [.withInternetDateTime]
            if let date = iso.date(from: strTimestamp + "Z") { return date }
        }
        guard let dateEvent, let time = strTime ?? strEventTime else { return nil }
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(secondsFromGMT: 0)
        formatter.dateFormat = time.count == 5 ? "yyyy-MM-dd HH:mm" : "yyyy-MM-dd HH:mm:ss"
        return formatter.date(from: "\(dateEvent) \(time)")
    }

    var isLive: Bool {
        if dreamcastStatus == "awaiting_confirmation" { return false }
        if let startDate, startDate > Date() { return false }
        return SportsZoneScoreRefreshPolicy.isInPlay(SportsZoneScoreRefreshPolicy.matchStatus(strStatus, progress: strProgress))
    }

    var isUpcoming: Bool { !isLive && (startDate.map { $0 > Date() } ?? false) }
    var timeLabel: String {
        guard let startDate else { return strTime ?? "Time TBA" }
        return startDate.formatted(date: .omitted, time: .shortened)
    }
}

struct DayResponse: Decodable { let events: [SportEvent]? }

enum ChannelMatcher {
    static func normalize(_ text: String) -> String {
        let normalized = text.lowercased().unicodeScalars.map {
            CharacterSet.alphanumerics.contains($0) ? String($0) : " "
        }
        return normalized.joined().split(separator: " ").joined(separator: " ")
    }

}
