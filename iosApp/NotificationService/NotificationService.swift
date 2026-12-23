import UserNotifications

/// Extension de service de notification : confirme la réception au serveur (F-SEN-11)
/// pour annuler le repli par e-mail, même application fermée. Seule l'heure de l'événement est ajoutée au texte.
final class NotificationService: UNNotificationServiceExtension {
    override func didReceive(_ request: UNNotificationRequest, withContentHandler contentHandler: @escaping (UNNotificationContent) -> Void) {
        let content = Self.withEventTime(request.content)
        guard let id = content.userInfo["notification_id"] as? String,
              let base = Bundle.main.object(forInfoDictionaryKey: "SupabaseURL") as? String,
              let key = Bundle.main.object(forInfoDictionaryKey: "SupabaseAnonKey") as? String,
              let token = SharedToken.read(),
              let url = URL(string: "\(base)/functions/v1/ack-notification") else {
            return contentHandler(content)
        }
        var req = URLRequest(url: url, timeoutInterval: 10)
        req.httpMethod = "POST"
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.setValue(key, forHTTPHeaderField: "apikey")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try? JSONSerialization.data(withJSONObject: ["notification_id": id])
        URLSession.shared.dataTask(with: req) { _, _, _ in contentHandler(content) }.resume()
    }

    override func serviceExtensionTimeWillExpire() {}

    /// F-SEN-03 : l'heure de l'événement, dans le fuseau du téléphone (le serveur ne le connaît pas).
    private static func withEventTime(_ content: UNNotificationContent) -> UNNotificationContent {
        guard let iso = content.userInfo["occurred_at"] as? String,
              let copy = content.mutableCopy() as? UNMutableNotificationContent else { return content }
        let parser = ISO8601DateFormatter()
        parser.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        guard let date = parser.date(from: iso) ?? ISO8601DateFormatter().date(from: iso) else { return content }
        copy.body += " · " + date.formatted(date: .omitted, time: .shortened)
        return copy
    }
}
