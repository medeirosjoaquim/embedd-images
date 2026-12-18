import Photos
import SwiftUI

/// Square thumbnail of a photo-library asset (shared by the app and the share extension).
struct AssetThumbnail: View {
    let asset: PHAsset?
    @State private var image: UIImage?

    var body: some View {
        Color.gray.opacity(0.15)
            .aspectRatio(1, contentMode: .fit)
            .overlay {
                if let image {
                    Image(uiImage: image).resizable().scaledToFill()
                }
            }
            .clipped()
            .task(id: asset?.localIdentifier) {
                guard let asset else { return }
                image = await PhotoLibrary.displayImage(for: asset, pixels: 300)
            }
    }
}

/// Large single-photo view.
struct AssetPreview: View {
    let asset: PHAsset?
    @State private var image: UIImage?

    var body: some View {
        VStack {
            if let image {
                Image(uiImage: image).resizable().scaledToFit()
            } else {
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            if let date = asset?.creationDate {
                Text(date.formatted(date: .abbreviated, time: .shortened)).foregroundStyle(.secondary)
            }
        }
        .task(id: asset?.localIdentifier) {
            guard let asset else { return }
            image = await PhotoLibrary.displayImage(for: asset, pixels: 1600)
        }
    }
}

enum PhotoAccess {
    static var granted: Bool {
        let s = PHPhotoLibrary.authorizationStatus(for: .readWrite)
        return s == .authorized || s == .limited
    }
}
