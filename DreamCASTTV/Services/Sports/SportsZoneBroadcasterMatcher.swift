import Foundation

/// Matches the broadcaster's full network name while allowing common IPTV
/// region and stream-quality labels. Other networks in the same family are
/// deliberately excluded (ESPN is not ESPN 2, ESPN+, or ESPN Deportes).
nonisolated enum SportsZoneBroadcasterMatcher {
    enum Match: Int, Equatable {
        case exact = 100
        case feedVariant = 75
        case close = 55

        var score: Int { rawValue }
    }

    // Only transport/quality labels belong here. Network names and service
    // labels such as News, Deportes, Plus and 2 must never be stripped.
    private static let feedLabels: Set<String> = [
        "sd", "hd", "fhd", "fullhd", "uhd", "4k", "8k", "hdr", "hdr10",
        "480p", "576p", "720p", "1080p", "2160p", "720", "1080", "2160",
        "avc", "hevc", "h264", "h265", "50fps", "60fps", "backup", "bkp", "alt",
        "raw", "uhd50", "hd50", "hdrip", "mpeg4", "mpeg2", "hfr", "1080i", "50hz", "60hz"
    ]
    private static let regionLabels: Set<String> = [
        "us", "usa", "uk", "gb", "ca", "au", "de", "fr", "it", "es", "pt",
        "br", "nl", "mx", "eu", "latam", "at", "ch", "ro", "lv", "bg", "hr", "rs",
        "germany", "deutschland", "romania", "bulgaria", "latvia", "croatia", "serbia"
    ]

    /// Prepare once when searching a large IPTV playlist. This avoids folding
    /// the selected broadcaster name for every channel.
    struct Lookup: Sendable {
        private let expected: [String]

        private let network: [String]
        private let compact: String

        init?(broadcaster: String) {
            expected = SportsZoneBroadcasterMatcher.networkTokens(broadcaster)
            network = Self.networkName(expected)
            compact = network.joined()
            guard !compact.isEmpty else { return nil }
        }

        func match(channelName: String) -> Match? {
            let tokens = SportsZoneBroadcasterMatcher.networkTokens(channelName)
            if tokens == expected { return .exact }
            let candidate = Self.networkName(tokens)
            if candidate == network { return .feedVariant }
            if candidate.joined() == compact { return .close }

            // Allow a single spelling error in a long word. Short call signs,
            // channel numbers and extra service names must still match.
            guard network.count == candidate.count else { return nil }
            var differences = 0
            for (lhs, rhs) in zip(network, candidate) where lhs != rhs {
                guard differences == 0, min(lhs.count, rhs.count) >= 5,
                      lhs.allSatisfy({ $0.isLetter }), rhs.allSatisfy({ $0.isLetter }),
                      abs(lhs.count - rhs.count) <= 1 else { return nil }
                if lhs.count == rhs.count {
                    guard zip(lhs, rhs).filter({ $0.0 != $0.1 }).count == 1 else { return nil }
                } else {
                    let (shorter, longer) = lhs.count < rhs.count ? (lhs, rhs) : (rhs, lhs)
                    let prefix = zip(shorter, longer).prefix { $0.0 == $0.1 }.count
                    guard shorter.dropFirst(prefix) == longer.dropFirst(prefix + 1) else { return nil }
                }
                differences += 1
            }
            return .close
        }

        private static func networkName(_ tokens: [String]) -> [String] {
            let labels = SportsZoneBroadcasterMatcher.regionLabels
            let quality = SportsZoneBroadcasterMatcher.feedLabels
            return tokens.drop(while: { labels.contains($0) || quality.contains($0) })
                .reversed().drop(while: { labels.contains($0) || quality.contains($0) })
                .reversed().map { $0 == "sports" ? "sport" : $0 }
        }
    }

    static func match(broadcaster: String, channelName: String) -> Match? {
        Lookup(broadcaster: broadcaster)?.match(channelName: channelName)
    }

    private static func networkTokens(_ raw: String) -> [String] {
        // The normal text fold removes punctuation. Preserve a plus suffix,
        // because ESPN+ and ESPN are different networks.
        let folded = raw.precomposedStringWithCompatibilityMapping.lowercased()
            .replacingOccurrences(of: "+", with: " plus ")
            .replacingOccurrences(of: "h.264", with: "h264")
            .replacingOccurrences(of: "h.265", with: "h265")
            .replacingOccurrences(of: "50 fps", with: "50fps")
            .replacingOccurrences(of: "60 fps", with: "60fps")
        return SportsMatcher.normalize(folded)
            .split(separator: " ")
            .flatMap { expandNetworkNumber(String($0)) }
    }

    private static func expandNetworkNumber(_ word: String) -> [String] {
        // ESPN2 == ESPN 2 and BBC1 == BBC 1; both remain different from ESPN/BBC.
        guard !feedLabels.contains(word), let firstDigit = word.firstIndex(where: { $0.isNumber }) else { return [word] }
        let prefix = word[..<firstDigit]
        let number = word[firstDigit...]
        guard prefix.count >= 2, number.count <= 2,
              prefix.allSatisfy({ $0.isLetter }), number.allSatisfy({ $0.isNumber }) else { return [word] }
        return [String(prefix), String(number)]
    }
}
