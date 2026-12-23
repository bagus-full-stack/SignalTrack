import Foundation
import Security
import ComposeApp

/// Valeurs secrètes dans la Keychain (accessibles après le premier déverrouillage, pour les tâches de fond).
final class KeychainStore: NSObject, SecureStore {
    private let service = "dev.assami.signaltrack"

    func get(key: String) -> String? {
        var query = base(key)
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess, let data = item as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    func put(key: String, value: String) {
        let data = Data(value.utf8)
        let status = SecItemUpdate(base(key) as CFDictionary, [kSecValueData as String: data] as CFDictionary)
        if status == errSecItemNotFound {
            var add = base(key)
            add[kSecValueData as String] = data
            add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            SecItemAdd(add as CFDictionary, nil)
        }
    }

    func remove(key: String) { SecItemDelete(base(key) as CFDictionary) }

    /// Phrase secrète SQLCipher : 32 octets aléatoires en hexadécimal, créée une fois.
    func databaseKey() -> String {
        if let k = get(key: "db_key") { return k }
        var bytes = [UInt8](repeating: 0, count: 32)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        let hex = bytes.map { String(format: "%02x", $0) }.joined()
        put(key: "db_key", value: hex)
        return hex
    }

    private func base(_ key: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: key]
    }
}
