import Accelerate
import Foundation

/// Where the embeddings live: the App Group container shared by the app and the share
/// extension. Sideloading tools rename the group (e.g. append the team ID), so the real
/// name is read from the installed provisioning profile.
enum AppGroup {
    static let baseId = "group.com.imgsim.app"

    static let identifier: String = {
        if let groups = provisionedGroups(), let g = groups.first(where: { $0.hasPrefix(baseId) }) ?? groups.first {
            return g
        }
        if let groups = Bundle.main.object(forInfoDictionaryKey: "ALTAppGroups") as? [String], let g = groups.first {
            return g
        }
        return baseId
    }()

    static var containerURL: URL? {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: identifier)
    }

    private static func provisionedGroups() -> [String]? {
        guard let url = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision"),
              let data = try? Data(contentsOf: url),
              let start = data.range(of: Data("<?xml".utf8)),
              let end = data.range(of: Data("</plist>".utf8), in: start.lowerBound..<data.endIndex)
        else { return nil }
        let plistData = data.subdata(in: start.lowerBound..<end.upperBound)
        guard let plist = try? PropertyListSerialization.propertyList(from: plistData, format: nil) as? [String: Any],
              let ent = plist["Entitlements"] as? [String: Any]
        else { return nil }
        return ent["com.apple.security.application-groups"] as? [String]
    }
}

enum StoreLocation {
    static let dim = 384

    /// App Group container if available, else the app's own Application Support.
    static var directory: URL {
        let base = AppGroup.containerURL
            ?? FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let dir = base.appendingPathComponent("ImgSim", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    /// The pre-App-Group location (for migrating older installs).
    static var legacyDirectory: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("ImgSim", isDirectory: true)
    }

    static func vectors(in dir: URL) -> URL { dir.appendingPathComponent("vectors.f32") }
    static func ids(in dir: URL) -> URL { dir.appendingPathComponent("ids.txt") }
    static func failed(in dir: URL) -> URL { dir.appendingPathComponent("failed.txt") }
}

/// Read-only, memory-mapped view of the embeddings (cheap enough for the share extension).
struct VectorIndex {
    let ids: [String]
    private let data: Data
    var count: Int { ids.count }

    static func load() -> VectorIndex? {
        let dir = StoreLocation.directory
        guard let idText = try? String(contentsOf: StoreLocation.ids(in: dir), encoding: .utf8),
              let data = try? Data(contentsOf: StoreLocation.vectors(in: dir), options: .alwaysMapped)
        else { return nil }
        let ids = idText.split(separator: "\n").map(String.init)
        let n = min(ids.count, data.count / (StoreLocation.dim * MemoryLayout<Float>.size))
        return VectorIndex(ids: Array(ids.prefix(n)), data: data)
    }

    /// Top-k most similar (cosine) to a unit-length query.
    func nearest(_ query: [Float], k: Int) -> [(id: String, score: Float)] {
        let n = ids.count, dim = StoreLocation.dim
        guard n > 0, query.count == dim else { return [] }
        var scores = [Float](repeating: 0, count: n)
        data.withUnsafeBytes { raw in
            let p = raw.bindMemory(to: Float.self).baseAddress!
            vDSP_mmul(p, 1, query, 1, &scores, 1, vDSP_Length(n), 1, vDSP_Length(dim))
        }
        return scores.indices.sorted { scores[$0] > scores[$1] }.prefix(k).map { (ids[$0], scores[$0]) }
    }
}
