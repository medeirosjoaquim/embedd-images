import BackgroundTasks
import Photos
import SwiftUI
import os

enum Log {
    /// Stream on Linux with:  idevicesyslog -p ImgSim
    static let app = Logger(subsystem: "com.imgsim.app", category: "app")
}

struct PhotoGroup: Identifiable, Hashable {
    let id: String
    let assetIds: [String]
}

@MainActor
final class AppModel: ObservableObject {
    static let shared = AppModel()
    static let bgTaskId = "com.imgsim.app.index"

    @Published var auth = PHPhotoLibrary.authorizationStatus(for: .readWrite)
    @Published var totalPhotos = 0
    @Published var embedded = 0
    @Published var failed = 0
    @Published var isIndexing = false
    @Published var rate: Double = 0
    @Published var status = ""
    @Published var groups: [PhotoGroup] = []
    @Published var isGrouping = false
    @Published var threshold: Double = UserDefaults.standard.object(forKey: "threshold") as? Double ?? 0.85 {
        didSet { UserDefaults.standard.set(threshold, forKey: "threshold") }
    }
    @Published var windowHours: Double = UserDefaults.standard.double(forKey: "windowHours") {
        didSet { UserDefaults.standard.set(windowHours, forKey: "windowHours") }
    }

    let store = EmbeddingStore()
    private(set) var assetsById: [String: PHAsset] = [:]
    private var orderedAssets: [PHAsset] = []
    private var indexTask: Task<Void, Never>?
    private var groupTask: Task<Void, Never>?
    private var bgTask: BGTask?

    var hasAccess: Bool { auth == .authorized || auth == .limited }
    var remaining: Int { max(0, totalPhotos - embedded - failed) }

    // MARK: - Library

    func requestAccess() async {
        auth = await PHPhotoLibrary.requestAuthorization(for: .readWrite)
        await refreshLibrary()
    }

    func refreshLibrary() async {
        auth = PHPhotoLibrary.authorizationStatus(for: .readWrite)
        guard hasAccess else { return }
        let assets = await Task.detached(priority: .userInitiated) { PhotoLibrary.fetchAllImages() }.value
        orderedAssets = assets
        assetsById = Dictionary(assets.map { ($0.localIdentifier, $0) }, uniquingKeysWith: { a, _ in a })
        totalPhotos = assets.count
        let snap = store.snapshot()
        embedded = snap.ids.reduce(0) { $0 + (assetsById[$1] != nil ? 1 : 0) }
        failed = store.failedIds.reduce(0) { $0 + (assetsById[$1] != nil ? 1 : 0) }
        Log.app.info("library: \(assets.count) photos, \(self.embedded) embedded, \(self.failed) failed")
    }

    // MARK: - Indexing

    func startIndexing(bgTask: BGTask? = nil) {
        guard hasAccess, !isIndexing else {
            bgTask?.setTaskCompleted(success: !isIndexing)
            return
        }
        let known = store.knownIds()
        let todo = orderedAssets.filter { !known.contains($0.localIdentifier) }  // newest first
        guard !todo.isEmpty else {
            bgTask?.setTaskCompleted(success: true)
            return
        }
        self.bgTask = bgTask
        isIndexing = true
        status = "Loading model…"
        if bgTask == nil { UIApplication.shared.isIdleTimerDisabled = true }
        Log.app.info("indexing \(todo.count) photos (background: \(bgTask != nil))")

        let store = self.store
        indexTask = Task.detached(priority: bgTask == nil ? .userInitiated : .background) { [weak self] in
            let embedder: Embedder
            do {
                embedder = try Embedder()
            } catch {
                Log.app.error("model load failed: \(error.localizedDescription)")
                await self?.finishIndexing(message: "Model failed to load: \(error)")
                return
            }
            await self?.setStatus("Embedding…")
            let started = Date()
            var done = 0
            await Indexer(embedder: embedder, store: store).run(todo) { ok, bad in
                done += ok + bad
                let rate = Double(done) / max(Date().timeIntervalSince(started), 0.001)
                Task { @MainActor in
                    guard let self else { return }
                    self.embedded += ok
                    self.failed += bad
                    self.rate = rate
                }
            }
            let cancelled = Task.isCancelled
            await self?.finishIndexing(message: cancelled ? "Paused. Tap Embed to resume." : "Done.")
        }
    }

    func stopIndexing() {
        indexTask?.cancel()
    }

    private func setStatus(_ text: String) {
        status = text
    }

    private func applyGroups(_ newGroups: [PhotoGroup]) {
        groups = newGroups
        isGrouping = false
    }

