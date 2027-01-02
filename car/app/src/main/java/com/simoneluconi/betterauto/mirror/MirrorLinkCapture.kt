package com.simoneluconi.betterauto.mirror

import android.app.Activity
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Shares one app window to the car. Android 14+ presents the platform app/window picker;
 * Android 17+ can restrict that picker to app windows only. No Shizuku or virtual-device
 * privilege is used by this path.
 */
object MirrorLinkCapture {
    private val _phase = MutableStateFlow("idle")
    val phase: StateFlow<String> = _phase
    private val _frame = MutableStateFlow<Bitmap?>(null)
    val frame: StateFlow<Bitmap?> = _frame
    private val _capturedVisible = MutableStateFlow(true)
    val capturedVisible: StateFlow<Boolean> = _capturedVisible

    fun request(context: Context) {
        _phase.value = "requesting"
        _capturedVisible.value = true
        _frame.value = null
        // Launch from the foreground UI Activity. Starting through applicationContext with
        // FLAG_ACTIVITY_NEW_TASK can be treated as a background activity launch when the
        // button was pressed on the projected car display, suppressing the system consent UI.
        val intent = Intent(context, MirrorLinkPermissionActivity::class.java)
        val activity = context.findActivity()
        try {
            if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
                activity.startActivity(intent)
            } else {
                context.applicationContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } catch (error: Exception) {
            _phase.value = "stopped"
            android.widget.Toast.makeText(
                context.applicationContext,
                "アプリ画面共有の許可画面を開けませんでした",
                android.widget.Toast.LENGTH_LONG
            ).show()
            android.util.Log.e("MirrorLinkCapture", "Failed to launch permission activity", error)
        }
    }

    private fun Context.findActivity(): Activity? {
        var current: Context = this
        while (current is android.content.ContextWrapper) {
            if (current is Activity) return current
            val next = current.baseContext
            if (next === current) break
            current = next
        }
        return current as? Activity
    }

    internal fun active() {
        _phase.value = "active"
        _capturedVisible.value = true
    }
    internal fun setCapturedVisible(visible: Boolean) { _capturedVisible.value = visible }
    fun stop(context: Context) {
        context.startService(Intent(context, MirrorLinkCaptureService::class.java).setAction(MirrorLinkCaptureService.ACTION_STOP))
    }
    internal fun stopped() {
        _phase.value = "stopped"
        _frame.value = null
        _capturedVisible.value = false
    }
    internal fun publish(bitmap: Bitmap) { _frame.value = bitmap }
}

class MirrorLinkPermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < 34) {
            android.widget.Toast.makeText(
                this,
                "アプリ単体の画面共有にはAndroid 14以降が必要です。スマホ全体のミラーリングは行いません。",
                android.widget.Toast.LENGTH_LONG
            ).show()
            MirrorLinkCapture.stopped()
            finish()
            return
        }
        showAppOnlyPrompt()
    }

    private fun showAppOnlyPrompt() {
        AlertDialog.Builder(this)
            .setTitle("moviLinkだけを車載画面に表示")
            .setMessage(
                "次のAndroid共有画面では「アプリ」または「アプリ画面」を選び、moviLinkを指定してください。\n\n" +
                    "「画面全体」は選択しません。スマホのホーム画面や通知は共有しません。"
            )
            .setPositiveButton("moviLinkを選択") { _, _ -> launchProjectionConsent() }
            .setNegativeButton("キャンセル") { _, _ ->
                MirrorLinkCapture.stopped()
                finish()
            }
            .setOnCancelListener {
                MirrorLinkCapture.stopped()
                finish()
            }
            .show()
    }

    private fun launchProjectionConsent() {
        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val consent = if (Build.VERSION.SDK_INT >= 37) {
                // Android 17+: remove full-display capture from the system picker altogether.
                val config = MediaProjectionConfig.Builder()
                    .setSourceEnabled(MediaProjectionConfig.PROJECTION_SOURCE_APP, true)
                    .setSourceEnabled(MediaProjectionConfig.PROJECTION_SOURCE_DISPLAY, false)
                    .setSourceEnabled(MediaProjectionConfig.PROJECTION_SOURCE_APP_CONTENT, false)
                    .setInitiallySelectedSource(MediaProjectionConfig.PROJECTION_SOURCE_APP)
                    .setRequesterHint("moviLinkアプリ画面のみを車載ディスプレイへ共有")
                    .build()
                manager.createScreenCaptureIntent(config)
            } else {
                // Android 14-16: the system picker offers app-window and full-display choices.
                // The in-app prompt explicitly instructs the user to choose moviLink only.
                manager.createScreenCaptureIntent()
            }
            @Suppress("DEPRECATION")
            startActivityForResult(consent, REQUEST_CAPTURE)
        } catch (error: Exception) {
            MirrorLinkCapture.stopped()
            android.widget.Toast.makeText(this, "アプリ画面共有を開始できませんでした", android.widget.Toast.LENGTH_LONG).show()
            android.util.Log.e("MirrorLinkCapture", "Could not open app-share consent", error)
            finish()
        }
    }

    @Deprecated("Deprecated in Android; retained for the system capture consent result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CAPTURE && resultCode == RESULT_OK && data != null) {
            val service = Intent(this, MirrorLinkCaptureService::class.java)
                .putExtra(MirrorLinkCaptureService.EXTRA_RESULT_CODE, resultCode)
                .putExtra(MirrorLinkCaptureService.EXTRA_RESULT_DATA, data)
            ContextCompat.startForegroundService(this, service)
        } else {
            MirrorLinkCapture.stopped()
        }
        finish()
    }

    companion object { private const val REQUEST_CAPTURE = 4812 }
}

class MirrorLinkCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var lastFrameAt = 0L
    private var captureWidth = 0
    private var captureHeight = 0
    private var captureDensity = 0
    private var captureHandler: Handler? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val notification = notification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else startForeground(NOTIFICATION_ID, notification)

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
            else intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        if (data == null || resultCode != Activity.RESULT_OK) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            projection = manager.getMediaProjection(resultCode, data)
            thread = HandlerThread("BetterAuto-AppShareFrames").also { it.start() }
            val handler = Handler(thread!!.looper)
            captureHandler = handler
            val metrics = currentDisplayMetrics()
            captureWidth = metrics.widthPixels.coerceAtLeast(1)
            captureHeight = metrics.heightPixels.coerceAtLeast(1)
            captureDensity = metrics.densityDpi.coerceAtLeast(1)
            reader = createImageReader(captureWidth, captureHeight, handler)

            projection!!.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopSelf() }

                override fun onCapturedContentResize(width: Int, height: Int) {
                    if (Build.VERSION.SDK_INT >= 34 && width > 0 && height > 0) {
                        captureHandler?.post { resizeCapture(width, height, captureDensity) }
                    }
                }

                override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
                    MirrorLinkCapture.setCapturedVisible(isVisible)
                }
            }, handler)

            display = projection!!.createVirtualDisplay(
                "BetterAuto-AppShare", captureWidth, captureHeight, captureDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, handler
            )
            MirrorLinkCapture.active()
        } catch (error: Exception) {
            android.util.Log.e("MirrorLinkCapture", "App-only capture setup failed", error)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        display?.release()
        display = null
        reader?.close()
        reader = null
        projection?.let { it.stop() }
        projection = null
        captureHandler = null
        captureWidth = 0
        captureHeight = 0
        captureDensity = 0
        thread?.quitSafely()
        thread = null
        MirrorLinkCapture.stopped()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun currentDisplayMetrics(): DisplayMetrics = DisplayMetrics().also { metrics ->
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
    }

    private fun createImageReader(width: Int, height: Int, handler: Handler): ImageReader =
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).also { target ->
            target.setOnImageAvailableListener({ source ->
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastFrameAt < 90L) {
                    source.acquireLatestImage()?.close()
                    return@setOnImageAvailableListener
                }
                lastFrameAt = now
                val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val plane = image.planes[0]
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val paddedWidth = rowStride / pixelStride
                    val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
                    padded.copyPixelsFromBuffer(plane.buffer)
                    val frame = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
                    padded.recycle()
                    MirrorLinkCapture.publish(frame)
                } catch (_: Exception) {
                } finally {
                    image.close()
                }
            }, handler)
        }

    /**
     * A selected app window may be portrait or use a size different from the phone display.
     * Resize both the ImageReader surface and VirtualDisplay to the exact captured region so
     * the car shows the app's own aspect ratio without display-sized letterboxing.
     */
    private fun resizeCapture(width: Int, height: Int, density: Int) {
        val activeDisplay = display ?: return
        val handler = captureHandler ?: return
        val safeDensity = density.coerceAtLeast(1)
        if (width == captureWidth && height == captureHeight && safeDensity == captureDensity) return

        val replacement = runCatching { createImageReader(width, height, handler) }.getOrNull() ?: return
        val previous = reader
        try {
            activeDisplay.resize(width, height, safeDensity)
            activeDisplay.setSurface(replacement.surface)
            reader = replacement
            captureWidth = width
            captureHeight = height
            captureDensity = safeDensity
            lastFrameAt = 0L
            previous?.close()
            android.util.Log.i("MirrorLinkCapture", "Resized shared app surface to ${width}x${height}")
        } catch (error: Exception) {
            replacement.close()
            android.util.Log.e("MirrorLinkCapture", "Could not resize app-share surface", error)
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "アプリ画面共有", NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("BetterAuto アプリ画面共有")
            .setContentText("選択したアプリの画面を車載ディスプレイに表示中")
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_STOP = "com.simoneluconi.betterauto.mirror.STOP"
        const val EXTRA_RESULT_CODE = "mirror_result_code"
        const val EXTRA_RESULT_DATA = "mirror_result_data"
        private const val CHANNEL_ID = "betterauto_app_window_share"
        private const val NOTIFICATION_ID = 4813
    }
}
