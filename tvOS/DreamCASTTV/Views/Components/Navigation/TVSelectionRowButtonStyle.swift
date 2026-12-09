#if os(tvOS)
import SwiftUI

    /// Mirrors the in-player channel browser's rows so the two read as one idiom.
    struct TVSelectionRowButtonStyle: ButtonStyle {
        var isSelected: Bool = false

        func makeBody(configuration: Configuration) -> some View {
            StyleBody(configuration: configuration, isSelected: isSelected)
        }

        struct StyleBody: View {
            let configuration: ButtonStyleConfiguration
            let isSelected: Bool
            @Environment(\.isFocused) private var isFocused
            @Environment(\.isEnabled) private var isEnabled

            var body: some View {
                configuration.label
                    .font(.system(size: 24, weight: .semibold))
                    .foregroundStyle(.white)
                    .opacity(isEnabled ? 1 : 0.45)
                    .padding(.horizontal, 18)
                    .padding(.vertical, 12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(fill, in: .rect(cornerRadius: 14))
                    .overlay {
                        RoundedRectangle(cornerRadius: 14)
                            .strokeBorder(isFocused ? TVNeonTheme.iceBlue : .clear,
                                          lineWidth: isFocused ? 2 : 0)
                    }
                    .focusEffectDisabled()
                    .animation(.easeOut(duration: 0.16), value: isFocused)
            }

            private var fill: AnyShapeStyle {
                if isFocused { return AnyShapeStyle(TVNeonTheme.selection) }
                if isSelected { return AnyShapeStyle(TVNeonTheme.electricBlue.opacity(0.28)) }
                return AnyShapeStyle(.clear)
            }
        }
    }

#endif
