package com.simoneluconi.betterauto.mirror

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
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
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Streams one user-selected app window from the phone to BetterAuto's Android Auto presentation.
 * It never falls back to capturing the whole phone display.
 */
object MirrorLinkCapture {
    const val MOVILINK_PACKAGE = "jp.co.toyotaconnected.tlbsapp"
    private const val EXTRA_PACKAGE = "mirror_target_package"
    private const val EXTRA_LABEL = "mirror_target_label"
    private const val PERMISSION_PENDING_INTENT = 4814

    private val _phase = MutableStateFlow("idle")
    val phase: StateFlow<String> = _phase
    private val _frame = MutableStateFlow<Bitmap?>(null)
    val frame: StateFlow<Bitmap?> = _frame
    private val _contentVisible = MutableStateFlow(true)
    val contentVisible: StateFlow<Boolean> = _contentVisible
    private val _targetLabel = MutableStateFlow("moviLink")
    val targetLabel: StateFlow<String> = _targetLabel

    @Volatile private var selectedPackage: String = MOVILINK_PACKAGE
    @Volatile private var selectedLabel: String = "moviLink"

    fun request(context: Context, packageName: String = selectedPackage, label: String = selectedLabel) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            _phase.value = "unsupported"
            android.widget.Toast.makeText(context.applicationContext,
                "アプリ単体共有にはAndroid 14以降が必要です。全画面共有には切り替えません。",
                android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val launchIntent = runCatching { context.packageManager.getLaunchIntentForPackage(packageName) }.getOrNull()
        if (launchIntent == null) {
            _phase.value = "not_installed"
            android.widget.Toast.makeText(context.applicationContext,
                "$label がスマートフォンにインストールされていません。先にスマートフォンへインストールしてください。",
                android.widget.Toast.LENGTH_LONG).show()
            return
        }
        selectedPackage = packageName
        selectedLabel = label
        _targetLabel.value = label
        _phase.value = "requesting"
        // This UI is launched from BetterAuto's car-side Presentation. Build the capture-permission
        // activity from the process application context and explicitly target the phone's default
        // display, not the secondary Android Auto display.
        val appContext = context.applicationContext
        val intent = Intent(appContext, MirrorLinkPermissionActivity::class.java).apply {
            putExtra(EXTRA_PACKAGE, packageName)
            putExtra(EXTRA_LABEL, label)
        }
        try {
            // Android's app selector is populated from recent tasks. Open the requested app first so
            // it is offered as a capture target. Keep the consent launch tied to this user action.
            // Android 16 (API 36) also requires an explicit, preferably visible-only BAL opt-in.
            val startMode = if (Build.VERSION.SDK_INT >= 36) {
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
            } else {
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
            }
            val creatorOptions = ActivityOptions.makeBasic().apply {
                setLaunchDisplayId(Display.DEFAULT_DISPLAY)
                setPendingIntentCreatorBackgroundActivityStartMode(startMode)
            }
            val permissionPendingIntent = PendingIntent.getActivity(
                appContext,
                PERMISSION_PENDING_INTENT,
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                creatorOptions.toBundle(),
            )
            appContext.startActivity(
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            )
            Handler(Looper.getMainLooper()).postDelayed({
                val senderOptions = ActivityOptions.makeBasic().apply {
                    setLaunchDisplayId(Display.DEFAULT_DISPLAY)
                    setPendingIntentBackgroundActivityStartMode(startMode)
                }
                try {
                    permissionPendingIntent.send(
                        appContext, 0, null, null, null, null, senderOptions.toBundle()
                    )
                } catch (error: Exception) {
                    _phase.value = "stopped"
                    android.widget.Toast.makeText(appContext,
                        "アプリ単体共有の許可画面を開けませんでした", android.widget.Toast.LENGTH_LONG).show()
                    android.util.Log.e("MoviLinkAppCapture", "Failed to launch app-only consent", error)
                }
            }, 1200L)
        } catch (error: Exception) {
            _phase.value = "stopped"
            android.widget.Toast.makeText(appContext,
                "$label をスマートフォンで起動できませんでした", android.widget.Toast.LENGTH_LONG).show()
            android.util.Log.e("MoviLinkAppCapture", "Failed to launch target app or prepare consent", error)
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

    internal fun active() { _phase.value = "active"; _contentVisible.value = true }
    fun stop(context: Context) {
        context.startService(Intent(context, MirrorLinkCaptureService::class.java).setAction(MirrorLinkCaptureService.ACTION_STOP))
    }
    internal fun stopped() { _phase.value = "stopped"; _frame.value = null; _contentVisible.value = false }
    internal fun setContentVisible(visible: Boolean) { _contentVisible.value = visible }
    internal fun publish(bitmap: Bitmap) { _frame.value = bitmap }
    internal fun packageExtra() = EXTRA_PACKAGE
    internal fun labelExtra() = EXTRA_LABEL
}

class MirrorLinkPermissionActivity : Activity() {
    private var targetPackage = MirrorLinkCapture.MOVILINK_PACKAGE
    private var targetLabel = "moviLink"

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        targetPackage = intent.getStringExtra(MirrorLinkCapture.packageExtra()) ?: MirrorLinkCapture.MOVILINK_PACKAGE
        targetLabel = intent.getStringExtra(MirrorLinkCapture.labelExtra()) ?: "moviLink"
        showAppOnlyPrompt()
    }

    private fun showAppOnlyPrompt() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            MirrorLinkCapture.stopped()
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("$targetLabel だけを車載画面に表示")
            .setMessage(if (Build.VERSION.SDK_INT >= 37) {
                "次のAndroid確認画面では、共有対象をアプリ画面だけに制限します。スマートフォン全体は共有されません。"
            } else {
                "次のAndroid確認画面で「アプリ」を選び、$targetLabel を選択してください。「画面全体」は選ばないでください。"
            })
            .setPositiveButton("アプリだけを共有") { _, _ -> launchProjectionConsent() }
            .setNegativeButton("キャンセル") { _, _ -> MirrorLinkCapture.stopped(); finish() }
            .setOnCancelListener { MirrorLinkCapture.stopped(); finish() }
            .show()
    }

