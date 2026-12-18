package com.imgsim

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.buffer
import okio.use

/**
 * Append-only, resumable embedding store. Same format as the desktop/Swift versions:
 *
 *   vectors.f32   N x 384 little-endian Float32, row i <-> line i of ids.txt
 *   ids.txt       photo ids, one per line
 *   failed.txt    photos that could not be loaded (skipped on later runs)
 *
 * Vectors are written before ids, so after a crash we keep min(rows, ids) and trim the rest.
 */
class EmbeddingStore(dir: String, private val fs: FileSystem = FileSystem.SYSTEM) {
    companion object {
        const val DIM = 384
        private const val ROW_BYTES = DIM * 4L
    }

    private val dirPath: Path = dir.toPath()
    private val vecPath = dirPath / "vectors.f32"
    private val idsPath = dirPath / "ids.txt"
    private val failedPath = dirPath / "failed.txt"
    private val mutex = Mutex()

    private val ids = ArrayList<String>()
    private var vectors = FloatArray(0)
    private val failed = HashSet<String>()

    /** Immutable view for searching/grouping; `vectors` has exactly `ids.size * DIM` floats. */
    class Snapshot(val ids: List<String>, val vectors: FloatArray) {
        val size get() = ids.size
    }

    suspend fun load() = mutex.withLock {
        fs.createDirectories(dirPath)
        ids.clear(); failed.clear()
        val idList = readLines(idsPath)
        val bytes = if (fs.exists(vecPath)) fs.metadata(vecPath).size ?: 0L else 0L
        val rows = minOf(idList.size.toLong(), bytes / ROW_BYTES).toInt()
        vectors = FloatArray(rows * DIM)
        if (rows > 0) {
            fs.source(vecPath).buffer().use { src ->
                for (i in 0 until rows * DIM) vectors[i] = Float.fromBits(src.readIntLe())
            }
        }
        ids.addAll(idList.take(rows))
        if (idList.size != rows || bytes != rows * ROW_BYTES) rewrite()  // repair a torn write
        failed.addAll(readLines(failedPath))
    }

    private fun readLines(path: Path): List<String> =
        if (!fs.exists(path)) emptyList()
        else fs.read(path) { readUtf8() }.split('\n').filter { it.isNotEmpty() }

    private fun rewrite() {
        fs.write(vecPath) { for (i in 0 until ids.size * DIM) writeIntLe(vectors[i].toRawBits()) }
        fs.write(idsPath) { ids.forEach { writeUtf8(it).writeByte('\n'.code) } }
    }

    suspend fun append(newIds: List<String>, newVectors: List<FloatArray>) = mutex.withLock {
        if (newIds.isEmpty()) return@withLock
        require(newIds.size == newVectors.size)
        fs.appendingSink(vecPath).buffer().use { sink ->
            newVectors.forEach { v -> v.forEach { sink.writeIntLe(it.toRawBits()) } }
        }
        fs.appendingSink(idsPath).buffer().use { sink ->
            newIds.forEach { sink.writeUtf8(it).writeByte('\n'.code) }
        }
        val start = ids.size * DIM
        vectors = vectors.copyOf(start + newIds.size * DIM)
        newVectors.forEachIndexed { k, v -> v.copyInto(vectors, start + k * DIM) }
        ids.addAll(newIds)
    }

    suspend fun markFailed(newIds: List<String>) = mutex.withLock {
        if (newIds.isEmpty()) return@withLock
        fs.appendingSink(failedPath).buffer().use { sink ->
            newIds.forEach { sink.writeUtf8(it).writeByte('\n'.code) }
        }
        failed.addAll(newIds)
    }

    /** Everything already handled (embedded or failed), skipped by the indexer. */
    suspend fun knownIds(): Set<String> = mutex.withLock { HashSet(ids).apply { addAll(failed) } }

    suspend fun failedIds(): Set<String> = mutex.withLock { HashSet(failed) }

    suspend fun snapshot(): Snapshot = mutex.withLock { Snapshot(ArrayList(ids), vectors.copyOf(ids.size * DIM)) }

    suspend fun reset() = mutex.withLock {
        ids.clear(); failed.clear(); vectors = FloatArray(0)
        listOf(vecPath, idsPath, failedPath).forEach { fs.delete(it, mustExist = false) }
    }
}
