import Foundation
import CoreBluetooth
import CoreLocation
import UserNotifications

struct PermissionSnapshot {
    var bluetooth = false
    var bluetoothAsked = false
    var notifications = false
    var wifi = false
}

/// Autorisations iOS : chaque demande système n'a lieu qu'une fois, ensuite on renvoie vers Réglages.
final class PermissionCenter: NSObject, CBCentralManagerDelegate, CLLocationManagerDelegate {
    var onChange: ((PermissionSnapshot) -> Void)?
    private var snapshot = PermissionSnapshot() { didSet { onChange?(snapshot) } }
    private var central: CBCentralManager?
    private let location = CLLocationManager()

    override init() {
        super.init()
        location.delegate = self
    }

    func refresh() {
        let bt = CBCentralManager.authorization
        var s = snapshot
        s.bluetooth = bt == .allowedAlways
        s.bluetoothAsked = bt != .notDetermined
        let loc = location.authorizationStatus
        s.wifi = loc == .authorizedWhenInUse || loc == .authorizedAlways
        snapshot = s
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            DispatchQueue.main.async { self.snapshot.notifications = settings.authorizationStatus == .authorized }
        }
    }

    func request(_ kind: String) {
        switch kind {
        case "bluetooth":
            // Créer le gestionnaire déclenche la demande système.
            central = CBCentralManager(delegate: self, queue: nil, options: [CBCentralManagerOptionShowPowerAlertKey: true])
        case "notifications":
            UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge, .timeSensitive]) { _, _ in
                DispatchQueue.main.async { self.refresh() }
            }
        case "wifi_details":
            location.requestWhenInUseAuthorization()
        default:
            break
        }
    }

    func centralManagerDidUpdateState(_ central: CBCentralManager) { refresh() }
    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) { refresh() }
}