    private fun launchProjectionConsent() {
        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val captureIntent = when {
                Build.VERSION.SDK_INT >= 37 -> {
                    val config = MediaProjectionConfig.Builder()
                        .setSourceEnabled(MediaProjectionConfig.PROJECTION_SOURCE_APP, true)
                        .setSourceEnabled(MediaProjectionConfig.PROJECTION_SOURCE_DISPLAY, false)
                        .setSourceEnabled(MediaProjectionConfig.PROJECTION_SOURCE_APP_CONTENT, false)
                        .setInitiallySelectedSource(MediaProjectionConfig.PROJECTION_SOURCE_APP)
                        .setRequesterHint(targetLabel)
                        .build()
                    manager.createScreenCaptureIntent(config)
                }
                Build.VERSION.SDK_INT >= 34 -> manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForUserChoice())
                else -> throw UnsupportedOperationException("App-only capture is not available")
            }
            @Suppress("DEPRECATION")
            startActivityForResult(captureIntent, REQUEST_CAPTURE)
        } catch (error: Exception) {
            android.util.Log.e("MoviLinkAppCapture", "Could not start app-only consent", error)
            android.widget.Toast.makeText(this, "アプリ単体共有を開始できませんでした", android.widget.Toast.LENGTH_LONG).show()
            MirrorLinkCapture.stopped()
            finish()
        }
    }

    @Deprecated("Deprecated in Android; retained for the MediaProjection system consent result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CAPTURE && resultCode == RESULT_OK && data != null) {
            try {
                ContextCompat.startForegroundService(this, Intent(this, MirrorLinkCaptureService::class.java)
                    .putExtra(MirrorLinkCaptureService.EXTRA_RESULT_CODE, resultCode)
                    .putExtra(MirrorLinkCaptureService.EXTRA_RESULT_DATA, data))
            } catch (error: Exception) {
                android.util.Log.e("MoviLinkAppCapture", "Could not start app capture service", error)
                MirrorLinkCapture.stopped()
            }
        } else MirrorLinkCapture.stopped()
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

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val notification = notification()
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(NOTIFICATION_ID, notification)

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
            else intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        if (data == null || resultCode != Activity.RESULT_OK) { stopSelf(); return START_NOT_STICKY }

        try {
            projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(resultCode, data)
            thread = HandlerThread("MoviLinkAppFrames").also { it.start() }
            val handler = Handler(thread!!.looper)
            val metrics = currentDisplayMetrics()
            captureWidth = metrics.widthPixels
            captureHeight = metrics.heightPixels
            captureDensity = metrics.densityDpi
            reader = createImageReader(captureWidth, captureHeight, handler)
            projection!!.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { MirrorLinkCapture.stopped(); stopSelf() }
                override fun onCapturedContentResize(width: Int, height: Int) { handler.post { resizeCapture(width, height) } }
                override fun onCapturedContentVisibilityChanged(isVisible: Boolean) { MirrorLinkCapture.setContentVisible(isVisible) }
            }, handler)
            display = projection!!.createVirtualDisplay(
                "BetterAuto-AppOnly", captureWidth, captureHeight, captureDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, handler
            )
            MirrorLinkCapture.active()
        } catch (error: Exception) {
            android.util.Log.e("MoviLinkAppCapture", "App-only projection failed", error)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        display?.release()
        display = null
        reader?.close()
        reader = null
        projection?.let { runCatching { it.stop() } }
        projection = null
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

    private fun createImageReader(width: Int, height: Int, handler: Handler) =
        ImageReader.newInstance(width.coerceAtLeast(1), height.coerceAtLeast(1), PixelFormat.RGBA_8888, 3).also { target ->
            target.setOnImageAvailableListener({ source ->
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastFrameAt < FRAME_INTERVAL_MS) {
                    source.acquireLatestImage()?.close()
                    return@setOnImageAvailableListener
                }
                lastFrameAt = now
                val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val plane = image.planes[0]
                    val pixelStride = plane.pixelStride
                    val paddedWidth = plane.rowStride / pixelStride
                    val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
                    padded.copyPixelsFromBuffer(plane.buffer)
                    val frame = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
                    padded.recycle()
                    MirrorLinkCapture.publish(frame)
                } catch (error: Exception) {
                    android.util.Log.w("MoviLinkAppCapture", "Could not convert app frame", error)
                } finally { image.close() }
            }, handler)
        }

    private fun resizeCapture(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val active = display ?: return
        val handler = thread?.looper?.let(::Handler) ?: return
        if (width == captureWidth && height == captureHeight) return
        val replacement = runCatching { createImageReader(width, height, handler) }.getOrNull() ?: return
        val previous = reader
        try {
            active.resize(width, height, captureDensity)
            active.setSurface(replacement.surface)
            reader = replacement
            captureWidth = width
            captureHeight = height
            previous?.close()
        } catch (error: Exception) {
            replacement.close()
            android.util.Log.w("MoviLinkAppCapture", "Could not resize captured app surface", error)
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "moviLink アプリ画面共有", NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("moviLink アプリ画面共有")
            .setContentText("選択したアプリの画面だけを車載ディスプレイに表示中")
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_STOP = "com.simoneluconi.betterauto.mirror.STOP"
        const val EXTRA_RESULT_CODE = "mirror_result_code"
        const val EXTRA_RESULT_DATA = "mirror_result_data"
        private const val CHANNEL_ID = "mirror_link_capture"
        private const val NOTIFICATION_ID = 4813
        private const val FRAME_INTERVAL_MS = 50L
    }
}
