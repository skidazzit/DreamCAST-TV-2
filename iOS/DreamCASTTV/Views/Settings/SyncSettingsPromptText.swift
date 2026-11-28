import SwiftUI

/// Titles and messages of the Sync confirmations, shared with the tvOS pane.
enum SyncSettingsPromptText {
    static let privacyNote: LocalizedStringKey = "End-to-end encrypted"

    static func name(of backend: SyncBackendSelection) -> LocalizedStringKey {
        switch backend {
        case .icloud: "iCloud"
        case .lumecloud: "DreamCAST TV Cloud"
        case .off: "Off"
        }
    }

    static func title(_ prompt: SyncSettingsModel.Prompt) -> Text {
        switch prompt {
        case .switchTo(.icloud): Text("Switch to iCloud?")
        case .switchTo(.lumecloud): Text("Switch to DreamCAST TV Cloud?")
        case .switchTo(.off): Text("Turn Off Sync?")
        case .setUpLumeCloud: Text("Set Up DreamCAST TV Cloud")
        case .leave: Text("Leave DreamCAST TV Cloud?")
        case .deleteAccount: Text("Delete DreamCAST TV Cloud Account?")
        }
    }

    static func message(_ prompt: SyncSettingsModel.Prompt, leaveTarget: SyncBackendSelection) -> Text {
        switch prompt {
        case .switchTo(.icloud):
            Text("Your profiles, playlists and viewing on this device are merged with what’s in iCloud. Nothing is deleted.")
        case .switchTo(.lumecloud):
            Text(verbatim: String(localized: "Your profiles, playlists and viewing on this device are merged with your DreamCAST TV Cloud account. Nothing is deleted.")
                + "\n\n" + otherAppleDevicesNote)
        case .switchTo(.off):
            Text("Changes stay on this device until you turn sync back on. Nothing is deleted.")
        case .setUpLumeCloud:
            Text(verbatim: String(localized: "End-to-end encrypted") + "\n\n" + otherAppleDevicesNote)
        case let .leave(otherDeviceNames):
            Text(verbatim: leaveMessage(otherDeviceNames: otherDeviceNames, leaveTarget: leaveTarget))
        case .deleteAccount:
            Text("Your synced data is deleted from DreamCAST TV Cloud for good, for every device on this account, including Android devices. What’s on this device stays.")
        }
    }

    /// Entering Lume Cloud writes the Apple-wide choice, but only a build that
    /// reads it follows: an older one stays on iCloud and stops seeing this
    /// device's changes.
    private static var otherAppleDevicesNote: String {
        String(localized: "Your other Apple devices that sync with iCloud follow once they run the latest version of DreamCAST TV. Until then, they don’t see changes from this device.")
    }

    private static func leaveMessage(otherDeviceNames: [String], leaveTarget: SyncBackendSelection) -> String {
        let base = leaveTarget == .icloud
            ? String(localized: "Your Apple devices go back to iCloud. Your DreamCAST TV Cloud account and its data stay, so you can rejoin later.")
            : String(localized: "This device stops syncing. Your DreamCAST TV Cloud account and its data stay, so you can rejoin later.")
        guard !otherDeviceNames.isEmpty else { return base }
        let names = otherDeviceNames.formatted(.list(type: .and))
        let devices = String(localized: "These devices keep using DreamCAST TV Cloud but stop syncing with this device: \(names)")
        return base + "\n\n" + devices
    }
}
