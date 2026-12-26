import Foundation
import UIKit
import Network
import NetworkExtension
import UserNotifications
import WidgetKit
import ComposeApp

/// Wi-Fi iOS : seulement le SSID / BSSID du réseau connecté (NEHotspotNetwork). Aucune API publique
/// ne donne le RSSI Wi-Fi ni la liste des réseaux voisins : ces champs restent vides.
final class WifiService: NSObject, WifiProvider {
    var scanThrottled: Bool { false }
    var capabilities: PlatformCapabilities { PlatformCapabilities.companion.IOS }

    func connected(completionHandler: @escaping (WifiNetwork?, Error?) -> Void) {
        NEHotspotNetwork.fetchCurrent { network in
            guard let n = network else { return completionHandler(nil, nil) }
            completionHandler(WifiNetwork(ssid: n.ssid, bssid: n.bssid, rssi: nil, frequencyMhz: nil, linkSpeedMbps: nil, security: nil, channelWidthMhz: nil), nil)
        }
    }

    func scan(completionHandler: @escaping ([WifiNetwork]?, Error?) -> Void) { completionHandler([], nil) }
}

final class NetworkService: NSObject, NetworkStatus {
    static let shared = NetworkService()
    private let monitor = NWPathMonitor()
    private var path: Network.NWPath?

    private override init() {
        super.init()
        monitor.pathUpdateHandler = { [weak self] p in self?.path = p }
        monitor.start(queue: DispatchQueue(label: "network"))
    }

    func isOnline() -> Bool { path?.status == .satisfied }

    func type() -> NetworkType {
        guard let p = path, p.status == .satisfied else { return .other }
        if p.usesInterfaceType(.wifi) { return .wifi }
        if p.usesInterfaceType(.cellular) { return .cellular }
        return .other
    }
}

final class LocalNotifier: NSObject, Notifier {
    private var authorized = false

    override init() {
        super.init()
        UNUserNotificationCenter.current().getNotificationSettings { [weak self] s in self?.authorized = s.authorizationStatus == .authorized }
    }

    func canNotify() -> Bool { authorized }

    func show(notification: AlertNotification) {
        let content = UNMutableNotificationContent()
        content.title = notification.title
        content.body = notification.body
        content.sound = .default
        content.interruptionLevel = notification.kind == .lost || notification.kind == .unknownDevice ? .timeSensitive : .active
        var info: [String: String] = [:]
        if let id = notification.deviceId { info["device_id"] = id }
        if let key = notification.actionKey {
            info["action_key"] = key
            content.categoryIdentifier = notification.kind == .unknownDevice ? "TRACKER" : "ALERT"
        }
        content.userInfo = info
        let request = UNNotificationRequest(identifier: notification.deviceId ?? notification.kind.name, content: content, trigger: nil)
        UNUserNotificationCenter.current().add(request)
    }
}

