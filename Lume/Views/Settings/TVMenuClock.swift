#if os(tvOS)
import SwiftUI

enum TVClockFormat: String, CaseIterable {
    case device, twelveHour, twentyFourHour

    var title: String {
        switch self {
        case .device: "Apple TV Default"
        case .twelveHour: "12-hour"
        case .twentyFourHour: "24-hour"
        }
    }
}

struct TVMenuClock: View {
    static let visibleKey = "dreamcast.tv.clock.visible"
    static let formatKey = "dreamcast.tv.clock.format"
    static let zoneKey = "dreamcast.tv.clock.zone"
    static let secondsKey = "dreamcast.tv.clock.seconds"

    @AppStorage(visibleKey) private var visible = true
    @AppStorage(formatKey) private var format = TVClockFormat.device
    @AppStorage(zoneKey) private var zone = ""
    @AppStorage(secondsKey) private var seconds = false
    @Environment(\.locale) private var locale
    @Environment(\.timeZone) private var deviceZone

    static func zoneTitle(_ id: String) -> String {
        id.isEmpty ? "Apple TV Default" : id.replacingOccurrences(of: "_", with: " ")
    }

    var body: some View {
        if visible {
            let interval: TimeInterval = seconds ? 1 : 60
            let now = Date.now.timeIntervalSinceReferenceDate
            let start = Date(timeIntervalSinceReferenceDate: (now / interval).rounded(.down) * interval)
            let formatter = timeFormatter
            TimelineView(.periodic(from: start, by: interval)) { tick in
                Text(verbatim: formatter.string(from: tick.date))
                    .font(.system(size: 22, weight: .semibold))
                    .monospacedDigit()
                    .fixedSize()
                    .foregroundStyle(.white)
                    .padding(.horizontal, 14)
            }
        }
    }

    private var timeFormatter: DateFormatter {
        let formatter = DateFormatter()
        formatter.timeZone = TimeZone(identifier: zone) ?? deviceZone
        if format == .device {
            formatter.locale = locale
            formatter.timeStyle = seconds ? .medium : .short
        } else {
            formatter.locale = Locale(identifier: "en_US_POSIX")
            if format == .twelveHour {
                formatter.dateFormat = seconds ? "h:mm:ss a" : "h:mm a"
            } else {
                formatter.dateFormat = seconds ? "HH:mm:ss" : "HH:mm"
            }
        }
        return formatter
    }
}

struct TVClockZonePicker: View {
    @Binding var selection: String
    @Environment(\.dismiss) private var dismiss
    @State private var search = ""
    private static let zones = TimeZone.knownTimeZoneIdentifiers.sorted()

    var body: some View {
        NavigationStack {
            List {
                row("")
                ForEach(Self.zones.filter {
                    search.isEmpty || TVMenuClock.zoneTitle($0).localizedCaseInsensitiveContains(search)
                }, id: \.self) { id in
                    row(id)
                }
            }
            .navigationTitle("Time Zone")
            .searchable(text: $search, prompt: "Search by city or region")
        }
    }

    private func row(_ id: String) -> some View {
        Button {
            selection = id
            dismiss()
        } label: {
            HStack {
                Text(TVMenuClock.zoneTitle(id))
                Spacer()
                if selection == id { Image(systemName: "checkmark") }
            }
        }
    }
}
#endif
