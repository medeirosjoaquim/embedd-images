package com.imgsim

import androidx.compose.ui.graphics.ImageBitmap

/** A photo in the device library. `id` is the platform identifier (PHAsset localIdentifier / MediaStore _ID). */
data class Photo(val id: String, val takenAtMillis: Long?)

data class PhotoGroup(val id: String, val photoIds: List<String>)

data class Match(val id: String, val score: Float)

/** Photo library access, implemented per platform (PhotoKit on iOS, MediaStore on Android). */
interface PhotoLibrary {
    fun hasAccess(): Boolean

    /** Shows the system permission prompt if needed. Returns whether access was granted. */
    suspend fun requestAccess(): Boolean

    /** All photos, newest first. */
    suspend fun photos(): List<Photo>

    /** Square-ish thumbnail whose short side is about `sizePx`, or null if unavailable. */
    suspend fun thumbnail(id: String, sizePx: Int): ImageBitmap?

    /** Asks the system to delete the photos (the OS shows its own confirmation). */
    suspend fun delete(ids: List<String>): Boolean
}

/** DINOv2-small on-device (Core ML on iOS, ONNX Runtime on Android). */
interface Embedder {
    /** Unit-length 384-d embeddings for the given photos; null where the photo couldn't be loaded. */
    suspend fun embed(ids: List<String>): List<FloatArray?>
}

/** Small platform services the shared code needs. */
interface PlatformServices {
    /** Directory for the embedding store (an App Group container on iOS, shared with the share extension). */
    val storageDir: String

    fun keepScreenOn(on: Boolean)

    /** Ask the OS to continue embedding later (e.g. overnight while charging). */
    fun scheduleBackgroundIndexing()
}
