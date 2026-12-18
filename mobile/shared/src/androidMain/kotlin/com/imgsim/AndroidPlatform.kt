package com.imgsim

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Things only an Activity can do (permission dialogs, delete confirmation, keeping the screen on). */
interface ActivityHooks {
    suspend fun requestPermissions(permissions: Array<String>)
    suspend fun confirmDelete(sender: IntentSender): Boolean
    fun keepScreenOn(on: Boolean)
}

/** Process-wide wiring for Android (the app UI and the background worker share one controller). */
object ImgSimAndroid {
    @Volatile var hooks: ActivityHooks? = null
    @Volatile private var controller: AppController? = null
    @Volatile private var embedder: OnnxEmbedder? = null

    fun embedder(context: Context): OnnxEmbedder =
        embedder ?: synchronized(this) { embedder ?: OnnxEmbedder(context.applicationContext).also { embedder = it } }

    fun controller(context: Context): AppController =
        controller ?: synchronized(this) {
            controller ?: run {
                val app = context.applicationContext
                AppController(AndroidPhotoLibrary(app), embedder(app), AndroidPlatform(app)).also { controller = it }
            }
        }

    /** Android share sheet: embed the shared image and show similar photos. */
    suspend fun queryFromSharedImage(context: Context, uri: Uri): ExternalQuery? = withContext(Dispatchers.Default) {
        runCatching {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longSide = max(info.size.width, info.size.height)
                if (longSide > 1024) decoder.setTargetSampleSize(longSide / 1024)
            }
            val vector = embedder(context).embedBitmaps(listOf(bitmap)).first()
            ExternalQuery(bitmap.asImageBitmap(), vector)
        }.getOrNull()
    }
}

class AndroidPlatform(private val context: Context) : PlatformServices {
    override val storageDir: String = File(context.filesDir, "ImgSim").absolutePath
    override fun keepScreenOn(on: Boolean) { ImgSimAndroid.hooks?.keepScreenOn(on) }
    override fun scheduleBackgroundIndexing() = IndexWorker.schedule(context)
}

class AndroidPhotoLibrary(private val context: Context) : PhotoLibrary {
    private fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    override fun hasAccess(): Boolean = when {
        Build.VERSION.SDK_INT >= 34 ->
            granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> granted(Manifest.permission.READ_MEDIA_IMAGES)
        else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    override suspend fun requestAccess(): Boolean {
        val perms = when {
            Build.VERSION.SDK_INT >= 34 ->
                arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        ImgSimAndroid.hooks?.requestPermissions(perms)
        return hasAccess()
    }

    override suspend fun photos(): List<Photo> = withContext(Dispatchers.IO) {
        val out = ArrayList<Photo>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_TAKEN, MediaStore.Images.Media.DATE_ADDED,
        )
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, null, null,
            "${MediaStore.Images.Media.DATE_TAKEN} DESC",
        )?.use { cur ->
            val idCol = cur.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val takenCol = cur.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
            val addedCol = cur.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            while (cur.moveToNext()) {
                val taken = cur.getLong(takenCol).takeIf { it > 0 } ?: cur.getLong(addedCol).takeIf { it > 0 }?.times(1000)
                out += Photo(cur.getLong(idCol).toString(), taken)
            }
        }
        out
    }

    override suspend fun thumbnail(id: String, sizePx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        loadThumbnail(context, id, sizePx)?.asImageBitmap()
    }

    override suspend fun delete(ids: List<String>): Boolean {
        val hooks = ImgSimAndroid.hooks ?: return false
        val uris = ids.map { photoUri(it) }
        val sender = MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender
        return hooks.confirmDelete(sender)
    }

    companion object {
        fun photoUri(id: String): Uri =
            ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toLong())

        fun loadThumbnail(context: Context, id: String, sizePx: Int): Bitmap? = runCatching {
            val bmp = context.contentResolver.loadThumbnail(photoUri(id), Size(sizePx, sizePx), null)
            if (bmp.config == Bitmap.Config.HARDWARE) bmp.copy(Bitmap.Config.ARGB_8888, false) else bmp
        }.getOrNull()
    }
}

/** DINOv2-small via ONNX Runtime. Same model and preprocessing as the Core ML version. */
class OnnxEmbedder(private val context: Context) : Embedder {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession by lazy {
        val model = context.assets.open("dinov2_small.onnx").use { it.readBytes() }
        val opts = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(4)
            try { addXnnpack(mapOf("intra_op_num_threads" to "4")) } catch (_: Exception) { /* CPU fallback */ }
        }
        env.createSession(model, opts)
    }

    override suspend fun embed(ids: List<String>): List<FloatArray?> = withContext(Dispatchers.Default) {
        val bitmaps = ids.map { AndroidPhotoLibrary.loadThumbnail(context, it, 256) }
        val ok = bitmaps.withIndex().filter { it.value != null }
        val result = arrayOfNulls<FloatArray>(ids.size)
        if (ok.isNotEmpty()) {
            embedBitmaps(ok.map { it.value!! }).forEachIndexed { k, v -> result[ok[k].index] = v }
        }
        result.toList()
    }

    fun embedBitmaps(bitmaps: List<Bitmap>): List<FloatArray> {
        val size = 224
        val plane = size * size
        val buffer = ByteBuffer.allocateDirect(bitmaps.size * 3 * plane * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val pixels = IntArray(plane)
        bitmaps.forEachIndexed { b, bmp ->
            centerCrop(bmp, size).getPixels(pixels, 0, size, 0, 0, size, size)
            val base = b * 3 * plane
            for (p in 0 until plane) {
                val c = pixels[p]
                buffer.put(base + p, ((c shr 16) and 0xff) / 255f)
                buffer.put(base + plane + p, ((c shr 8) and 0xff) / 255f)
                buffer.put(base + 2 * plane + p, (c and 0xff) / 255f)
            }
        }
        OnnxTensor.createTensor(env, buffer, longArrayOf(bitmaps.size.toLong(), 3, size.toLong(), size.toLong())).use { input ->
            session.run(mapOf("image" to input)).use { out ->
                @Suppress("UNCHECKED_CAST")
                val rows = out[0].value as Array<FloatArray>
                return rows.map { v ->
                    val n = sqrt(v.fold(0f) { s, x -> s + x * x })
                    if (n > 0f) FloatArray(v.size) { v[it] / n } else v
                }
            }
        }
    }

    /** Scale so the short side is `size`, then crop the center (like Core ML's centerCrop). */
    private fun centerCrop(src: Bitmap, size: Int): Bitmap {
        val scale = size.toFloat() / minOf(src.width, src.height)
        val w = max(size, (src.width * scale).roundToInt())
        val h = max(size, (src.height * scale).roundToInt())
        val scaled = Bitmap.createScaledBitmap(src, w, h, true)
        return Bitmap.createBitmap(scaled, (w - size) / 2, (h - size) / 2, size, size)
    }
}

/** Continues embedding in the background while the phone is charging. */
class IndexWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val controller = ImgSimAndroid.controller(applicationContext)
        val finished = CompletableDeferred<Unit>()
        withContext(Dispatchers.Main) { controller.startIndexing { finished.complete(Unit) } }
        try {
            finished.await()
        } catch (e: CancellationException) {
            withContext(NonCancellable + Dispatchers.Main) { controller.stopIndexing() }
            throw e
        }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<IndexWorker>()
                .setConstraints(Constraints.Builder().setRequiresCharging(true).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("imgsim-index", ExistingWorkPolicy.KEEP, request)
        }
    }
}
