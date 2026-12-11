#if os(iOS)
import SwiftUI

/// App identity, description and Discord community.
struct MobileAboutSettingsView: View {
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 36) {
                identitySection
                descriptionSection
            }
            .frame(maxWidth: 760, alignment: .leading)
            .padding(20)
            .frame(maxWidth: .infinity, alignment: .topLeading)
        }
        .platformNavigationTitle("About")
    }

    private var identitySection: some View {
        VStack(alignment: .leading, spacing: 8) {
            sectionTitle("About")
            HStack(spacing: 18) {
                Image("DreamCASTHeaderLogo")
                    .resizable()
                    .scaledToFit()
                    .frame(width: 60, height: 60)
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text("DreamCAST TV")
                        .font(.title2.weight(.semibold))
                    Text("Version \(SupportInfo.appVersion)")
                        .foregroundStyle(.secondary)
                }
                Spacer(minLength: 0)
            }
            .padding(.vertical, 8)
        }
    }

    private var descriptionSection: some View {
        VStack(alignment: .leading, spacing: 16) {
            sectionTitle("DreamCAST TV")
            detail("DreamCAST TV is an IPTV player for Apple TV. Add a playlist from your provider to browse the live TV guide, save favorite channels, follow fixtures and scores in SportsZone, and watch multiple channels at once with Multi-View.")
            detail("Created by SKiDazzit.")
            sectionTitle("Contact us on Discord")
            VStack(alignment: .leading, spacing: 12) {
                if let discordURL = SupportInfo.discordURL {
                    Link(destination: discordURL) {
                        VStack(alignment: .leading, spacing: 12) {
                            Image("DreamCASTDiscordQR")
                                .resizable()
                                .interpolation(.none)
                                .scaledToFit()
                                .frame(width: 180, height: 180)
                                .clipShape(RoundedRectangle(cornerRadius: 10))
                                .accessibilityLabel("Scan to join DreamCAST TV on Discord")
                            Text(verbatim: SupportInfo.discord)
                        }
                    }
                }
                Text("Tap the link or scan the code to join the DreamCAST TV Discord.")
                    .foregroundStyle(.secondary)
            }
        }
    }

    private func sectionTitle(_ title: LocalizedStringKey) -> some View {
        Text(title)
            .font(.title2.weight(.semibold))
            .accessibilityAddTraits(.isHeader)
    }

    private func detail(_ text: LocalizedStringKey) -> some View {
        Text(text)
            .foregroundStyle(.secondary)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.vertical, 10)
    }

}
#endif
