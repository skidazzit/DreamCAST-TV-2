#if os(tvOS)
import SwiftUI
import UIKit

/// A native keyboard entry point whose background is owned by the SwiftUI row.
struct TVTransparentTextField: UIViewRepresentable {
    let placeholder: String
    @Binding var text: String
    let isSecure: Bool
    let contentType: UITextContentType?
    let editingRequest: Int

    func makeUIView(context: Context) -> Field {
        let field = Field()
        field.borderStyle = .none
        field.background = nil
        field.disabledBackground = nil
        field.backgroundColor = .clear
        field.textColor = .white
        field.tintColor = .white
        field.font = .systemFont(ofSize: TVSettingsMetrics.rowFontSize)
        field.autocorrectionType = .no
        field.autocapitalizationType = .none
        field.delegate = context.coordinator
        field.addTarget(context.coordinator, action: #selector(Coordinator.changed(_:)), for: .editingChanged)
        field.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        return field
    }

    func updateUIView(_ field: Field, context: Context) {
        context.coordinator.parent = self
        if field.text != text { field.text = text }
        if field.isSecureTextEntry != isSecure { field.isSecureTextEntry = isSecure }
        field.textContentType = contentType
        field.attributedPlaceholder = NSAttributedString(
            string: placeholder,
            attributes: [.foregroundColor: UIColor.white.withAlphaComponent(0.65)]
        )
        field.accessibilityLabel = placeholder
        if context.coordinator.handledRequest != editingRequest {
            context.coordinator.handledRequest = editingRequest
            // Defer until SwiftUI has mounted the native control in its window.
            DispatchQueue.main.async { [weak field] in
                field?.becomeFirstResponder()
            }
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator(parent: self) }

    final class Field: UITextField {
        // Only the themed SwiftUI button participates in remote navigation.
        override var canBecomeFocused: Bool { false }
    }

    final class Coordinator: NSObject, UITextFieldDelegate {
        var parent: TVTransparentTextField
        var handledRequest = 0

        init(parent: TVTransparentTextField) { self.parent = parent }

        @objc func changed(_ field: UITextField) {
            parent.text = field.text ?? ""
        }

        func textFieldDidEndEditing(_ textField: UITextField) {
            parent.text = textField.text ?? ""
        }

        func textFieldShouldReturn(_ textField: UITextField) -> Bool {
            textField.resignFirstResponder()
            return true
        }
    }
}
#endif
