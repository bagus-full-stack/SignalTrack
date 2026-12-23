import Foundation
import BackgroundTasks
import ComposeApp

/// BGTaskScheduler : iOS décide du moment réel d'exécution (souvent plus espacé que demandé).
final class BackgroundScheduler: NSObject, ComposeApp.BackgroundScheduler {
    static let refreshId = "dev.assami.signaltrack.refresh"
    static let lineId = "dev.assami.signaltrack.line"
    private static var lineInterval: TimeInterval = 15 * 60

    static func registerTasks() {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: refreshId, using: nil) { task in
            handle(task: task) { schedule(refreshId, after: 30 * 60) }
        }
        BGTaskScheduler.shared.register(forTaskWithIdentifier: lineId, using: nil) { task in
            handle(task: task) { schedule(lineId, after: lineInterval) }
        }
    }

    private static func handle(task: BGTask, reschedule: @escaping () -> Void) {
        reschedule()
        task.expirationHandler = { task.setTaskCompleted(success: false) }
        IosBootstrap.shared.runBackgroundRefresh { ok in task.setTaskCompleted(success: ok.boolValue) }
    }

    private static func schedule(_ id: String, after: TimeInterval) {
        let request = BGAppRefreshTaskRequest(identifier: id)
        request.earliestBeginDate = Date(timeIntervalSinceNow: after)
        try? BGTaskScheduler.shared.submit(request)
    }

    func schedulePeriodicSync() { Self.schedule(Self.refreshId, after: 30 * 60) }

    func scheduleLineMonitor(intervalMinutes: Int32) {
        Self.lineInterval = TimeInterval(max(15, Int(intervalMinutes)) * 60)
        Self.schedule(Self.lineId, after: Self.lineInterval)
    }

    func cancelLineMonitor() { BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: Self.lineId) }

    /// iOS n'a pas de service de premier plan : une sentinelle iPhone reste ouverte, branchée, écran allumé.
    func startBackgroundTracking() {}
    func stopBackgroundTracking() {}
}
