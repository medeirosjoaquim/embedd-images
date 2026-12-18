import BackgroundTasks
import SwiftUI

@main
struct ImgSimApp: App {
    @StateObject private var model = AppModel.shared
    @Environment(\.scenePhase) private var scenePhase

    init() {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: AppModel.bgTaskId, using: nil) { task in
            Task { @MainActor in AppModel.shared.handleBackgroundTask(task) }
        }
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(model)
                .task { await model.refreshLibrary() }
        }
        .onChange(of: scenePhase) { _, phase in
            switch phase {
            case .background:
                model.scheduleBackgroundIndexing()
            case .active:
                if !model.isIndexing { Task { await model.refreshLibrary() } }
            default:
                break
            }
        }
    }
}
