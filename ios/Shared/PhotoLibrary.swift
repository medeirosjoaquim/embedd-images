import Photos
import UIKit

enum PhotoLibrary {
    static func fetchAllImages() -> [PHAsset] {
        let opts = PHFetchOptions()
        opts.predicate = NSPredicate(format: "mediaType == %d", PHAssetMediaType.image.rawValue)
        opts.sortDescriptors = [NSSortDescriptor(key: "creationDate", ascending: false)]
        let result = PHAsset.fetchAssets(with: opts)
        var assets: [PHAsset] = []
        assets.reserveCapacity(result.count)
        result.enumerateObjects { asset, _, _ in assets.append(asset) }
        return assets
    }

    /// Upright CGImage whose short side is `shortSide` pixels (for the model).
    static func modelImage(for asset: PHAsset, shortSide: CGFloat = 256) async -> CGImage? {
        guard let img = await requestImage(asset, size: CGSize(width: shortSide, height: shortSide)) else { return nil }
        return upright(img, shortSide: shortSide)
    }

    /// Image for display (thumbnails / previews).
    static func displayImage(for asset: PHAsset, pixels: CGFloat) async -> UIImage? {
        await requestImage(asset, size: CGSize(width: pixels, height: pixels))
    }

    private static func requestImage(_ asset: PHAsset, size: CGSize) async -> UIImage? {
        await withCheckedContinuation { cont in
            let opts = PHImageRequestOptions()
            opts.deliveryMode = .highQualityFormat  // exactly one callback
            opts.resizeMode = .fast
            opts.isNetworkAccessAllowed = true      // thumbnails of iCloud-only photos
            opts.isSynchronous = false
            var resumed = false
            PHImageManager.default().requestImage(for: asset, targetSize: size, contentMode: .aspectFill,
                                                  options: opts) { image, info in
                let degraded = (info?[PHImageResultIsDegradedKey] as? Bool) ?? false
                if degraded && image != nil { return }
                if resumed { return }
                resumed = true
                cont.resume(returning: image)
            }
        }
    }

    /// Redraws the image with its EXIF orientation applied, scaled so the short side == shortSide.
    static func upright(_ img: UIImage, shortSide: CGFloat) -> CGImage? {
        let s = img.size
        guard s.width > 0, s.height > 0 else { return nil }
        let scale = shortSide / min(s.width, s.height)
        let size = CGSize(width: max(1, (s.width * scale).rounded()), height: max(1, (s.height * scale).rounded()))
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        return UIGraphicsImageRenderer(size: size, format: format).image { _ in
            img.draw(in: CGRect(origin: .zero, size: size))
        }.cgImage
    }

    static func delete(_ ids: [String]) async throws {
        let assets = PHAsset.fetchAssets(withLocalIdentifiers: ids, options: nil)
        try await PHPhotoLibrary.shared().performChanges {
            PHAssetChangeRequest.deleteAssets(assets)
        }
    }
}
