package com.simoneluconi.betterauto.mirror

import android.app.Activity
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

object MirrorLinkCapture {
    private val _phase = MutableStateFlow("idle")
    val phase: StateFlow<String> = _phase
    private val _frame = MutableStateFlow<Bitmap?>(null)
    val frame: StateFlow<Bitmap?> = _frame

    fun request(context: Context) {
        _phase.value = "requesting"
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
                "画面共有の許可画面を開けませんでした",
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

    internal fun active() { _phase.value = "active" }
    fun stop(context: Context) { context.startService(Intent(context, MirrorLinkCaptureService::class.java).setAction(MirrorLinkCaptureService.ACTION_STOP)) }
    internal fun stopped() { _phase.value = "stopped"; _frame.value = null }
    internal fun publish(bitmap: Bitmap) { _frame.value = bitmap }
}

class MirrorLinkPermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 23 && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO_PERMISSION)
        } else launchProjectionConsent()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_AUDIO_PERMISSION) launchProjectionConsent()
    }

    private fun launchProjectionConsent() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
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

    companion object { private const val REQUEST_CAPTURE = 4812; private const val REQUEST_AUDIO_PERMISSION = 4811 }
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

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == android.view.Display.DEFAULT_DISPLAY) {
                captureHandler?.post { resizeCaptureToCurrentDisplay() }
            }
        }
    }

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
            com.simoneluconi.betterauto.audio.CarAudio.setPlaybackProjection(projection)
            thread = HandlerThread("MirrorLinkFrames").also { it.start() }
            val handler = Handler(thread!!.looper)
            captureHandler = handler
            val metrics = currentDisplayMetrics()
            captureWidth = metrics.widthPixels
            captureHeight = metrics.heightPixels
            captureDensity = metrics.densityDpi
            reader = createImageReader(captureWidth, captureHeight, handler)
            projection!!.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopSelf() }
            }, handler)
            display = projection!!.createVirtualDisplay(
                "ALPICar-MirrorLink", captureWidth, captureHeight, captureDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, handler
            )
            (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
                .registerDisplayListener(displayListener, handler)
            MirrorLinkCapture.active()
        } catch (_: Exception) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
            .unregisterDisplayListener(displayListener)
        display?.release()
        display = null
        reader?.close()
        reader = null
        projection?.let { com.simoneluconi.betterauto.audio.CarAudio.setPlaybackProjection(null); it.stop() }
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

    private fun resizeCaptureToCurrentDisplay() {
        val activeDisplay = display ?: return
        val handler = captureHandler ?: return
        val metrics = currentDisplayMetrics()
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi
        if (width <= 0 || height <= 0 || density <= 0) return
        if (width == captureWidth && height == captureHeight && density == captureDensity) return

        // Rebind the surface at the new physical orientation instead of stretching
        // the old portrait/landscape buffer into the new display dimensions.
        val replacement = runCatching { createImageReader(width, height, handler) }.getOrNull() ?: return
        val previous = reader
        try {
            activeDisplay.resize(width, height, density)
            activeDisplay.setSurface(replacement.surface)
            reader = replacement
            captureWidth = width
            captureHeight = height
            captureDensity = density
            previous?.close()
        } catch (_: Exception) {
            replacement.close()
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Mirror Link", NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Mirror Link")
            .setContentText("スマートフォン画面を車載画面に表示中")
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_STOP = "com.simoneluconi.betterauto.mirror.STOP"
        const val EXTRA_RESULT_CODE = "mirror_result_code"
        const val EXTRA_RESULT_DATA = "mirror_result_data"
        private const val CHANNEL_ID = "mirror_link_capture"
        private const val NOTIFICATION_ID = 4813
    }
}
