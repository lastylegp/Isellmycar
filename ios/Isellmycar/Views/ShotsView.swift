import SwiftUI
import PhotosUI

struct CamTarget: Identifiable { let id: String }

struct ShotsView: View {
    @EnvironmentObject var m: AppModel
    let go: (Route) -> Void
    @State private var cam: CamTarget?
    @State private var pickFor: String?
    @State private var pickItem: PhotosPickerItem?
    @State private var showPicker = false
    @State private var busy: String?
    @State private var tipsOpen = false

    var body: some View {
        let shots = m.shots
        let (done, total) = m.requiredDone()
        List {
            Section {
                VStack(alignment: .leading, spacing: 8) {
                    HStack {
                        Text("\(done) / \(total) Pflichtfotos").font(.headline)
                        Spacer()
                        if let n = m.nextMissing() {
                            Button("Nächstes") { cam = CamTarget(id: n.id) }.primary()
                        }
                    }
                    ProgressView(value: total > 0 ? Double(done) / Double(total) : 0).tint(Brand.teal)
                    DisclosureGroup("Tipps für gute Fotos", isExpanded: $tipsOpen) {
                        ForEach(ShotCatalog.generalTips, id: \.self) { Text("• " + $0).font(.footnote).padding(.vertical, 2) }
                    }.font(.subheadline)
                }
            }
            ForEach(Category.allCases, id: \.self) { c in
                let list = shots.filter { $0.cat == c }
                if !list.isEmpty {
                    Section(c.rawValue) { ForEach(list) { row($0) } }
                }
            }
        }
        .navigationTitle("Foto-Assistent")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { Button { go(.importBatch) } label: { Image(systemName: "photo.stack") } } }
        .fullScreenCover(item: $cam) { t in CameraView(shotId: t.id).environmentObject(m) }
        .photosPicker(isPresented: $showPicker, selection: $pickItem, matching: .images)
        .onChange(of: pickItem) { _, item in
            guard let item, let id = pickFor else { return }
            busy = id
            Task {
                if let d = try? await item.loadTransferable(type: Data.self) { await m.autoProcess(id, data: d) }
                busy = nil; pickItem = nil; pickFor = nil
            }
        }
    }

    @ViewBuilder private func row(_ s: Shot) -> some View {
        let has = m.hasPhoto(s.id), skip = m.isSkipped(s.id)
        Menu {
            Button { cam = CamTarget(id: s.id) } label: { Label(has ? "Neu aufnehmen" : "Aufnehmen", systemImage: "camera") }
            Button { pickFor = s.id; showPicker = true } label: { Label("Aus Fotos wählen", systemImage: "photo") }
            if has {
                Button { go(.edit(s.id)) } label: { Label("Unkenntlich machen / bearbeiten", systemImage: "eye.slash") }
                Button(role: .destructive) { m.deletePhoto(s.id) } label: { Label("Foto entfernen", systemImage: "trash") }
            }
            if s.required && !has {
                Button { m.setSkipped(s.id, !skip) } label: {
                    Label(skip ? "Doch aufnehmen" : "Überspringen (habe ich nicht)", systemImage: skip ? "arrow.uturn.backward" : "forward")
                }
            }
        } label: {
            HStack(spacing: 12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 10).fill(Color(.tertiarySystemFill))
                    if busy == s.id { ProgressView() }
                    else if has, let t = m.thumb(s.id, 200) {
                        Image(uiImage: t).resizable().scaledToFill()
                    } else {
                        Image(systemName: skip ? "forward.fill" : "camera").foregroundStyle(.secondary)
                    }
                }
                .frame(width: 64, height: 48).clipShape(RoundedRectangle(cornerRadius: 10))
                VStack(alignment: .leading, spacing: 3) {
                    Text(s.title).font(.subheadline.weight(.semibold)).foregroundStyle(.primary)
                    if has, let w = m.warnings[s.id]?.first {
                        Text(w).font(.caption).foregroundStyle(.orange)
                    } else {
                        Text(skip ? "Übersprungen" : s.tip).font(.caption).foregroundStyle(.secondary).lineLimit(2)
                    }
                }
                Spacer()
                if has { Image(systemName: "checkmark.circle.fill").foregroundStyle(Brand.teal) }
                else if !s.required { Text("optional").font(.caption2).foregroundStyle(.secondary) }
            }
        }
    }
}
