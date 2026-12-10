#if os(tvOS)
import SwiftUI
import UIKit

/// Opens the active mini player after 60 seconds without consuming remote input.
/// Mounted at the app root so the countdown follows playback across all tabs.
struct TVGuideIdleFullscreen: UIViewRepresentable {
    let openFullScreen: () -> Void

    func makeUIView(context: Context) -> Probe { Probe() }

    func updateUIView(_ view: Probe, context: Context) {
        view.openFullScreen = openFullScreen
    }

    static func dismantleUIView(_ view: Probe, coordinator: ()) {
        view.detach()
    }

    final class Probe: UIView {
        var openFullScreen: (() -> Void)?
        private var idleTask: Task<Void, Never>?
        private lazy var observer: ActivityObserver = {
            let observer = ActivityObserver()
            observer.allowedPressTypes = [
                UIPress.PressType.select, .menu, .playPause,
                .upArrow, .downArrow, .leftArrow, .rightArrow
            ].map { NSNumber(value: $0.rawValue) }
            observer.cancelsTouchesInView = false
            observer.delaysTouchesBegan = false
            observer.delaysTouchesEnded = false
            observer.activity = { [weak self] in self?.restartTimer() }
            return observer
        }()

        override func didMoveToWindow() {
            super.didMoveToWindow()
            detach()
            guard let window else { return }
            window.addGestureRecognizer(observer)
            restartTimer()
        }

        func detach() {
            idleTask?.cancel()
            idleTask = nil
            observer.view?.removeGestureRecognizer(observer)
        }

        private func restartTimer() {
            idleTask?.cancel()
            idleTask = Task { @MainActor [weak self] in
                do {
                    try await Task.sleep(for: .seconds(60))
                } catch {
                    return
                }
                guard !Task.isCancelled, let self, let window = self.window,
                      window.isKeyWindow else { return }
                // A sheet or system keyboard must retain ownership of the screen.
                guard window.rootViewController?.presentedViewController == nil else {
                    self.restartTimer()
                    return
                }
                self.openFullScreen?()
            }
        }
    }

    final class ActivityObserver: UIGestureRecognizer {
        var activity: (() -> Void)?

        override func pressesBegan(_ presses: Set<UIPress>, with event: UIPressesEvent) {
            activity?()
            state = .failed
        }

        override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
            activity?()
            state = .failed
        }

        override func canPrevent(_ preventedGestureRecognizer: UIGestureRecognizer) -> Bool { false }
        override func canBePrevented(by preventingGestureRecognizer: UIGestureRecognizer) -> Bool { false }
    }
}
#endif
