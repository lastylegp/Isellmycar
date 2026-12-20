import Photos
import UIKit

/// Bearbeitete Fotos im Album „Ich verkaufe mein Auto“ ablegen. Nur Hinzufügen (Zugriffsstufe „addOnly“ reicht nicht
/// fürs Album) – beim Ersetzen wird das alte Bild nur aus dem Album genommen, nie aus der Mediathek gelöscht.
enum GalleryExport {
    static let albumName = "Ich verkaufe mein Auto"

    private static func authorized() async -> Bool {
        let s = PHPhotoLibrary.authorizationStatus(for: .readWrite)
        if s == .authorized || s == .limited { return true }
        if s == .notDetermined {
            let n = await PHPhotoLibrary.requestAuthorization(for: .readWrite)
            return n == .authorized || n == .limited
        }
        return false
    }

    private static func album() async -> PHAssetCollection? {
        let opts = PHFetchOptions()
        opts.predicate = NSPredicate(format: "title = %@", albumName)
        if let a = PHAssetCollection.fetchAssetCollections(with: .album, subtype: .any, options: opts).firstObject { return a }
        var id: String?
        do {
            try await PHPhotoLibrary.shared().performChanges {
                id = PHAssetCollectionChangeRequest.creationRequestForAssetCollection(withTitle: albumName)
                    .placeholderForCreatedAssetCollection.localIdentifier
            }
        } catch { return nil }
        guard let id else { return nil }
        return PHAssetCollection.fetchAssetCollections(withLocalIdentifiers: [id], options: nil).firstObject
    }

    /// Liefert die localIdentifier des neuen Bildes
    static func add(_ file: URL) async -> String? {
        guard await authorized(), let alb = await album() else { return nil }
        var id: String?
        do {
            try await PHPhotoLibrary.shared().performChanges {
                let req = PHAssetCreationRequest.forAsset()
                let o = PHAssetResourceCreationOptions()
                o.originalFilename = "Auto_" + file.lastPathComponent
                req.addResource(with: .photo, fileURL: file, options: o)
                if let ph = req.placeholderForCreatedAsset {
                    id = ph.localIdentifier
                    PHAssetCollectionChangeRequest(for: alb)?.addAssets([ph] as NSArray)
                }
            }
        } catch { return nil }
        return id
    }

    static func removeFromAlbum(_ assetId: String) async {
        guard await authorized(), let alb = await album() else { return }
        let assets = PHAsset.fetchAssets(withLocalIdentifiers: [assetId], options: nil)
        guard assets.count > 0 else { return }
        try? await PHPhotoLibrary.shared().performChanges {
            PHAssetCollectionChangeRequest(for: alb)?.removeAssets(assets)
        }
    }
}
