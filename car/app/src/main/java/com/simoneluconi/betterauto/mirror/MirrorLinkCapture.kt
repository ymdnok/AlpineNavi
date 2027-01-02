package com.simoneluconi.betterauto.mirror

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.audio.CarAudio
import com.simoneluconi.betterauto.audio.PlaybackAudioCaptureService
import com.simoneluconi.betterauto.audio.PlaybackCapturePermission

private const val MIVILINK_SHARE_PERMISSION_NOTIFICATION_ID = 4819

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
        // Android permits one active MediaProjection session on the device. Stop the
        // audio-only session first; the screen-share token below will also feed AudioRecord.
        val appContext = context.applicationContext
        // Reserve the screen-share consent flow, but keep the existing audio projection alive
        // until the user actually approves the replacement capture session.
        PlaybackCapturePermission.pauseForScreenShare(appContext)
        CarAudio.reserveProjectionHandoff()
        val intent = Intent(appContext, MirrorLinkPermissionActivity::class.java).apply {
            putExtra(EXTRA_PACKAGE, packageName)
            putExtra(EXTRA_LABEL, label)
        }
        try {
            // Keep the selected app recent before opening the system's app-only share picker.
            // The phone is switched to moviLink, while the consent activity must appear on its
            // default display. This launch is directly caused by a tap on the connected car UI;
            // API 36's companion-device flow needs the explicitly delegated BAL exception.
            val startMode = if (Build.VERSION.SDK_INT >= 36) {
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
            } else {
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
            }
            val creatorOptions = ActivityOptions.makeBasic().apply {
                setLaunchDisplayId(Display.DEFAULT_DISPLAY)
                setPendingIntentCreatorBackgroundActivityStartMode(startMode)
            }
            val targetPendingIntent = PendingIntent.getActivity(
                appContext,
                PERMISSION_PENDING_INTENT + 1,
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                creatorOptions.toBundle(),
            )
            val permissionPendingIntent = PendingIntent.getActivity(
                appContext,
                PERMISSION_PENDING_INTENT,
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                creatorOptions.toBundle(),
            )
            val senderOptions = ActivityOptions.makeBasic().apply {
                setLaunchDisplayId(Display.DEFAULT_DISPLAY)
                setPendingIntentBackgroundActivityStartMode(startMode)
            }
            // Try to foreground moviLink. Even if this launch is blocked, still let the
            // driver open the system capture picker from a notification tap.
            runCatching {
                targetPendingIntent.send(appContext, 0, null, null, null, null, senderOptions.toBundle())
                EventLog.log("moviLink: target app PendingIntent sent to phone display")
            }.onFailure {
                EventLog.log("moviLink: target app launch was blocked; app-only picker will still be offered: $it")
            }
            Handler(Looper.getMainLooper()).postDelayed({
                try {
                    val channelId = "moviLink_screen_share_permission"
                    val manager = appContext.getSystemService(NotificationManager::class.java)
                    manager.createNotificationChannel(
                        NotificationChannel(
                            channelId,
                            "moviLink 画面共有",
                            NotificationManager.IMPORTANCE_HIGH,
                        ).apply {
                            description = "BetterAutoの地図部分にmoviLinkを表示するための画面共有許可"
                            setShowBadge(false)
                        }
                    )
                    val notificationAllowed =
                        manager.areNotificationsEnabled() &&
                            (Build.VERSION.SDK_INT < 33 ||
                                appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
                    if (notificationAllowed) {
                        val notification = Notification.Builder(appContext, channelId)
                            .setSmallIcon(android.R.drawable.ic_menu_view)
                            .setContentTitle("moviLinkをBetterAutoの地図に表示")
                            .setContentText("タップしてAndroidの画面共有許可を開いてください")
                            .setContentIntent(permissionPendingIntent)
                            .addAction(android.R.drawable.ic_menu_view, "画面共有を許可", permissionPendingIntent)
                            .setCategory(Notification.CATEGORY_EVENT)
                            .setPriority(Notification.PRIORITY_HIGH)
                            .setAutoCancel(true)
                            .setOnlyAlertOnce(false)
                            .setTimeoutAfter(180_000L)
                            .build()
                        manager.notify(MIVILINK_SHARE_PERMISSION_NOTIFICATION_ID, notification)
                        _phase.value = "waiting_for_user"
                        EventLog.log("moviLink: posted a phone notification; waiting for user tap to open Android's native capture picker")
                        Handler(Looper.getMainLooper()).postDelayed({
                            if (_phase.value == "waiting_for_user") {
                                manager.cancel(MIVILINK_SHARE_PERMISSION_NOTIFICATION_ID)
                                PlaybackCapturePermission.finishScreenShareHandoff()
                                CarAudio.finishProjectionHandoff()
                                _phase.value = "stopped"
                                EventLog.log("moviLink: screen-share notification expired; restored the normal audio-consent flow")
                            }
                        }, 180_000L)
                    } else {
                        permissionPendingIntent.send(appContext, 0, null, null, null, null, senderOptions.toBundle())
                        EventLog.log("moviLink: notification unavailable; tried delegated consent launch as fallback")
                    }
                } catch (error: Exception) {
                    PlaybackCapturePermission.finishScreenShareHandoff()
                    _phase.value = "stopped"
                    android.widget.Toast.makeText(appContext,
                        "スマホ側で画面共有の通知を表示できませんでした", android.widget.Toast.LENGTH_LONG).show()
                    EventLog.log("moviLink: could not offer consent notification: $error")
                    android.util.Log.e("MoviLinkAppCapture", "Failed to offer app-only consent", error)
                }
            }, 900L)
        } catch (error: Exception) {
            PlaybackCapturePermission.finishScreenShareHandoff()
            CarAudio.finishProjectionHandoff()
            _phase.value = "stopped"
            android.widget.Toast.makeText(appContext,
                "$label をスマートフォンで起動できませんでした", android.widget.Toast.LENGTH_LONG).show()
            EventLog.log("moviLink: target app or consent preparation failed: $error")
            android.util.Log.e("MoviLinkAppCapture", "Failed to launch target app or prepare consent", error)
        }
    }

    internal fun permissionPromptStarted() { _phase.value = "permission_prompt" }
    internal fun active() { _phase.value = "active"; _contentVisible.value = true }
    fun stop(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java).cancel(MIVILINK_SHARE_PERMISSION_NOTIFICATION_ID)
        }
        PlaybackCapturePermission.finishScreenShareHandoff()
        CarAudio.finishProjectionHandoff()
        context.startService(Intent(context, MirrorLinkCaptureService::class.java).setAction(MirrorLinkCaptureService.ACTION_STOP))
        if (_phase.value != "active") stopped()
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
        MirrorLinkCapture.permissionPromptStarted()
        EventLog.log("moviLink: displaying Android's native app-only capture permission on the phone")
        launchProjectionConsent()
    }

    private fun launchProjectionConsent() {
        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val captureIntent = when {
                Build.VERSION.SDK_INT >= 37 -> {
                    // Android 17+: disable whole-display capture at the system picker itself.
                    val config = MediaProjectionConfig.Builder()
                        .setSourceEnabled(MediaProjectionConfig.PROJECTION_SOURCE_APP, true)
                        .setSourceEnabled(MediaProjectionConfig.PROJECTION_SOURCE_DISPLAY, false)
                        .setSourceEnabled(MediaProjectionConfig.PROJECTION_SOURCE_APP_CONTENT, false)
                        .setInitiallySelectedSource(MediaProjectionConfig.PROJECTION_SOURCE_APP)
                        .setRequesterHint(targetLabel)
                        .build()
                    manager.createScreenCaptureIntent(config)
                }
                Build.VERSION.SDK_INT >= 34 -> {
                    // Android 14–16: the native picker offers app or display; the user must choose moviLink.
                    manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForUserChoice())
                }
                else -> throw UnsupportedOperationException("App-only capture is not available")
            }
            EventLog.log("moviLink: invoking MediaProjectionManager consent UI")
            @Suppress("DEPRECATION")
            startActivityForResult(captureIntent, REQUEST_CAPTURE)
        } catch (error: Exception) {
            EventLog.log("moviLink: could not start app-only consent: $error")
            android.widget.Toast.makeText(this, "スマホ側の画面共有許可を開けませんでした", android.widget.Toast.LENGTH_LONG).show()
            PlaybackCapturePermission.finishScreenShareHandoff()
            CarAudio.finishProjectionHandoff()
            MirrorLinkCapture.stopped()
            finish()
        }
    }

    @Deprecated("Deprecated in Android; retained for the MediaProjection system consent result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CAPTURE) return
        if (resultCode == RESULT_OK && data != null) {
            try {
                // Switch projections only after the user has accepted the new screen-capture request.
                CarAudio.prepareForScreenShare()
                PlaybackAudioCaptureService.stopForScreenShare(applicationContext)
                getSystemService(NotificationManager::class.java).cancel(MIVILINK_SHARE_PERMISSION_NOTIFICATION_ID)
                PlaybackCapturePermission.finishScreenShareHandoff()
                ContextCompat.startForegroundService(this, Intent(this, MirrorLinkCaptureService::class.java)
                    .putExtra(MirrorLinkCaptureService.EXTRA_RESULT_CODE, resultCode)
                    .putExtra(MirrorLinkCaptureService.EXTRA_RESULT_DATA, data))
                EventLog.log("moviLink: native screen-share permission accepted; starting shared video/audio session")
            } catch (error: Exception) {
                EventLog.log("moviLink: could not start app capture service: $error")
                PlaybackCapturePermission.finishScreenShareHandoff()
                CarAudio.finishProjectionHandoff()
                MirrorLinkCapture.stopped()
            }
        } else {
            EventLog.log("moviLink: native screen-share permission declined")
            getSystemService(NotificationManager::class.java).cancel(MIVILINK_SHARE_PERMISSION_NOTIFICATION_ID)
            PlaybackCapturePermission.finishScreenShareHandoff()
            CarAudio.finishProjectionHandoff()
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
        if (data == null || resultCode != Activity.RESULT_OK) {
            PlaybackCapturePermission.finishScreenShareHandoff()
            CarAudio.finishProjectionHandoff()
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            // This app-only token replaces the old audio-only token. It is now the one active
            // device projection and is shared by the ImageReader virtual display and AudioRecord.
            val created = getSystemService(MediaProjectionManager::class.java).getMediaProjection(resultCode, data)
                ?: throw IllegalStateException("Android did not provide a MediaProjection token")
            projection = created
            thread = HandlerThread("MoviLinkAppFrames").also { it.start() }
            val handler = Handler(thread!!.looper)
            val metrics = currentDisplayMetrics()
            captureWidth = metrics.widthPixels
            captureHeight = metrics.heightPixels
            captureDensity = metrics.densityDpi
            reader = createImageReader(captureWidth, captureHeight, handler)
            created.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    EventLog.log("moviLink: Android stopped the shared projection")
                    PlaybackCapturePermission.finishScreenShareHandoff()
                    CarAudio.clearPlaybackProjection(created)
                    MirrorLinkCapture.stopped()
                    stopSelf()
                }
                override fun onCapturedContentResize(width: Int, height: Int) { handler.post { resizeCapture(width, height) } }
                override fun onCapturedContentVisibilityChanged(isVisible: Boolean) { MirrorLinkCapture.setContentVisible(isVisible) }
            }, handler)
            display = created.createVirtualDisplay(
                "BetterAuto-AppOnly", captureWidth, captureHeight, captureDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, handler
            )
            CarAudio.setPlaybackProjection(created)
            EventLog.log("moviLink: one MediaProjection is feeding app video and internal audio")
            MirrorLinkCapture.active()
        } catch (error: Exception) {
            EventLog.log("moviLink: shared app video/audio projection failed: $error")
            PlaybackCapturePermission.finishScreenShareHandoff()
            projection?.let { CarAudio.clearPlaybackProjection(it); runCatching { it.stop() } }
            projection = null
            CarAudio.finishProjectionHandoff()
            MirrorLinkCapture.stopped()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        display?.release()
        display = null
        reader?.close()
        reader = null
        val activeProjection = projection
        projection = null
        PlaybackCapturePermission.finishScreenShareHandoff()
        if (activeProjection != null) {
            // Releasing the shared token also ends AudioRecord; CarAudio then requests its
            // normal audio-only consent so phone audio can return to the car after video stops.
            CarAudio.clearPlaybackProjection(activeProjection)
            runCatching { activeProjection.stop() }
        } else {
            CarAudio.finishProjectionHandoff()
        }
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
            .setContentText("選択したアプリ画面とスマホ内部の再生音を車載器へ送信中（マイク不使用）")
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
