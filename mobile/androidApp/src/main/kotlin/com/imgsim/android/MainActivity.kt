package com.imgsim.android

import android.app.Activity
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.imgsim.ActivityHooks
import com.imgsim.ImgSimAndroid
import com.imgsim.ui.App
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity(), ActivityHooks {
    private var permissionResult: CompletableDeferred<Unit>? = null
    private var deleteResult: CompletableDeferred<Boolean>? = null

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissionResult?.complete(Unit) }
    private val deleteLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            deleteResult?.complete(it.resultCode == Activity.RESULT_OK)
        }

    private val controller by lazy { ImgSimAndroid.controller(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ImgSimAndroid.hooks = this
        setContent { App(controller) }
        handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    override fun onResume() {
        super.onResume()
        ImgSimAndroid.hooks = this
        if (!controller.indexing.value) lifecycleScope.launch { controller.refresh() }
    }

    override fun onDestroy() {
        if (ImgSimAndroid.hooks === this) ImgSimAndroid.hooks = null
        super.onDestroy()
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val uri: Uri = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)) ?: return
        lifecycleScope.launch {
            ImgSimAndroid.queryFromSharedImage(this@MainActivity, uri)?.let { controller.showExternalQuery(it) }
        }
    }

    // ---- ActivityHooks ----

    override suspend fun requestPermissions(permissions: Array<String>) {
        val done = CompletableDeferred<Unit>().also { permissionResult = it }
        permissionLauncher.launch(permissions)
        done.await()
    }

    override suspend fun confirmDelete(sender: IntentSender): Boolean {
        val done = CompletableDeferred<Boolean>().also { deleteResult = it }
        deleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
        return done.await()
    }

    override fun keepScreenOn(on: Boolean) {
        runOnUiThread {
            if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}
