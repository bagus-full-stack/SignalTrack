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
        let french = Locale.preferredLanguages.first?.hasPrefix("fr") ?? true
        func action(_ id: String, _ fr: String, _ en: String, _ options: UNNotificationActionOptions = []) -> UNNotificationAction {
            UNNotificationAction(identifier: id, title: french ? fr : en, options: options)
        }
        UNUserNotificationCenter.current().setNotificationCategories([
            UNNotificationCategory(identifier: "TRACKER", actions: [
                action("KNOWN", "C'est à moi", "It's mine"),
                action("IGNORE", "Ignorer", "Ignore"),
                action("DETAILS", "Détails", "Details", .foreground),
            ], intentIdentifiers: []),
            UNNotificationCategory(identifier: "ALERT", actions: [action("SEEN", "Vu", "Seen")], intentIdentifiers: []),
        ])
        BackgroundScheduler.registerTasks()
        application.registerForRemoteNotifications()
        return true
    }

    func application(_ application: UIApplication, configurationForConnecting session: UISceneSession,
                     options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        if let item = options.shortcutItem { SceneDelegate.open(item) }
        let configuration = UISceneConfiguration(name: nil, sessionRole: session.role)
        configuration.delegateClass = SceneDelegate.self
        return configuration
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
        let actionId = response.actionIdentifier
        if ["KNOWN", "IGNORE", "SEEN"].contains(actionId),
           let key = info["action_key"] as? String ?? info["notification_id"] as? String {
            await withCheckedContinuation { (done: CheckedContinuation<Void, Never>) in
                Task { @MainActor in IosBootstrap.shared.onNotificationAction(action: actionId, key: key) { _ in done.resume() } }
            }
            return
        }
        if let id = info["tracked_device_id"] as? String ?? info["device_id"] as? String {
            await MainActor.run { AppServices.shared.ui.deepLinkDevice.setValue(id) }
        }
        AppServices.shared.acknowledge(response.notification.request.content)
    }
}

/// Raccourcis de l'écran d'accueil (F-WGT-03).
final class SceneDelegate: NSObject, UIWindowSceneDelegate {
    func windowScene(_ windowScene: UIWindowScene, performActionFor shortcutItem: UIApplicationShortcutItem) async -> Bool {
        SceneDelegate.open(shortcutItem)
        return true
    }

    static func open(_ item: UIApplicationShortcutItem) {
        guard let id = item.userInfo?["id"] as? String else { return }
        DispatchQueue.main.async { AppServices.shared.ui.deepLinkDevice.setValue("radar:\(id)") }
    }
}
