import Foundation
import Testing
@testable import Lume

@MainActor
struct SportsZoneScoreRefreshTests {
    @Test func liveAndPremiumScoresRefreshEvery60Seconds() {
        let start = Date(timeIntervalSince1970: 1_800_000_000)
        let early = start.addingTimeInterval(59)
        let due = start.addingTimeInterval(60)
        #expect(SportsZoneScoreRefreshPolicy.liveInterval == 60)
        #expect(SportsZoneScoreRefreshPolicy.premiumInterval == 60)
        for interval in [SportsZoneScoreRefreshPolicy.liveInterval, SportsZoneScoreRefreshPolicy.premiumInterval] {
            #expect(!SportsZoneScoreRefreshPolicy.isDue(since: start, interval: interval, now: early))
            #expect(SportsZoneScoreRefreshPolicy.isDue(since: start, interval: interval, now: due))
        }
    }

    @Test func upcomingFixturesRefreshEveryFiveMinutes() {
        let start = Date(timeIntervalSince1970: 1_800_000_000)
        #expect(SportsZoneScoreRefreshPolicy.upcomingInterval == 300)
        #expect(!SportsZoneScoreRefreshPolicy.isDue(
            since: start, interval: SportsZoneScoreRefreshPolicy.upcomingInterval,
            now: start.addingTimeInterval(299)
        ))
        #expect(SportsZoneScoreRefreshPolicy.isDue(
            since: start, interval: SportsZoneScoreRefreshPolicy.upcomingInterval,
            now: start.addingTimeInterval(300)
        ))
    }

    @Test func finalProgressEndsALiveFixture() throws {
        let data = Data(#"{"idEvent":"42","strStatus":"LIVE","strProgress":"FT","intHomeScore":"2","intAwayScore":"1"}"#.utf8)
        let event = try JSONDecoder().decode(SportEvent.self, from: data)
        let store = FixtureStore()
        #expect(store.score(for: event) == SportFrameScore(home: "2", away: "1", status: "FT"))
        #expect(!store.isLive(event))
        #expect(SportsZoneScoreRefreshPolicy.matchStatus("2H", progress: "90+5") == "2H")
        #expect(SportsZoneScoreRefreshPolicy.matchStatus("AET", progress: "FT") == "AET")
    }

    @Test func finalScoreChecksRequireAConfirmedFinalStatus() {
        for status in ["FT", "Final", "Match Finished", "AET", "PEN", "Final/OT"] {
            #expect(SportsZoneScoreRefreshPolicy.isFinal(status))
        }
        for status in ["LIVE", "1H", "HT", "2H", "Q4", "Scheduled", "Postponed", ""] {
            #expect(!SportsZoneScoreRefreshPolicy.isFinal(status))
        }
        #expect(!SportsZoneScoreRefreshPolicy.isFinal(nil))
    }
    @Test func overdueCompletionPreservesProviderStatus() {
        let start = Date(timeIntervalSince1970: 1_800_000_000)
        for status in ["NS", "AWAITING_CONFIRMATION"] {
            #expect(!SportsZoneScoreRefreshPolicy.isOverdue(start: start, end: nil, sport: "Soccer", status: status, now: start.addingTimeInterval(8999)))
            #expect(SportsZoneScoreRefreshPolicy.isOverdue(start: start, end: nil, sport: "Soccer", status: status, now: start.addingTimeInterval(9000)))
            #expect(!SportsZoneScoreRefreshPolicy.isFinal(status))
        }
        for status in ["LIVE", "Q4", "Postponed", "Cancelled"] {
            #expect(!SportsZoneScoreRefreshPolicy.isOverdue(start: start, end: nil, sport: "Soccer", status: status, now: start.addingTimeInterval(30000)))
        }
        let end = start.addingTimeInterval(7200)
        #expect(SportsZoneScoreRefreshPolicy.isOverdue(start: start, end: end, sport: "Soccer", status: "NS", now: end))
        #expect(!SportsZoneScoreRefreshPolicy.isOverdue(start: start, end: nil, sport: "Baseball", status: "NS", now: end))
    }
}
