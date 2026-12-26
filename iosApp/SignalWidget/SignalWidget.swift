import WidgetKit
import SwiftUI

/// Widget iOS (F-WID-01) : lit l'instantané écrit par l'application dans l'App Group.
struct DeviceItem: Identifiable {
    let id: String
    let label: String
    let proximity: String
    var rssi: Int? = nil
    let seen: Date?
}

struct Entry: TimelineEntry {
    let date: Date
    let items: [DeviceItem]
}

struct Provider: TimelineProvider {
    func placeholder(in context: Context) -> Entry {
        Entry(date: .now, items: [DeviceItem(id: "1", label: "Clés", proximity: "CLOSE", seen: .now)])
    }
    func getSnapshot(in context: Context, completion: @escaping (Entry) -> Void) { completion(load()) }
    func getTimeline(in context: Context, completion: @escaping (Timeline<Entry>) -> Void) {
        completion(Timeline(entries: [load()], policy: .after(.now.addingTimeInterval(15 * 60))))
    }

    private func load() -> Entry {
        let d = UserDefaults(suiteName: "group.dev.assami.signaltrack")
        guard let data = d?.data(forKey: "snapshot"),
              let raw = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else { return Entry(date: .now, items: []) }
        let items = raw.compactMap { o -> DeviceItem? in
            guard let id = o["id"] as? String, let label = o["label"] as? String, let p = o["p"] as? String else { return nil }
            let seen = (o["seen"] as? NSNumber).map { Date(timeIntervalSince1970: $0.doubleValue / 1000) }
            return DeviceItem(id: id, label: label, proximity: p, rssi: (o["rssi"] as? NSNumber)?.intValue, seen: seen)
        }
        return Entry(date: .now, items: items)
    }
}

struct SignalWidgetView: View {
    let entry: Entry

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("SignalTrack").font(.caption.bold())
            if entry.items.isEmpty {
                Text(String(localized: "Aucun appareil suivi")).font(.caption).foregroundStyle(.secondary)
            }
            ForEach(entry.items.prefix(4)) { item in
                HStack(spacing: 6) {
                    Circle().fill(color(item.proximity)).frame(width: 8, height: 8)
                    Text(item.label).font(.caption).lineLimit(1)
                    Spacer()
                    Text(value(item)).font(.caption2).foregroundStyle(.secondary)
                }
                .widgetURL(URL(string: "signaltrack://device/\(item.id)"))
            }
        }
        .widgetBackground()
    }

    private func color(_ p: String) -> Color {
        switch p { case "VERY_CLOSE": .green; case "CLOSE": .blue; case "FAR": .orange; default: .gray }
    }

    /// Niveau, RSSI lissé et heure de la dernière valeur ; « ancien » au-delà de 10 min (F-WGT-02).
    private func value(_ i: DeviceItem) -> String {
        guard let s = i.seen, s.timeIntervalSince1970 > 0 else { return label(i) }
        var parts = [label(i)]
        if let r = i.rssi { parts.append("\(r) dBm") }
        parts.append(s.formatted(date: .omitted, time: .shortened))
        if entry.date.timeIntervalSince(s) > 600 { parts.append(String(localized: "ancien")) }
        return parts.joined(separator: " · ")
    }

    private func label(_ i: DeviceItem) -> String {
        switch i.proximity {
        case "VERY_CLOSE": return String(localized: "Tout près")
        case "CLOSE": return String(localized: "Proche")
        case "FAR": return String(localized: "Loin")
        default:
            guard let s = i.seen, s.timeIntervalSince1970 > 0 else { return "—" }
            return s.formatted(.relative(presentation: .named))
        }
    }
}

@main
struct SignalWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "SignalWidget", provider: Provider()) { SignalWidgetView(entry: $0) }
            .configurationDisplayName(String(localized: "Mes appareils"))
            .description(String(localized: "Proximité de vos appareils suivis"))
            .supportedFamilies(families)
    }

    /// L'écran verrouillé n'accepte les widgets qu'à partir d'iOS 16.
    private var families: [WidgetFamily] {
        if #available(iOS 16.0, *) { return [.systemSmall, .systemMedium, .accessoryRectangular] }
        return [.systemSmall, .systemMedium]
    }
}

private extension View {
    @ViewBuilder func widgetBackground() -> some View {
        if #available(iOS 17.0, *) {
            containerBackground(.fill.tertiary, for: .widget)
        } else {
            padding().background(Color(.secondarySystemBackground))
        }
    }
}
