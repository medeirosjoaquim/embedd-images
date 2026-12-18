package com.imgsim

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlin.math.abs

/** Cosine similarity on unit-length vectors (= dot product). Pure Kotlin, shared by iOS and Android. */
object Similarity {
    private const val DIM = EmbeddingStore.DIM

    fun dot(a: FloatArray, aOff: Int, b: FloatArray, bOff: Int): Float {
        var s0 = 0f; var s1 = 0f; var s2 = 0f; var s3 = 0f
        var k = 0
        while (k < DIM) {
            s0 += a[aOff + k] * b[bOff + k]
            s1 += a[aOff + k + 1] * b[bOff + k + 1]
            s2 += a[aOff + k + 2] * b[bOff + k + 2]
            s3 += a[aOff + k + 3] * b[bOff + k + 3]
            k += 4
        }
        return (s0 + s1) + (s2 + s3)
    }

    /** Top-k rows most similar to `query`, best first. */
    fun nearest(query: FloatArray, vectors: FloatArray, count: Int, k: Int): List<Pair<Int, Float>> {
        val scores = FloatArray(count) { dot(query, 0, vectors, it * DIM) }
        return scores.indices.sortedByDescending { scores[it] }.take(k).map { it to scores[it] }
    }

    /**
     * Groups of >= 2 photos linked by similarity >= threshold (connected components).
     * Optional time window: only link photos taken within `windowMillis` of each other.
     * Work is split across cores; returns groups largest first.
     */
    suspend fun groups(
        vectors: FloatArray,
        count: Int,
        takenAt: LongArray,          // millis, or Long.MIN_VALUE if unknown
        threshold: Float,
        windowMillis: Long?,
    ): List<IntArray> = coroutineScope {
        val parent = IntArray(count) { it }
        fun find(x0: Int): Int {
            var x = x0
            while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }
            return x
        }

        val block = 256
        val workers = 8
        var start = 0
        while (start < count) {
            ensureActive()
            val end = minOf(start + block, count)
            // Rows start..<end against all later rows, split across workers.
            val edgeLists = (0 until workers).map { w ->
                async(Dispatchers.Default) {
                    val edges = ArrayList<Long>()
                    var i = start + w
                    while (i < end) {
                        val iOff = i * DIM
                        val ti = takenAt[i]
                        for (j in i + 1 until count) {
                            if (dot(vectors, iOff, vectors, j * DIM) >= threshold) {
                                if (windowMillis != null && ti != Long.MIN_VALUE && takenAt[j] != Long.MIN_VALUE &&
                                    abs(ti - takenAt[j]) > windowMillis
                                ) continue
                                edges.add((i.toLong() shl 32) or j.toLong())
                            }
                        }
                        i += workers
                    }
                    edges
                }
            }.awaitAll()
            for (edges in edgeLists) for (e in edges) {
                val a = find((e ushr 32).toInt()); val b = find((e and 0xffffffffL).toInt())
                if (a != b) parent[a] = b
            }
            start = end
        }

        val comps = HashMap<Int, MutableList<Int>>()
        for (i in 0 until count) comps.getOrPut(find(i)) { ArrayList() }.add(i)
        comps.values.filter { it.size >= 2 }.sortedByDescending { it.size }.map { it.toIntArray() }
    }
}
