import SwiftUI
import PhotosUI

/// Mehrere vorhandene Fotos auf einmal importieren und den Foto-Aufgaben zuordnen
struct ImportView: View {
    @EnvironmentObject var m: AppModel
    let done: () -> Void
    @State private var items: [PhotosPickerItem] = []
    @State private var entries: [Entry] = []
    @State private var progress: (Int, Int)?

    struct Entry: Identifiable { let id = UUID(); let data: Data; let thumb: UIImage; var target: String }

    var body: some View {
        let shots = m.shots
        List {
            Section {
                PhotosPicker(selection: $items, maxSelectionCount: 40, matching: .images) {
                    Label(entries.isEmpty ? "Fotos auswählen" : "Auswahl ändern", systemImage: "photo.on.rectangle.angled")
                }
                Text("Die Originale in deiner Mediathek bleiben unverändert. Kennzeichen, Plakette und Fremdfahrzeuge werden in der Kopie automatisch bearbeitet.")
                    .font(.footnote).foregroundStyle(.secondary)
            }
            if !entries.isEmpty {
                Section("Zuordnen") {
                    ForEach($entries) { $e in
                        HStack(spacing: 12) {
                            Image(uiImage: e.thumb).resizable().scaledToFill().frame(width: 72, height: 54)
                                .clipShape(RoundedRectangle(cornerRadius: 8))
                            Picker("Foto", selection: $e.target) {
                                Text("– nicht übernehmen –").tag("")
                                ForEach(shots) { s in
                                    Text((m.hasPhoto(s.id) ? "✓ " : "") + s.title).tag(s.id)
                                }
                            }.labelsHidden()
                        }
                    }
                }
                Section {
                    if let p = progress {
                        ProgressView("Bearbeite \(p.0) von \(p.1) …", value: Double(p.0), total: Double(max(p.1, 1)))
                    } else {
                        Button("\(entries.filter { !$0.target.isEmpty }.count) Fotos übernehmen") { run() }
                            .primary().disabled(entries.allSatisfy { $0.target.isEmpty })
                    }
                }
            }
        }
        .navigationTitle("Aus Fotos importieren")
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: items) { _, list in Task { await load(list) } }
    }

    private func load(_ list: [PhotosPickerItem]) async {
        var out: [Entry] = []
        var used = Set<String>()
        let open = m.shots.filter { !m.hasPhoto($0.id) && !m.isSkipped($0.id) }.map { $0.id }
        for it in list {
            guard let d = try? await it.loadTransferable(type: Data.self) else { continue }
            let tmp = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".img")
            try? d.write(to: tmp)
            let th = Imaging.load(tmp, maxPx: 240) ?? UIImage()
            try? FileManager.default.removeItem(at: tmp)
            let t = open.first { !used.contains($0) } ?? ""
            if !t.isEmpty { used.insert(t) }
            out.append(Entry(data: d, thumb: th, target: t))
        }
        entries = out
    }

    private func run() {
        let todo = entries.filter { !$0.target.isEmpty }
        progress = (0, todo.count)
        Task {
            for (i, e) in todo.enumerated() {
                await m.autoProcess(e.target, data: e.data)
                progress = (i + 1, todo.count)
            }
            progress = nil
            done()
        }
    }
}
