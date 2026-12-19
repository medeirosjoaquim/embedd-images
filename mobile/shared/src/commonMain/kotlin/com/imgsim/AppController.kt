package com.imgsim

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.TimeSource

/** A query that didn't come from the library (Android share sheet). */
class ExternalQuery(val preview: ImageBitmap?, val vector: FloatArray)

/** All app state and actions, shared by iOS and Android. The UI only observes the StateFlows. */
class AppController(
    val library: PhotoLibrary,
    private val embedder: Embedder,
    private val platform: PlatformServices,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val store = EmbeddingStore(platform.storageDir)
    private val loaded = scope.launch(Dispatchers.Default) { store.load() }

    private val _hasAccess = MutableStateFlow(library.hasAccess())
    val hasAccess: StateFlow<Boolean> = _hasAccess
    private val _accessRequested = MutableStateFlow(false)
    val accessRequested: StateFlow<Boolean> = _accessRequested

    private val _photos = MutableStateFlow<List<Photo>>(emptyList())
    val photos: StateFlow<List<Photo>> = _photos
    private var byId: Map<String, Photo> = emptyMap()

    private val _embedded = MutableStateFlow(0)
    val embedded: StateFlow<Int> = _embedded
    private val _failed = MutableStateFlow(0)
    val failed: StateFlow<Int> = _failed
    private val _indexing = MutableStateFlow(false)
    val indexing: StateFlow<Boolean> = _indexing
    private val _rate = MutableStateFlow(0.0)
    val rate: StateFlow<Double> = _rate
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status

    private val _groups = MutableStateFlow<List<PhotoGroup>>(emptyList())
    val groups: StateFlow<List<PhotoGroup>> = _groups
    private val _grouping = MutableStateFlow(false)
    val grouping: StateFlow<Boolean> = _grouping
    val threshold = MutableStateFlow(0.85f)
    val windowHours = MutableStateFlow(0.0)

    /** Which bottom tab is active, and whether a detail screen (no tab bar) is open in it. */
    val currentTab = MutableStateFlow(com.imgsim.ui.Tab.Index)
    val detailOpen = MutableStateFlow(false)

    private val _externalQuery = MutableStateFlow<ExternalQuery?>(null)
    val externalQuery: StateFlow<ExternalQuery?> = _externalQuery

    private var indexJob: Job? = null
    private var groupJob: Job? = null
    private val thumbCache = LinkedHashMap<String, ImageBitmap>()

    val remaining: Int get() = maxOf(0, _photos.value.size - _embedded.value - _failed.value)

    init {
        scope.launch { refresh() }
    }

    // ---- library ----

    suspend fun refresh() {
        loaded.join()
        _hasAccess.value = library.hasAccess()
        if (!_hasAccess.value) return
        val list = withContext(Dispatchers.Default) { library.photos() }
        _photos.value = list
        byId = list.associateBy { it.id }
        val snap = store.snapshot()
        _embedded.value = snap.ids.count { it in byId }
        _failed.value = store.failedIds().count { it in byId }
    }

    fun refreshAsync() {
        scope.launch { refresh() }
    }

    fun requestAccess() {
        scope.launch {
            _accessRequested.value = true
            _hasAccess.value = library.requestAccess()
            _accessRequested.value = false
            refresh()
        }
    }

    fun takenAt(id: String): Long? = byId[id]?.takenAtMillis

    suspend fun thumbnail(id: String, sizePx: Int): ImageBitmap? {
        val key = "$id@$sizePx"
        thumbCache[key]?.let { return it }
        val img = library.thumbnail(id, sizePx) ?: return null
        thumbCache[key] = img
        if (thumbCache.size > 400) thumbCache.remove(thumbCache.keys.first())
        return img
    }

    // ---- indexing ----

    /** Embeds every photo not handled yet, in batches saved as they finish (resumable). */
    fun startIndexing(onFinished: (() -> Unit)? = null) {
        if (_indexing.value || !_hasAccess.value) { onFinished?.invoke(); return }
        _indexing.value = true  // set before launching: a second tap can't start a second job
        indexJob = scope.launch {
            var worked = false
            try {
                refresh()
                val known = store.knownIds()
                val todo = _photos.value.filter { it.id !in known }.map { it.id }
                if (todo.isEmpty()) {
                    _status.value = "All photos embedded."
                    return@launch
                }
                worked = true
                platform.keepScreenOn(true)
                _status.value = "Embedding ${todo.size} photos…"
                val started = TimeSource.Monotonic.markNow()
                var done = 0
                for (batch in todo.chunked(16)) {
                    if (!isActive) break
                    val vectors = withContext(Dispatchers.Default) {
                        runCatching { embedder.embed(batch) }.getOrElse { List(batch.size) { null } }
                    }
                    val okIds = ArrayList<String>(); val okVecs = ArrayList<FloatArray>(); val bad = ArrayList<String>()
                    batch.forEachIndexed { k, id -> vectors[k]?.let { okIds += id; okVecs += it } ?: bad.add(id) }
                    withContext(Dispatchers.Default) {
                        store.append(okIds, okVecs)
                        store.markFailed(bad)
                    }
                    done += batch.size
                    _embedded.value += okIds.size
                    _failed.value += bad.size
                    _rate.value = done / maxOf(started.elapsedNow().inWholeMilliseconds / 1000.0, 0.001)
                }
                _status.value = "Done."
            } finally {
                _indexing.value = false
                if (worked) {
                    platform.keepScreenOn(false)
                    if (remaining > 0) platform.scheduleBackgroundIndexing()
                    regroup()
                }
                onFinished?.invoke()
            }
        }
    }

    fun stopIndexing() {
        indexJob?.cancel()
        _status.value = "Paused. Tap Embed to resume."
    }

    fun resetIndex() {
        stopIndexing()
        scope.launch {
            withContext(Dispatchers.Default) { store.reset() }
            _embedded.value = 0; _failed.value = 0; _groups.value = emptyList()
            _status.value = "Index cleared."
        }
    }

    // ---- grouping & search ----

    fun regroup() {
        groupJob?.cancel()
        val t = threshold.value
        val window = windowHours.value.takeIf { it > 0 }?.let { (it * 3_600_000).toLong() }
        val lib = byId
        _grouping.value = true
        groupJob = scope.launch {
            val result = withContext(Dispatchers.Default) {
                val snap = store.snapshot()
                val keep = snap.ids.indices.filter { snap.ids[it] in lib }
                val vecs = FloatArray(keep.size * EmbeddingStore.DIM)
                keep.forEachIndexed { k, i ->
                    snap.vectors.copyInto(vecs, k * EmbeddingStore.DIM, i * EmbeddingStore.DIM, (i + 1) * EmbeddingStore.DIM)
                }
                val ids = keep.map { snap.ids[it] }
                val dates = LongArray(ids.size) { lib[ids[it]]?.takenAtMillis ?: Long.MIN_VALUE }
                Similarity.groups(vecs, ids.size, dates, t, window).map { comp ->
                    val sorted = comp.sortedByDescending { dates[it] }.map { ids[it] }
                    PhotoGroup(sorted.first(), sorted)
                }
            }
            _groups.value = result
            _grouping.value = false
        }
    }

    /** Photos most similar to a library photo (excluding itself). */
    suspend fun similarTo(id: String, k: Int = 60): List<Match> {
        val snap = withContext(Dispatchers.Default) { store.snapshot() }
        val idx = snap.ids.indexOf(id)
        val query = if (idx >= 0) {
            snap.vectors.copyOfRange(idx * EmbeddingStore.DIM, (idx + 1) * EmbeddingStore.DIM)
        } else {
            withContext(Dispatchers.Default) { embedder.embed(listOf(id)).firstOrNull() } ?: return emptyList()
        }
        return search(snap, query, k + 1).filter { it.id != id }.take(k)
    }

    suspend fun similarToVector(vector: FloatArray, k: Int = 60): List<Match> {
        val snap = withContext(Dispatchers.Default) { store.snapshot() }
        return search(snap, vector, k)
    }

    private suspend fun search(snap: EmbeddingStore.Snapshot, query: FloatArray, k: Int): List<Match> {
        val lib = byId
        return withContext(Dispatchers.Default) {
            Similarity.nearest(query, snap.vectors, snap.size, k * 2)
                .map { Match(snap.ids[it.first], it.second) }
                .filter { it.id in lib }
                .take(k)
        }
    }

    fun showExternalQuery(query: ExternalQuery?) { _externalQuery.value = query }

    fun delete(ids: List<String>) {
        scope.launch {
            if (library.delete(ids)) { refresh(); regroup() }
            else _status.value = "Photos were not deleted."
        }
    }
}
