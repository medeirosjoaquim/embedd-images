import BackgroundTasks
import Foundation
import Photos
import Shared
import UIKit

/// Apple-only services for the shared Kotlin code: PhotoKit, Core ML, App Group storage.
/// Reuses the Swift code in ios/Shared (same model, same preprocessing, same store location
/// as the share extension). Callbacks are always delivered on the main thread.
final class SwiftBridge: NSObject, IosBridge {
    static let shared = SwiftBridge()
    static let bgTaskId = "com.imgsim.app.index"

    private let lock = NSLock()
    private var assetsById: [String: PHAsset] = [:]
    private var embedder: Embedder?

    private func onMain(_ work: @escaping () -> Void) { DispatchQueue.main.async(execute: work) }

    private func asset(_ id: String) -> PHAsset? {
        lock.lock(); let cached = assetsById[id]; lock.unlock()
        if let cached { return cached }
        return PHAsset.fetchAssets(withLocalIdentifiers: [id], options: nil).firstObject
    }

    // MARK: photos

    func hasPhotoAccess() -> Bool {
        let s = PHPhotoLibrary.authorizationStatus(for: .readWrite)
        return s == .authorized || s == .limited
    }

    func requestPhotoAccess(done: @escaping (KotlinBoolean) -> Void) {
        PHPhotoLibrary.requestAuthorization(for: .readWrite) { s in
            self.onMain { done(KotlinBoolean(value: s == .authorized || s == .limited)) }
        }
    }

    func listPhotos(done: @escaping ([String], Data) -> Void) {
        DispatchQueue.global(qos: .userInitiated).async {
            let assets = PhotoLibrary.fetchAllImages()
            var ids = [String](), dates = [Double](), map = [String: PHAsset]()
            ids.reserveCapacity(assets.count); dates.reserveCapacity(assets.count)
            for a in assets {
                ids.append(a.localIdentifier)
                dates.append(a.creationDate?.timeIntervalSince1970 ?? -1)
                map[a.localIdentifier] = a
            }
            self.lock.lock(); self.assetsById = map; self.lock.unlock()
            let data = dates.withUnsafeBufferPointer { Data(buffer: $0) }
            self.onMain { done(ids, data) }
        }
    }

    func thumbnail(id: String, sizePx: Int32, done: @escaping (Data) -> Void) {
        guard let a = asset(id) else { onMain { done(Data()) }; return }
        Task.detached(priority: .userInitiated) {
            let img = await PhotoLibrary.displayImage(for: a, pixels: CGFloat(sizePx))
            let data = img?.jpegData(compressionQuality: 0.85) ?? Data()
            self.onMain { done(data) }
        }
    }

    func deletePhotos(ids: [String], done: @escaping (KotlinBoolean) -> Void) {
        Task {
            do {
                try await PhotoLibrary.delete(ids)
                onMain { done(KotlinBoolean(value: true)) }
            } catch {
                onMain { done(KotlinBoolean(value: false)) }
            }
        }
    }

    // MARK: model

    /// One Data of 384 Float32 per id; empty Data where the photo couldn't be loaded.
    func embed(ids: [String], done: @escaping ([Data]) -> Void) {
        Task.detached(priority: .userInitiated) {
            let images: [CGImage?] = await withTaskGroup(of: (Int, CGImage?).self) { group in
                for (k, id) in ids.enumerated() {
                    group.addTask {
                        guard let a = self.asset(id) else { return (k, nil) }
                        return (k, await PhotoLibrary.modelImage(for: a))
                    }
                }
                var result = [CGImage?](repeating: nil, count: ids.count)
                for await (k, img) in group { result[k] = img }
                return result
            }
            var out = [Data](repeating: Data(), count: ids.count)
            let present = images.indices.filter { images[$0] != nil }
            if let embedder = self.loadEmbedder(), !present.isEmpty {
                let vectors = (try? autoreleasepool { try embedder.embed(present.map { images[$0]! }) }) ?? []
                for (k, i) in present.enumerated() where k < vectors.count {
                    out[i] = vectors[k].withUnsafeBufferPointer { Data(buffer: $0) }
                }
            }
            self.onMain { done(out) }
        }
    }

    private func loadEmbedder() -> Embedder? {
        lock.lock(); defer { lock.unlock() }
        if embedder == nil { embedder = try? Embedder() }
        return embedder
    }

    // MARK: platform

    func storageDirectory() -> String {
        let dir = StoreLocation.directory
        migrateLegacy(to: dir)
        return dir.path
    }

    /// Very old builds kept the store in the app's own container (before the share extension).
    private func migrateLegacy(to dir: URL) {
        let old = StoreLocation.legacyDirectory, fm = FileManager.default
        guard old.standardizedFileURL != dir.standardizedFileURL,
              fm.fileExists(atPath: StoreLocation.ids(in: old).path),
              !fm.fileExists(atPath: StoreLocation.ids(in: dir).path) else { return }
        for f in [StoreLocation.vectors(in:), StoreLocation.ids(in:), StoreLocation.failed(in:)] {
            try? fm.moveItem(at: f(old), to: f(dir))
        }
    }

    func keepScreenOn(on: Bool) {
        onMain { UIApplication.shared.isIdleTimerDisabled = on }
    }

    /// Ask iOS to continue embedding later (typically overnight while charging).
    func scheduleBackgroundIndexing() {
        let req = BGProcessingTaskRequest(identifier: Self.bgTaskId)
        req.requiresExternalPower = true
        req.requiresNetworkConnectivity = false
        try? BGTaskScheduler.shared.submit(req)
    }
}