    private func finishIndexing(message: String) {
        isIndexing = false
        status = message
        UIApplication.shared.isIdleTimerDisabled = false
        Log.app.info("indexing finished: \(message)")
        if let bgTask {
            bgTask.setTaskCompleted(success: true)
            self.bgTask = nil
            if remaining > 0 { scheduleBackgroundIndexing() }
        }
        regroup()
    }

    /// Ask iOS to continue embedding later (typically overnight while charging).
    func scheduleBackgroundIndexing() {
        guard hasAccess, remaining > 0 else { return }
        let req = BGProcessingTaskRequest(identifier: Self.bgTaskId)
        req.requiresExternalPower = true
        req.requiresNetworkConnectivity = false
        do {
            try BGTaskScheduler.shared.submit(req)
            Log.app.info("scheduled background indexing")
        } catch {
            Log.app.error("could not schedule background task: \(error.localizedDescription)")
        }
    }

    func handleBackgroundTask(_ task: BGTask) {
        task.expirationHandler = { [weak self] in
            Task { @MainActor in self?.stopIndexing() }
        }
        Task {
            await refreshLibrary()
            startIndexing(bgTask: task)
        }
    }

    func resetIndex() {
        stopIndexing()
        store.reset()
        groups = []
        embedded = 0
        failed = 0
        status = "Index cleared."
    }

    // MARK: - Grouping & search

    func regroup() {
        groupTask?.cancel()
        let snap = store.snapshot()
        let lib = assetsById
        let threshold = Float(self.threshold)
        let window: TimeInterval? = windowHours > 0 ? windowHours * 3600 : nil
        isGrouping = true
        groupTask = Task.detached(priority: .userInitiated) { [weak self] in
            let dim = EmbeddingStore.dim
            var ids: [String] = [], vecs: [Float] = [], dates: [Date?] = []
            for (i, id) in snap.ids.enumerated() {
                guard let asset = lib[id] else { continue }  // deleted from library
                ids.append(id)
                dates.append(asset.creationDate)
                vecs.append(contentsOf: snap.vectors[(i * dim)..<((i + 1) * dim)])
            }
            let t0 = Date()
            let comps = Grouper.groups(vectors: vecs, dim: dim, dates: dates, threshold: threshold,
                                       window: window, isCancelled: { Task.isCancelled })
            if Task.isCancelled { return }
            let groups = comps.map { comp -> PhotoGroup in
                let sorted = comp.sorted { (dates[$0] ?? .distantPast) > (dates[$1] ?? .distantPast) }
                return PhotoGroup(id: ids[sorted[0]], assetIds: sorted.map { ids[$0] })
            }
            Log.app.info("grouped \(ids.count) photos into \(groups.count) groups in \(Date().timeIntervalSince(t0))s")
            await self?.applyGroups(groups)
        }
    }

    private var searchEmbedder: Embedder?

    /// Photos most similar to `id` (excluding itself). Works for photos not embedded yet too.
    func similar(to id: String, k: Int = 60) async -> [(id: String, score: Float)] {
        let snap = store.snapshot()
        let lib = assetsById
        let dim = EmbeddingStore.dim
        var query: [Float]?
        if let i = snap.ids.firstIndex(of: id) {
            query = Array(snap.vectors[(i * dim)..<((i + 1) * dim)])
        } else if let asset = lib[id] ?? PHAsset.fetchAssets(withLocalIdentifiers: [id], options: nil).firstObject,
                  let image = await PhotoLibrary.modelImage(for: asset) {
            let cached = searchEmbedder
            let result: ([Float]?, Embedder?) = await Task.detached(priority: .userInitiated) {
                guard let emb = cached ?? (try? Embedder()) else { return (nil, nil) }
                return ((try? emb.embed([image]))?.first, emb)
            }.value
            query = result.0
            searchEmbedder = result.1
        }
        guard let query else { return [] }
        return await Task.detached(priority: .userInitiated) {
            Grouper.nearest(query, vectors: snap.vectors, dim: dim, k: k + 1)
                .map { (id: snap.ids[$0.0], score: $0.1) }
                .filter { $0.id != id && lib[$0.id] != nil }
                .prefix(k)
                .map { $0 }
        }.value
    }

    func delete(_ ids: [String]) async {
        do {
            try await PhotoLibrary.delete(ids)
            await refreshLibrary()
            regroup()
        } catch {
            status = "Delete failed: \(error.localizedDescription)"
        }
    }

    func asset(_ id: String) -> PHAsset? {
        assetsById[id] ?? PHAsset.fetchAssets(withLocalIdentifiers: [id], options: nil).firstObject
    }
}