final class DeviceInfoService: NSObject, DeviceInfo {
    override init() {
        super.init()
        DispatchQueue.main.async { UIDevice.current.isBatteryMonitoringEnabled = true }
    }
    var platform: Platform { .ios }
    var language: String { String((Locale.preferredLanguages.first ?? "fr").prefix(2)) }
    var appVersion: String { Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0.0" }
    var defaultDeviceName: String { UIDevice.current.model }

    // Kotlin n'exporte pas les corps par défaut vers Swift. Adresse inconnue : le mode « Réseau local » reste masqué.
    func localIp() -> String? { nil }

    func batteryPercent() -> KotlinInt? {
        let level = UIDevice.current.batteryLevel
        return level < 0 ? nil : KotlinInt(int: Int32(level * 100))
    }

    func isCharging() -> KotlinBoolean? {
        switch UIDevice.current.batteryState {
        case .charging, .full: return KotlinBoolean(bool: true)
        case .unplugged: return KotlinBoolean(bool: false)
        default: return nil
        }
    }
}

final class ShareService: NSObject, FileSharer {
    func share(fileName: String, mimeType: String, bytes: KotlinByteArray, completionHandler: @escaping (Error?) -> Void) {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(fileName)
        try? bytes.toData().write(to: url, options: .completeFileProtection)
        DispatchQueue.main.async {
            let vc = UIActivityViewController(activityItems: [url], applicationActivities: nil)
            UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first?
                .rootViewController?.present(vc, animated: true)
            completionHandler(nil)
        }
    }
}

final class PdfService: NSObject, PdfRenderer {
    func render(title: String, lines: [String], chart: [KotlinDouble], unit: String, completionHandler: @escaping (KotlinByteArray?, Error?) -> Void) {
        let page = CGRect(x: 0, y: 0, width: 595, height: 842)
        let data = UIGraphicsPDFRenderer(bounds: page).pdfData { ctx in
            ctx.beginPage()
            (title as NSString).draw(at: CGPoint(x: 48, y: 48), withAttributes: [.font: UIFont.boldSystemFont(ofSize: 18)])
            var y: CGFloat = 84
            for l in lines {
                (l as NSString).draw(at: CGPoint(x: 48, y: y), withAttributes: [.font: UIFont.systemFont(ofSize: 11)])
                y += 18
            }
            let values = chart.map { $0.doubleValue }
            guard values.count >= 2 else { return }
            let rect = CGRect(x: 48, y: y + 24, width: 499, height: 220)
            UIColor.lightGray.setStroke(); UIBezierPath(rect: rect).stroke()
            let dbm = unit == "dBm"
            let lo = dbm ? min(values.min()!, -100) : 0, hi = max(values.max()!, dbm ? -30 : 100)
            let path = UIBezierPath()
            for (i, v) in values.enumerated() {
                let p = CGPoint(x: rect.minX + CGFloat(i) * rect.width / CGFloat(values.count - 1),
                                y: rect.maxY - CGFloat((v - lo) / (hi - lo)) * rect.height)
                i == 0 ? path.move(to: p) : path.addLine(to: p)
            }
            UIColor.systemBlue.setStroke(); path.lineWidth = 1.5; path.stroke()
        }
        completionHandler(data.toKotlinByteArray(), nil)
    }
}

/// Instantané partagé avec le widget par l'App Group, puis rechargement des chronologies WidgetKit.
final class WidgetService: NSObject, WidgetBridge {
    private var last = Date.distantPast

    func publish(snapshot: WidgetSnapshot) {
        let items = snapshot.items.map { i -> [String: Any] in
            ["id": i.deviceId, "label": i.label, "p": i.proximity, "rssi": i.rssi.map { NSNumber(value: $0.intValue) } ?? NSNull(), "seen": i.lastSeenMs?.int64Value ?? 0]
        }
        let defaults = UserDefaults(suiteName: "group.dev.assami.signaltrack")
        defaults?.set(try? JSONSerialization.data(withJSONObject: items), forKey: "snapshot")
        defaults?.set(Date().timeIntervalSince1970, forKey: "updated")
        // F-WGT-03 : appui long sur l'icône, un raccourci par appareil suivi vers son radar.
        let shortcuts = snapshot.items.prefix(4).map { i in
            UIApplicationShortcutItem(type: "radar", localizedTitle: i.label, localizedSubtitle: nil,
                                      icon: UIApplicationShortcutIcon(systemImageName: "dot.radiowaves.left.and.right"),
                                      userInfo: ["id": i.deviceId as NSString])
        }
        DispatchQueue.main.async { UIApplication.shared.shortcutItems = Array(shortcuts) }
        if Date().timeIntervalSince(last) > 30 {
            last = Date()
            WidgetCenter.shared.reloadAllTimelines()
        }
    }
}

extension KotlinByteArray {
    func toData() -> Data {
        var bytes = [UInt8](repeating: 0, count: Int(size))
        for i in 0..<Int(size) { bytes[i] = UInt8(bitPattern: get(index: Int32(i))) }
        return Data(bytes)
    }
}

extension Data {
    func toKotlinByteArray() -> KotlinByteArray {
        let array = KotlinByteArray(size: Int32(count))
        for (i, b) in enumerated() { array.set(index: Int32(i), value: Int8(bitPattern: b)) }
        return array
    }
}
