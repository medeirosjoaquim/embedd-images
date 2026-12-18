import Accelerate
import Foundation

enum Grouper {
    /// Groups photos whose cosine similarity >= threshold (connected components).
    /// `vectors` is n x dim, unit-length rows. Optional `window`: only link photos taken
    /// within that many seconds of each other. Returns groups of >= 2 indices.
    static func groups(vectors: [Float], dim: Int, dates: [Date?], threshold: Float,
                       window: TimeInterval?, isCancelled: () -> Bool = { false }) -> [[Int]] {
        let n = vectors.count / dim
        guard n >= 2 else { return [] }

        var parent = Array(0..<n)
        func find(_ x: Int) -> Int {
            var x = x
            while parent[x] != x { parent[x] = parent[parent[x]]; x = parent[x] }
            return x
        }
        let times = dates.map { $0?.timeIntervalSince1970 }

        let chunk = 256
        var sims = [Float](repeating: 0, count: chunk * n)
        vectors.withUnsafeBufferPointer { v in
            sims.withUnsafeMutableBufferPointer { s in
                let base = v.baseAddress!, out = s.baseAddress!
                var i0 = 0
                while i0 < n {
                    if isCancelled() { return }
                    let m = min(chunk, n - i0)
                    let cols = n - i0  // upper triangle only: rows i0..<i0+m vs columns i0..<n
                    cblas_sgemm(CblasRowMajor, CblasNoTrans, CblasTrans,
                                Int32(m), Int32(cols), Int32(dim),
                                1, base + i0 * dim, Int32(dim),
                                base + i0 * dim, Int32(dim),
                                0, out, Int32(cols))
                    for r in 0..<m {
                        let i = i0 + r
                        let row = out + r * cols
                        var c = r + 1
                        while c < cols {
                            if row[c] >= threshold {
                                let j = i0 + c
                                var ok = true
                                if let window, let ti = times[i], let tj = times[j] { ok = abs(ti - tj) <= window }
                                if ok {
                                    let a = find(i), b = find(j)
                                    if a != b { parent[a] = b }
                                }
                            }
                            c += 1
                        }
                    }
                    i0 += m
                }
            }
        }

        var comps: [Int: [Int]] = [:]
        for i in 0..<n { comps[find(i), default: []].append(i) }
        return comps.values.filter { $0.count >= 2 }.sorted { $0.count > $1.count }
    }

    /// Indices of the k rows most similar to a unit-length `query`, with scores.
    static func nearest(_ query: [Float], vectors: [Float], dim: Int, k: Int) -> [(Int, Float)] {
        let n = vectors.count / dim
        guard n > 0, query.count == dim else { return [] }
        var scores = [Float](repeating: 0, count: n)
        vDSP_mmul(vectors, 1, query, 1, &scores, 1, vDSP_Length(n), 1, vDSP_Length(dim))
        return scores.indices.sorted { scores[$0] > scores[$1] }.prefix(k).map { ($0, scores[$0]) }
    }
}
