import Foundation

/// Append-only on-device embedding store (resumable, like the desktop version).
///
///   Application Support/ImgSim/vectors.f32   N x 384 Float32, row i <-> line i of ids.txt
///   Application Support/ImgSim/ids.txt       PHAsset localIdentifiers, one per line
///   Application Support/ImgSim/failed.txt    assets whose image could not be loaded
///
/// Vectors are written before ids, so after a crash we keep min(rows, ids) and trim the rest.
final class EmbeddingStore {
    static let dim = StoreLocation.dim

    private let dir: URL
    private let vecURL: URL
    private let idsURL: URL
    private let failedURL: URL
    private let lock = NSLock()

    private var ids: [String] = []
    private var vectors: [Float] = []
    private var failed: Set<String> = []

    init() {
        dir = StoreLocation.directory  // shared with the share extension
        vecURL = StoreLocation.vectors(in: dir)
        idsURL = StoreLocation.ids(in: dir)
        failedURL = StoreLocation.failed(in: dir)
        Self.migrateLegacy(to: dir)
        load()
        Log.app.info("store: \(self.dir.path) (app group \(AppGroup.identifier), shared: \(AppGroup.containerURL != nil))")
    }

    /// Builds before the share extension kept the store in the app's own container.
    private static func migrateLegacy(to dir: URL) {
        let old = StoreLocation.legacyDirectory
        let fm = FileManager.default
        guard old.standardizedFileURL != dir.standardizedFileURL,
              fm.fileExists(atPath: StoreLocation.ids(in: old).path),
              !fm.fileExists(atPath: StoreLocation.ids(in: dir).path) else { return }
        for f in [StoreLocation.vectors(in:), StoreLocation.ids(in:), StoreLocation.failed(in:)] {
            try? fm.moveItem(at: f(old), to: f(dir))
        }
        Log.app.notice("store: migrated embeddings into the app group container")
    }

    private func load() {
        let idList = Self.readLines(idsURL)
        let data = (try? Data(contentsOf: vecURL)) ?? Data()
        let rowBytes = Self.dim * MemoryLayout<Float>.size
        let n = min(idList.count, data.count / rowBytes)
        ids = Array(idList.prefix(n))
        vectors = [Float](repeating: 0, count: n * Self.dim)
        vectors.withUnsafeMutableBytes { dst in
            _ = data.copyBytes(to: dst, from: 0..<(n * rowBytes))
        }
        if idList.count != n || data.count != n * rowBytes {
            Log.app.notice("store: repairing torn write (ids \(idList.count), rows \(data.count / rowBytes)) -> \(n)")
            rewrite()
        }
        failed = Set(Self.readLines(failedURL))
        Log.app.info("store: loaded \(n) embeddings, \(self.failed.count) failed")
    }

    private static func readLines(_ url: URL) -> [String] {
        guard let s = try? String(contentsOf: url, encoding: .utf8) else { return [] }
        return s.split(separator: "\n", omittingEmptySubsequences: true).map(String.init)
    }

    private func rewrite() {
        let data = vectors.withUnsafeBufferPointer { Data(buffer: $0) }
        try? data.write(to: vecURL, options: .atomic)
        try? (ids.map { $0 + "\n" }.joined()).data(using: .utf8)?.write(to: idsURL, options: .atomic)
    }

    private static func append(_ data: Data, to url: URL) throws {
        if !FileManager.default.fileExists(atPath: url.path) {
            FileManager.default.createFile(atPath: url.path, contents: nil)
        }
        let h = try FileHandle(forWritingTo: url)
        defer { try? h.close() }
        try h.seekToEnd()
        try h.write(contentsOf: data)
        try h.synchronize()
    }

    // MARK: - API

    func append(ids newIds: [String], vectors newVectors: [[Float]]) throws {
        guard !newIds.isEmpty else { return }
        let flat = newVectors.flatMap { $0 }
        precondition(flat.count == newIds.count * Self.dim)
        lock.lock(); defer { lock.unlock() }
        try Self.append(flat.withUnsafeBufferPointer { Data(buffer: $0) }, to: vecURL)
        try Self.append(newIds.map { $0 + "\n" }.joined().data(using: .utf8)!, to: idsURL)
        ids += newIds
        vectors += flat
    }

    func markFailed(_ newIds: [String]) {
        guard !newIds.isEmpty else { return }
        lock.lock(); defer { lock.unlock() }
        try? Self.append(newIds.map { $0 + "\n" }.joined().data(using: .utf8)!, to: failedURL)
        failed.formUnion(newIds)
    }

    /// Everything already handled (embedded or failed): skipped on the next run.
    func knownIds() -> Set<String> {
        lock.lock(); defer { lock.unlock() }
        return Set(ids).union(failed)
    }

    func snapshot() -> (ids: [String], vectors: [Float]) {
        lock.lock(); defer { lock.unlock() }
        return (ids, vectors)
    }

    var failedIds: Set<String> {
        lock.lock(); defer { lock.unlock() }
        return failed
    }

    func reset() {
        lock.lock(); defer { lock.unlock() }
        ids = []; vectors = []; failed = []
        for url in [vecURL, idsURL, failedURL] { try? FileManager.default.removeItem(at: url) }
    }
}
