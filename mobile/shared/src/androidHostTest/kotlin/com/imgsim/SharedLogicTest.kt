package com.imgsim

import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SharedLogicTest {
    private val dim = EmbeddingStore.DIM

    private fun unit(rng: Random): FloatArray {
        val v = FloatArray(dim) { rng.nextFloat() - 0.5f }
        val n = sqrt(v.fold(0f) { s, x -> s + x * x })
        return FloatArray(dim) { v[it] / n }
    }

    private fun noisy(base: FloatArray, rng: Random, amount: Float): FloatArray {
        val v = FloatArray(dim) { base[it] + (rng.nextFloat() - 0.5f) * amount }
        val n = sqrt(v.fold(0f) { s, x -> s + x * x })
        return FloatArray(dim) { v[it] / n }
    }

    // Inside the module build dir (not /tmp): nothing outside the project.
    private fun tempDir() = File.createTempFile("store", "", File("build/test-tmp").apply { mkdirs() }).apply { delete(); mkdirs() }

    @Test
    fun storeAppendsReloadsAndSkipsKnown() = runTest {
        val dir = tempDir()
        val rng = Random(1)
        val store = EmbeddingStore(dir.path)
        store.load()
        val vecs = List(5) { unit(rng) }
        store.append(listOf("a", "b", "c"), vecs.take(3))
        store.append(listOf("d", "e"), vecs.drop(3))
        store.markFailed(listOf("x"))

        val again = EmbeddingStore(dir.path).apply { load() }
        val snap = again.snapshot()
        assertEquals(listOf("a", "b", "c", "d", "e"), snap.ids)
        assertEquals(vecs[4].toList(), snap.vectors.copyOfRange(4 * dim, 5 * dim).toList())
        assertEquals(setOf("a", "b", "c", "d", "e", "x"), again.knownIds())
    }

    /** Files written by the Swift app (little-endian Float32 rows + ids.txt) load unchanged. */
    @Test
    fun readsSwiftFormatAndRepairsTornWrite() = runTest {
        val dir = tempDir()
        val rng = Random(2)
        val vecs = List(3) { unit(rng) }
        val buf = ByteBuffer.allocate(3 * dim * 4 + 100).order(ByteOrder.LITTLE_ENDIAN)
        vecs.forEach { v -> v.forEach { buf.putFloat(it) } }
        // A torn write: half a row of vectors and an id with no vector.
        repeat(25) { buf.putFloat(1f) }
        File(dir, "vectors.f32").writeBytes(buf.array())
        File(dir, "ids.txt").writeText("ID-1/L0/001\nID-2/L0/001\nID-3/L0/001\nID-4/L0/001\n")

        val store = EmbeddingStore(dir.path).apply { load() }
        val snap = store.snapshot()
        assertEquals(listOf("ID-1/L0/001", "ID-2/L0/001", "ID-3/L0/001"), snap.ids)
        assertEquals(vecs[2].toList(), snap.vectors.copyOfRange(2 * dim, 3 * dim).toList())
        assertEquals(3L * dim * 4, File(dir, "vectors.f32").length())
        assertEquals(3, File(dir, "ids.txt").readLines().size)
    }

    @Test
    fun nearestFindsNoisyCopiesFirst() {
        val rng = Random(3)
        val base = unit(rng)
        val rows = listOf(unit(rng), noisy(base, rng, 0.1f), unit(rng), noisy(base, rng, 0.3f), unit(rng))
        val flat = FloatArray(rows.size * dim).also { a -> rows.forEachIndexed { i, r -> r.copyInto(a, i * dim) } }
        val top = Similarity.nearest(base, flat, rows.size, 2)
        assertEquals(listOf(1, 3), top.map { it.first })
        assertTrue(top[0].second > top[1].second)
    }

    @Test
    fun groupsClustersAndRespectsTimeWindow() = runTest {
        val rng = Random(4)
        val a = unit(rng); val b = unit(rng)
        // 600 rows: crosses several 256-row blocks. Cluster A = rows 0,300,599; B = 10,11; rest random.
        val rows = MutableList(600) { unit(rng) }
        listOf(0, 300, 599).forEach { rows[it] = noisy(a, rng, 0.05f) }
        listOf(10, 11).forEach { rows[it] = noisy(b, rng, 0.05f) }
        val flat = FloatArray(rows.size * dim).also { arr -> rows.forEachIndexed { i, r -> r.copyInto(arr, i * dim) } }
        val noDates = LongArray(rows.size) { Long.MIN_VALUE }

        val groups = Similarity.groups(flat, rows.size, noDates, 0.9f, null)
        assertEquals(listOf(listOf(0, 300, 599), listOf(10, 11)), groups.map { it.sorted() })

        // Same clusters, but row 599 was taken two days later: a 1-day window splits it off.
        val dates = LongArray(rows.size) { 0L }.also { it[599] = 2 * 86_400_000L }
        val windowed = Similarity.groups(flat, rows.size, dates, 0.9f, 86_400_000L)
        assertEquals(listOf(listOf(0, 300), listOf(10, 11)), windowed.map { it.sorted() }.sortedBy { it.first() })
    }
}
