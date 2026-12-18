import Photos
import UIKit

/// Embeds photos in small batches; each batch is saved before the next starts,
/// so stopping (pause, app killed, background time over) loses at most one batch.
final class Indexer {
    private let embedder: Embedder
    private let store: EmbeddingStore
    let batchSize = 16

    init(embedder: Embedder, store: EmbeddingStore) {
        self.embedder = embedder
        self.store = store
    }

    /// progress(embeddedInBatch, failedInBatch)
    func run(_ assets: [PHAsset], progress: @escaping (Int, Int) -> Void) async {
        var start = 0
        while start < assets.count {
            if Task.isCancelled { return }
            let batch = Array(assets[start..<min(start + batchSize, assets.count)])
            start += batch.count

            // Load thumbnails concurrently.
            let images: [CGImage?] = await withTaskGroup(of: (Int, CGImage?).self) { group in
                for (k, asset) in batch.enumerated() {
                    group.addTask { (k, await PhotoLibrary.modelImage(for: asset)) }
                }
                var result = [CGImage?](repeating: nil, count: batch.count)
                for await (k, img) in group { result[k] = img }
                return result
            }

            var okIds: [String] = [], okImages: [CGImage] = [], badIds: [String] = []
            for (asset, img) in zip(batch, images) {
                if let img { okIds.append(asset.localIdentifier); okImages.append(img) }
                else { badIds.append(asset.localIdentifier) }
            }

            do {
                let vectors = try autoreleasepool { try embedder.embed(okImages) }
                try store.append(ids: okIds, vectors: vectors)
            } catch {
                Log.app.error("batch failed: \(error.localizedDescription)")
                badIds += okIds
                okIds = []
            }
            store.markFailed(badIds)
            progress(okIds.count, badIds.count)
        }
    }
}
