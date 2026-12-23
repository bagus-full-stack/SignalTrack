import Foundation
import UIKit
import UserNotifications
import CoreBluetooth
import CoreLocation
import ComposeApp

/// Services Swift transmis au graphe Kotlin (Keychain, Wi-Fi, réseau, notifications, widgets…).
final class AppServices: NSObject {
    static let shared = AppServices()

    let secure = KeychainStore()
    let permissions = PermissionCenter()
    private(set) var graph: AppGraph!
    private(set) var ui: IosPlatformUi!
    private let signIn = SignInCoordinator()

    private override init() {
        super.init()
        let info = Bundle.main.infoDictionary ?? [:]
        let url = (info["SupabaseURL"] as? String) ?? ""
        let key = (info["SupabaseAnonKey"] as? String) ?? ""
        let web = (info["WebBaseURL"] as? String) ?? "https://signaltrack.example.invalid"
        ui = IosPlatformUi(
            onRequest: { [weak self] kind in self?.permissions.request(kind) },
            onSignIn: { [weak self] provider in self?.signIn.start(provider: provider) },
            webBaseUrl: web
        )
        graph = IosBootstrap.shared.start(
            backendUrl: url,
            anonKey: key,
            secure: secure,
            databaseHexKey: secure.databaseKey(),
            wifi: WifiService(),
            network: NetworkService.shared,
            notifier: LocalNotifier(),
            info: DeviceInfoService(),
            sharer: ShareService(),
            pdf: PdfService(),
            widgets: WidgetService(),
            scheduler: BackgroundScheduler()
        )
        permissions.onChange = { [weak self] p in
            self?.ui.setPermissions(bluetooth: p.bluetooth, notifications: p.notifications, wifiDetails: p.wifi, bluetoothAsked: p.bluetoothAsked)
        }
        permissions.refresh()
        startSentinelWatch()
    }

    /// Toutes les 30 s : conditions de la sentinelle iPhone et jeton partagé avec l'extension de notification.
    private func startSentinelWatch() {
        Timer.scheduledTimer(withTimeInterval: 30, repeats: true) { [weak self] _ in
            guard let self else { return }
            let app = UIApplication.shared
            let device = UIDevice.current
            let charging = device.batteryState == .charging || device.batteryState == .full
            let sentinel = self.graph.sentinel
            if sentinel?.isSentinel == true {
                app.isIdleTimerDisabled = true
                sentinel?.updateIosConditions(conditions: IosSentinelConditions(
                    appInForeground: app.applicationState == .active,
                    charging: charging,
                    screenKeptOn: app.isIdleTimerDisabled,
                    bluetoothOn: CBCentralManager.authorization == .allowedAlways
                ))
            } else {
                sentinel?.updateIosConditions(conditions: nil)
            }
            SharedToken.store(IosBootstrap.shared.currentAccessToken())
        }
    }

    func handle(url: URL) {
        // Widget : signaltrack://device/<id> ouvre la fiche de l'appareil.
        if url.host == "device", let id = url.pathComponents.last, id != "/" {
            ui.deepLinkDevice.setValue(id)
            return
        }
        // Retour OAuth (signaltrack://auth) : supabase-kt lit la session dans l'URL.
        IosBootstrap.shared.handleDeepLink(url: url.absoluteString)
    }

    func acknowledge(_ content: UNNotificationContent) {
        var data: [String: String] = [:]
        for (k, v) in content.userInfo { if let k = k as? String, let v = v as? String { data[k] = v } }
        IosBootstrap.shared.onPush(data: data, title: content.title, body: content.body, showLocally: false) { _ in }
    }
}
