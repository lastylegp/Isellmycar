import SwiftUI
import AVFoundation
import CoreMotion

final class PreviewUIView: UIView {
    override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
    var preview: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
}

struct CameraPreview: UIViewRepresentable {
    let cam: CameraController
    func makeUIView(context: Context) -> PreviewUIView {
        let v = PreviewUIView()
        v.preview.session = cam.session
        v.preview.videoGravity = .resizeAspect
        cam.attach(v.preview)
        return v
    }
    func updateUIView(_ v: PreviewUIView, context: Context) {}
}

@MainActor
final class CameraController: NSObject, ObservableObject, AVCapturePhotoCaptureDelegate {
    nonisolated let session = AVCaptureSession()
    private let output = AVCapturePhotoOutput()
    private var device: AVCaptureDevice?
    private var rotation: AVCaptureDevice.RotationCoordinator?
    private var obs: NSKeyValueObservation?
    private weak var previewLayer: AVCaptureVideoPreviewLayer?
    private var pending: CheckedContinuation<Data?, Never>?
    private let motion = CMMotionManager()
    @Published var tilt: Double = 0
    @Published var denied = false
    @Published var ready = false

    func start() {
        Task {
            var ok = AVCaptureDevice.authorizationStatus(for: .video) == .authorized
            if !ok { ok = await AVCaptureDevice.requestAccess(for: .video) }
            guard ok else { denied = true; return }
            configure()
            let s = session
            await Task.detached { s.startRunning() }.value
            ready = true
        }
        if motion.isDeviceMotionAvailable {
            motion.deviceMotionUpdateInterval = 1.0 / 20
            motion.startDeviceMotionUpdates(to: .main) { [weak self] d, _ in
                guard let g = d?.gravity else { return }
                let a = atan2(g.x, -g.y) * 180 / .pi
                Task { @MainActor in self?.tilt = a - (a / 90).rounded() * 90 }
            }
        }
    }

    func stop() {
        motion.stopDeviceMotionUpdates()
        let s = session
        Task.detached { s.stopRunning() }
    }

    private func configure() {
        guard session.inputs.isEmpty else { return }
        session.beginConfiguration()
        session.sessionPreset = .photo
        if let d = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back),
           let i = try? AVCaptureDeviceInput(device: d), session.canAddInput(i) {
            session.addInput(i); device = d
        }
        if session.canAddOutput(output) { session.addOutput(output) }
        output.maxPhotoQualityPrioritization = .quality
        session.commitConfiguration()
        setupRotation()
    }

    func attach(_ l: AVCaptureVideoPreviewLayer) { previewLayer = l; setupRotation() }

    private func setupRotation() {
        guard let d = device, let l = previewLayer, rotation == nil else { return }
        let rc = AVCaptureDevice.RotationCoordinator(device: d, previewLayer: l)
        rotation = rc
        l.connection?.videoRotationAngle = rc.videoRotationAngleForHorizonLevelPreview
        obs = rc.observe(\.videoRotationAngleForHorizonLevelPreview, options: [.new]) { [weak l] c, _ in
            let a = c.videoRotationAngleForHorizonLevelPreview
            Task { @MainActor in l?.connection?.videoRotationAngle = a }
        }
    }

    func capture() async -> Data? {
        if let c = output.connection(with: .video), let rc = rotation { c.videoRotationAngle = rc.videoRotationAngleForHorizonLevelCapture }
        let s = AVCapturePhotoSettings(format: [AVVideoCodecKey: AVVideoCodecType.jpeg])
        s.photoQualityPrioritization = .quality
        return await withCheckedContinuation { c in
            pending = c
            output.capturePhoto(with: s, delegate: self)
        }
    }

    nonisolated func photoOutput(_ output: AVCapturePhotoOutput, didFinishProcessingPhoto photo: AVCapturePhoto, error: Error?) {
        let d = photo.fileDataRepresentation()
        Task { @MainActor in self.pending?.resume(returning: d); self.pending = nil }
    }
}

/// Hilfslinien je Motiv
struct GuideOverlay: View {
    let guide: Guide
    var body: some View {
        GeometryReader { g in
            let w = g.size.width, h = g.size.height
            let line = Color.white.opacity(0.75)
            ZStack {
                switch guide {
                case .car34, .carSide, .carFront:
                    let bw = guide == .carFront ? w * 0.62 : w * 0.86, bh = guide == .carSide ? h * 0.38 : h * 0.48
                    RoundedRectangle(cornerRadius: 16).stroke(line, style: StrokeStyle(lineWidth: 2, dash: [10, 8]))
                        .frame(width: bw, height: bh).position(x: w / 2, y: h * 0.56)
                    Path { p in p.move(to: CGPoint(x: 0, y: h * 0.56 + bh / 2)); p.addLine(to: CGPoint(x: w, y: h * 0.56 + bh / 2)) }
                        .stroke(Brand.amber.opacity(0.8), lineWidth: 1.5)
                case .interior:
                    Path { p in
                        for f in [1.0 / 3, 2.0 / 3] {
                            p.move(to: CGPoint(x: w * f, y: 0)); p.addLine(to: CGPoint(x: w * f, y: h))
                            p.move(to: CGPoint(x: 0, y: h * f)); p.addLine(to: CGPoint(x: w, y: h * f))
                        }
                    }.stroke(line.opacity(0.6), lineWidth: 1)
                case .detail:
                    RoundedRectangle(cornerRadius: 12).stroke(line, lineWidth: 2).frame(width: min(w, h) * 0.6, height: min(w, h) * 0.6)
                        .position(x: w / 2, y: h / 2)
                case .document:
                    let dw = min(w * 0.8, h * 0.8 / 1.41)
                    RoundedRectangle(cornerRadius: 6).stroke(line, lineWidth: 2).frame(width: dw, height: dw * 1.41)
                        .position(x: w / 2, y: h / 2)
                }
            }
        }.allowsHitTesting(false)
    }
}

