import SwiftUI
import UIKit
import UserNotifications
import BackgroundTasks
import ComposeApp

/// Point d'entrée iOS : assemble les services Swift, démarre le graphe Kotlin et affiche Compose.
@main
struct SignalTrackApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var delegate

    var body: some Scene {
        WindowGroup {
            ComposeView()
                .ignoresSafeArea(.keyboard)
                .onOpenURL { url in AppServices.shared.handle(url: url) }
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(graph: AppServices.shared.graph, platform: AppServices.shared.ui)
    }
    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        _ = AppServices.shared
        UNUserNotificationCenter.current().delegate = self
        BackgroundScheduler.registerTasks()
        application.registerForRemoteNotifications()
        return true
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        let token = deviceToken.map { String(format: "%02x", $0) }.joined()
        IosBootstrap.shared.registerPushToken(token: token)
    }

    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: Error) {}

    /// Notification reçue au premier plan : affichée en bannière, puis confirmée au serveur.
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        AppServices.shared.acknowledge(notification.request.content)
        return [.banner, .sound, .list]
    }

    /// Toucher la notification ouvre la fiche de l'appareil concerné.
    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        let info = response.notification.request.content.userInfo
        if let id = info["tracked_device_id"] as? String ?? info["device_id"] as? String {
            await MainActor.run { AppServices.shared.ui.deepLinkDevice.setValue(id) }
        }
        AppServices.shared.acknowledge(response.notification.request.content)
    }
}
