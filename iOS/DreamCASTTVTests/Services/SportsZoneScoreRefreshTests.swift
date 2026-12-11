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

    @Test func reportedQuarterOverridesNotStartedButRespectsFinalAndPostponed() {
        for period in ["Q1", "2Q", "Halftime", "In Progress", "IN7"] {
            let score = SportFrameScore(home: nil, away: nil, status: "NS", progress: period)
            #expect(SportsZoneScoreRefreshPolicy.isInPlay(score.status))
        }
        for status in ["Final", "Postponed"] {
            let score = SportFrameScore(home: nil, away: nil, status: status, progress: "Q1")
            #expect(score.status == status)
        }
        #expect(!SportsZoneScoreRefreshPolicy.isInPlay("NS"))
    }

    @Test func finalScoreChecksRequireAConfirmedFinalStatus() {
        for status in ["FT", "Final", "Match Finished", "AET", "PEN", "Final/OT"] {
            #expect(SportsZoneScoreRefreshPolicy.isFinal(status))
        }
        for status in ["LIVE", "1H", "HT", "2H", "Q4", "Scheduled", "Postponed", "AWAITING_CONFIRMATION", ""] {
            #expect(!SportsZoneScoreRefreshPolicy.isFinal(status))
        }
        #expect(!SportsZoneScoreRefreshPolicy.isFinal(nil))
    }
    @Test func overdueFixturesRespectEndBoundaryAndLiveStatus() {
        let start = Date(timeIntervalSince1970: 1_800_000_000)
        let end = start.addingTimeInterval(7200)
        #expect(!SportsZoneScoreRefreshPolicy.isOverdue(
            start: start, end: end, sport: "Soccer", status: "AWAITING_CONFIRMATION", now: end.addingTimeInterval(-1)
        ))
        #expect(SportsZoneScoreRefreshPolicy.isOverdue(
            start: start, end: end, sport: "Soccer", status: "AWAITING_CONFIRMATION", now: end
        ))
        for status in ["LIVE", "Q4", "Postponed", "Cancelled"] {
            #expect(!SportsZoneScoreRefreshPolicy.isOverdue(
                start: start, end: end, sport: "Soccer", status: status, now: end.addingTimeInterval(3600)
            ))
        }
    }

    @Test func missingEndUsesSportWindowWithoutInventingFinalScores() {
        let start = Date(timeIntervalSince1970: 1_800_000_000)
        #expect(SportsZoneScoreRefreshPolicy.isOverdue(
            start: start, end: nil, sport: "Soccer", status: "NS", now: start.addingTimeInterval(9000)
        ))
        #expect(!SportsZoneScoreRefreshPolicy.isOverdue(
            start: start, end: nil, sport: "American Football", status: "NS", now: start.addingTimeInterval(9000)
        ))
        #expect(!SportsZoneScoreRefreshPolicy.isOverdue(
            start: nil, end: nil, sport: "Soccer", status: "NS", now: start
        ))
        #expect(!SportsZoneScoreRefreshPolicy.isFinal("AWAITING_CONFIRMATION"))
    }

}
