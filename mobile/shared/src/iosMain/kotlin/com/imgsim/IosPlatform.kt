package com.imgsim

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.ComposeUIViewController
import com.imgsim.ui.App
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import org.jetbrains.skia.Image
import platform.Foundation.NSData
import platform.UIKit.UIViewController
import platform.posix.memcpy
import kotlin.coroutines.resume

/**
 * Implemented in Swift (SwiftBridge.swift): PhotoKit, Core ML and the App Group location.
 * Keeps the proven Swift code for the Apple-only parts; everything else is shared Kotlin.
 */
interface IosBridge {
    fun hasPhotoAccess(): Boolean
    fun requestPhotoAccess(done: (Boolean) -> Unit)

    /** ids newest first; `takenAt` = one Float64 (seconds since 1970, or -1) per id. */
    fun listPhotos(done: (ids: List<String>, takenAt: NSData) -> Unit)

    /** JPEG data of a thumbnail whose short side is about sizePx; empty if unavailable. */
    fun thumbnail(id: String, sizePx: Int, done: (NSData) -> Unit)

    /** One NSData of 384 Float32 per id (unit length); empty NSData where the photo couldn't be loaded. */
    fun embed(ids: List<String>, done: (List<NSData>) -> Unit)

    fun deletePhotos(ids: List<String>, done: (Boolean) -> Unit)

    fun storageDirectory(): String
    fun keepScreenOn(on: Boolean)
    fun scheduleBackgroundIndexing()
}

@OptIn(ExperimentalForeignApi::class)
internal fun NSData.toByteArray(): ByteArray {
    val n = length.toInt()
    val out = ByteArray(n)
    if (n > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

@OptIn(ExperimentalForeignApi::class)
internal fun NSData.toFloatArray(): FloatArray {
    val n = (length / 4u).toInt()
    val out = FloatArray(n)
    if (n > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

@OptIn(ExperimentalForeignApi::class)
internal fun NSData.toDoubleArray(): DoubleArray {
    val n = (length / 8u).toInt()
    val out = DoubleArray(n)
    if (n > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

private class IosPhotoLibrary(private val bridge: IosBridge) : PhotoLibrary {
    override fun hasAccess() = bridge.hasPhotoAccess()

    override suspend fun requestAccess(): Boolean = suspendCancellableCoroutine { cont ->
        bridge.requestPhotoAccess { cont.resume(it) }
    }

    override suspend fun photos(): List<Photo> = suspendCancellableCoroutine { cont ->
        bridge.listPhotos { ids, takenAt ->
            val dates = takenAt.toDoubleArray()
            cont.resume(ids.mapIndexed { i, id ->
                Photo(id, dates.getOrNull(i)?.takeIf { it >= 0 }?.let { (it * 1000).toLong() })
            })
        }
    }

    override suspend fun thumbnail(id: String, sizePx: Int): ImageBitmap? {
        val data: NSData = suspendCancellableCoroutine { cont -> bridge.thumbnail(id, sizePx) { cont.resume(it) } }
        if (data.length.toInt() == 0) return null
        return runCatching { Image.makeFromEncoded(data.toByteArray()).toComposeImageBitmap() }.getOrNull()
    }

    override suspend fun delete(ids: List<String>): Boolean = suspendCancellableCoroutine { cont ->
        bridge.deletePhotos(ids) { cont.resume(it) }
    }
}

private class IosEmbedder(private val bridge: IosBridge) : Embedder {
    override suspend fun embed(ids: List<String>): List<FloatArray?> = suspendCancellableCoroutine { cont ->
        bridge.embed(ids) { list ->
            cont.resume(list.map { d -> d.toFloatArray().takeIf { it.size == EmbeddingStore.DIM } })
        }
    }
}

private class IosServices(private val bridge: IosBridge) : PlatformServices {
    override val storageDir: String = bridge.storageDirectory()
    override fun keepScreenOn(on: Boolean) = bridge.keepScreenOn(on)
    override fun scheduleBackgroundIndexing() = bridge.scheduleBackgroundIndexing()
}

/** Entry point used from Swift: `IosApp.shared.setup(bridge:)`, then `MainViewControllerKt.MainViewController()`. */
object IosApp {
    private var controller: AppController? = null

    fun setup(bridge: IosBridge) {
        if (controller == null) controller = AppController(IosPhotoLibrary(bridge), IosEmbedder(bridge), IosServices(bridge))
    }

    /** For the BGProcessingTask: embed what's left, then call onFinished. */
    fun startIndexing(onFinished: () -> Unit) = controller?.startIndexing(onFinished) ?: onFinished()
    fun stopIndexing() { controller?.stopIndexing() }
    fun remaining(): Int = controller?.remaining ?: 0

    /** App came to the foreground: pick up new/deleted photos (unless embedding right now). */
    fun refresh() {
        val c = controller ?: return
        if (!c.indexing.value) c.refreshAsync()
    }

    internal fun requireController() = checkNotNull(controller) { "IosApp.setup(bridge:) was not called" }
}

fun MainViewController(): UIViewController = ComposeUIViewController { App(IosApp.requireController()) }