struct CameraView: View {
    @EnvironmentObject var m: AppModel
    @Environment(\.dismiss) private var dismiss
    @StateObject private var cam = CameraController()
    @State var shotId: String
    @State private var processing = false
    @State private var review: UIImage?
    @State private var showTip = true

    private var shot: Shot? { m.shots.first { $0.id == shotId } }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let review {
                reviewView(review)
            } else {
                CameraPreview(cam: cam).ignoresSafeArea()
                if let s = shot { GuideOverlay(guide: s.guide).ignoresSafeArea() }
                VStack {
                    topBar
                    Spacer()
                    level
                    shutterBar
                }
            }
            if processing {
                ZStack { Color.black.opacity(0.55).ignoresSafeArea()
                    ProgressView("Kennzeichen & Hintergrund werden bearbeitet …").tint(.white).foregroundStyle(.white) }
            }
            if cam.denied {
                Text("Kein Kamerazugriff – in den Einstellungen erlauben.").foregroundStyle(.white).padding()
            }
        }
        .onAppear { cam.start() }
        .onDisappear { cam.stop() }
        .statusBarHidden()
    }

    private var topBar: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Button { dismiss() } label: { Image(systemName: "xmark").font(.title3.bold()).padding(10) }
                    .foregroundStyle(.white).background(Circle().fill(.black.opacity(0.4)))
                Text(shot?.title ?? "").font(.headline).foregroundStyle(.white).lineLimit(2)
                Spacer()
                Button { showTip.toggle() } label: { Image(systemName: "lightbulb").padding(10) }
                    .foregroundStyle(showTip ? Brand.amber : .white).background(Circle().fill(.black.opacity(0.4)))
            }
            if showTip, let t = shot?.tip {
                Text(t).font(.footnote).foregroundStyle(.white).padding(10)
                    .background(RoundedRectangle(cornerRadius: 12).fill(.black.opacity(0.5)))
            }
        }.padding(.horizontal, 12).padding(.top, 8)
    }

    private var level: some View {
        let ok = abs(cam.tilt) <= 1.5
        return HStack(spacing: 8) {
            Image(systemName: ok ? "checkmark.circle.fill" : "level")
            Text(ok ? "gerade" : String(format: "%.1f°", cam.tilt)).monospacedDigit()
        }
        .font(.subheadline.bold())
        .foregroundStyle(ok ? Brand.teal : Brand.amber)
        .padding(.horizontal, 14).padding(.vertical, 6)
        .background(Capsule().fill(.black.opacity(0.5)))
        .rotationEffect(.degrees(-cam.tilt))
        .opacity(shot?.guide.isCar == true || shot?.guide == .interior ? 1 : 0)
    }

    private var shutterBar: some View {
        HStack {
            Spacer()
            Button {
                Task {
                    let tilt = cam.tilt
                    guard let d = await cam.capture() else { return }
                    processing = true
                    await m.autoProcess(shotId, data: d, tilt: tilt)
                    processing = false
                    review = m.thumb(shotId, 1600)
                }
            } label: {
                ZStack { Circle().fill(.white).frame(width: 70, height: 70); Circle().stroke(.white, lineWidth: 4).frame(width: 84, height: 84) }
            }.disabled(!cam.ready || processing)
            Spacer()
        }.padding(.bottom, 24)
    }

    private func reviewView(_ img: UIImage) -> some View {
        VStack(spacing: 12) {
            Image(uiImage: img).resizable().scaledToFit().frame(maxHeight: .infinity)
            let w = m.warnings[shotId] ?? []
            if w.isEmpty {
                Label("Sieht gut aus. Kennzeichen/Plakette wurden automatisch unkenntlich gemacht.", systemImage: "checkmark.seal.fill")
                    .foregroundStyle(Brand.teal).font(.subheadline)
            } else {
                ForEach(w, id: \.self) { Label($0, systemImage: "exclamationmark.triangle.fill").foregroundStyle(Brand.amber).font(.subheadline) }
            }
            HStack {
                Button("Nochmal") { review = nil }.tonal()
                if let next = m.nextMissing(exclude: shotId) {
                    Button("Weiter: \(next.title)") { review = nil; shotId = next.id }.primary().lineLimit(1)
                } else {
                    Button("Fertig") { dismiss() }.primary()
                }
            }
            Button("Fertig") { dismiss() }.foregroundStyle(.white.opacity(0.8)).font(.footnote)
        }.padding()
    }
}
