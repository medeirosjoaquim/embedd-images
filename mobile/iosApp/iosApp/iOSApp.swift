import BackgroundTasks
import Shared
import SwiftUI

@main
struct iOSApp: App {
    @Environment(\.scenePhase) private var scenePhase

    init() {
        IosApp.shared.setup(bridge: SwiftBridge.shared)
        BGTaskScheduler.shared.register(forTaskWithIdentifier: SwiftBridge.bgTaskId, using: nil) { task in
            task.expirationHandler = { DispatchQueue.main.async { IosApp.shared.stopIndexing() } }
            DispatchQueue.main.async {
                IosApp.shared.startIndexing { task.setTaskCompleted(success: true) }
            }
        }
    }

    var body: some Scene {
        WindowGroup {
            ComposeView().ignoresSafeArea()
        }
        .onChange(of: scenePhase) { _, phase in
            switch phase {
            case .background:
                if IosApp.shared.remaining() > 0 { SwiftBridge.shared.scheduleBackgroundIndexing() }
            case .active:
                IosApp.shared.refresh()
            default:
                break
            }
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController { IosPlatformKt.MainViewController() }
    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
