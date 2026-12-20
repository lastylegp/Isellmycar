import SwiftUI
import PhotosUI

/// Systemkamera als einfacher Bildaufnehmer (für den Fahrzeugschein)
struct SystemCamera: UIViewControllerRepresentable {
    let onImage: (UIImage) -> Void
    @Environment(\.dismiss) private var dismiss
    func makeCoordinator() -> C { C(self) }
    func makeUIViewController(context: Context) -> UIImagePickerController {
        let p = UIImagePickerController()
        p.sourceType = UIImagePickerController.isSourceTypeAvailable(.camera) ? .camera : .photoLibrary
        p.delegate = context.coordinator
        return p
    }
    func updateUIViewController(_ vc: UIImagePickerController, context: Context) {}
    final class C: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        let p: SystemCamera
        init(_ p: SystemCamera) { self.p = p }
        func imagePickerController(_ picker: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
            if let i = info[.originalImage] as? UIImage { p.onImage(i) }
            p.dismiss()
        }
        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) { p.dismiss() }
    }
}

extension UIImage {
    /// Orientierung fest einrechnen (Vision/Pixelzugriff arbeiten dann auf "up")
    func normalized(maxSide: CGFloat = 2400) -> UIImage {
        let s = min(1, maxSide / max(size.width, size.height))
        let target = CGSize(width: size.width * s, height: size.height * s)
        let f = UIGraphicsImageRendererFormat.default(); f.scale = 1
        return UIGraphicsImageRenderer(size: target, format: f).image { _ in draw(in: CGRect(origin: .zero, size: target)) }
    }
}

struct VehicleView: View {
    @EnvironmentObject var m: AppModel
    @State private var v = Vehicle()
    @State private var loaded = false
    @State private var newDefect = ""
    @State private var showCam = false
    @State private var pick: PhotosPickerItem?
    @State private var reading = false
    @State private var readMsg: String?

    private func intField(_ title: String, _ value: Binding<Int>) -> some View {
        TextField(title, text: Binding(
            get: { value.wrappedValue > 0 ? "\(value.wrappedValue)" : "" },
            set: { value.wrappedValue = Int($0.digitsOnly.prefix(7)) ?? 0 }))
            .keyboardType(.numberPad)
    }

    var body: some View {
        Form {
            Section {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Aus dem Fahrzeugschein übernehmen").font(.headline)
                    Text("Foto der Zulassungsbescheinigung Teil I – erkannt werden nur Marke, Modell, EZ, Leistung und Kraftstoff. Halter, Adresse und FIN werden ignoriert, das Foto wird nicht gespeichert.")
                        .font(.footnote).foregroundStyle(.secondary)
                    HStack {
                        Button { showCam = true } label: { Label("Fotografieren", systemImage: "camera") }.primary()
                        PhotosPicker(selection: $pick, matching: .images) { Label("Aus Fotos", systemImage: "photo") }.tonal()
                    }.padding(.top, 4)
                    if reading { ProgressView("Lese Fahrzeugschein …") }
                    if let readMsg { Text(readMsg).font(.footnote).foregroundStyle(Brand.teal) }
                }.padding(.vertical, 4)
            }
            Section("Fahrzeug") {
                TextField("Marke (z. B. BMW)", text: $v.make)
                TextField("Modell (z. B. 320d)", text: $v.model)
                TextField("Variante (z. B. Touring M Sport)", text: $v.variant)
                HStack {
                    intField("EZ Monat", $v.regMonth)
                    Divider()
                    intField("EZ Jahr", $v.regYear)
                }
                intField("Kilometerstand", $v.mileageKm)
                intField("Leistung kW", $v.powerKw)
                if v.powerKw > 0 { Text("= \(v.ps) PS").font(.footnote).foregroundStyle(.secondary) }
                Picker("Kraftstoff", selection: $v.fuel) { ForEach(Fuel.allCases) { Text($0.label).tag($0) } }
                Picker("Getriebe", selection: $v.gear) { ForEach(Gear.allCases) { Text($0.label).tag($0) } }
            }
            Section("Zustand") {
                Picker("Zustand", selection: $v.condition) { ForEach(Condition.allCases) { Text($0.label).tag($0) } }
                Text(v.condition.hint).font(.footnote).foregroundStyle(.secondary)
                Stepper("HU noch \(v.huMonths) Monate", value: $v.huMonths, in: 0...36)
                Stepper(v.owners > 0 ? "\(v.owners). Hand" : "Vorbesitzer: keine Angabe", value: $v.owners, in: 0...9)
            }
            Section {
                FlowLayout {
                    ForEach(FEATURES, id: \.self) { f in
                        Chip(text: f, on: v.features.contains(f)) {
                            if v.features.contains(f) { v.features.remove(f) } else { v.features.insert(f) }
                        }
                    }
                }.padding(.vertical, 4)
            } header: { Text("Ausstattung") } footer: { Text("Fließt in den Preis ein – der Aufpreis wird aus den Vergleichsangeboten gelernt.") }
            Section {
                ForEach(Array(v.defects.enumerated()), id: \.offset) { i, d in
                    HStack {
                        Text(d)
                        Spacer()
                        Button { v.defects.remove(at: i) } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary) }
                            .buttonStyle(.plain)
                    }
                }
                HStack {
                    TextField("z. B. Kratzer Heckklappe", text: $newDefect).onSubmit(addDefect)
                    Button("Hinzufügen", action: addDefect).disabled(newDefect.trimmed.isEmpty)
                }
            } header: { Text("Bekannte Mängel") } footer: { Text("Jeder Mangel bekommt eine eigene Foto-Aufgabe.") }
            Section("Notizen fürs Inserat") {
                TextField("z. B. Zahnriemen neu bei 120.000 km", text: $v.notes, axis: .vertical).lineLimit(3...8)
            }
        }
        .navigationTitle("Fahrzeugdaten")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { if !loaded { v = m.vehicle; loaded = true } }
        .onChange(of: v) { _, nv in m.vehicle = nv }
        .sheet(isPresented: $showCam) { SystemCamera { read($0) }.ignoresSafeArea() }
        .onChange(of: pick) { _, item in
            guard let item else { return }
            Task {
                if let d = try? await item.loadTransferable(type: Data.self), let i = UIImage(data: d) { read(i) }
                pick = nil
            }
        }
    }

    private func addDefect() {
        let t = newDefect.trimmed
        guard !t.isEmpty else { return }
        v.defects.append(t); newDefect = ""
    }

    private func read(_ img: UIImage) {
        reading = true; readMsg = nil
        Task {
            let r = await Registration.read(img.normalized())
            reading = false
            guard let r, !r.isEmpty else { readMsg = "Nichts erkannt – Foto gerade, scharf und ohne Spiegelung aufnehmen."; return }
            var n: [String] = []
            if let x = r.make { v.make = x; n.append("Marke") }
            if let x = r.model { v.model = x; n.append("Modell") }
            if let x = r.regYear { v.regYear = x; if let mo = r.regMonth { v.regMonth = mo }; n.append("EZ") }
            if let x = r.kw { v.powerKw = x; n.append("Leistung") }
            if let x = r.fuel { v.fuel = x; n.append("Kraftstoff") }
            let miss = v.missingFields()
            readMsg = "Übernommen: " + n.joined(separator: ", ") + (miss.isEmpty ? "" : " · Bitte ergänzen: " + miss.joined(separator: ", "))
        }
    }
}
