package com.simoneluconi.betterauto.audio

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R

/**
 * Prompts on each confirmed car-audio connection. Android requires fresh MediaProjection approval
 * for every session; the resulting token is used only by AudioPlaybackCaptureConfiguration.
 */
object PlaybackCapturePermission {
    private const val REQUEST_CHANNEL = "car_playback_capture_request"
    private const val REQUEST_NOTIFICATION_ID = 4814
    private const val REQUEST_CODE = 4814

    fun showRequest(context: Context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            EventLog.log("Car audio: notification permission is off; playback-capture request cannot be shown")
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                REQUEST_CHANNEL,
                "車載音声出力の許可",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "車載器への接続後、スマホ内部の再生音を送る許可を求めます"
                setShowBadge(false)
            }
        )
        val open = PendingIntent.getActivity(
            context,
            REQUEST_CODE,
            Intent(context, PlaybackCapturePermissionActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val detail = "車載器への接続を確認しました。許可すると、スマホ内部で再生される音声だけを車載器へ送ります。画面映像とスマホのマイク音声は取得しません。"
        val notification = Notification.Builder(context, REQUEST_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF0B63CE.toInt())
            .setContentTitle("ALPICar 音声出力の許可")
            .setContentText("タップしてスマホ内部の再生音だけを車載器へ送る許可をしてください")
            .setStyle(Notification.BigTextStyle().bigText(detail))
            .setContentIntent(open)
            .addAction(R.drawable.ic_notification, "音声のみ許可", open)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setPriority(Notification.PRIORITY_HIGH)
            .setOngoing(true)
            .setOnlyAlertOnce(false)
            .build()
        manager.notify(REQUEST_NOTIFICATION_ID, notification)
        EventLog.log("Car audio: requested playback-capture approval from the phone")
    }

    fun dismiss(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(REQUEST_NOTIFICATION_ID)
    }
}

/** Opened directly by the phone notification, so consent is requested from a visible Activity. */
class PlaybackCapturePermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        PlaybackCapturePermission.dismiss(this)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            launchProjectionConsent()
        } else {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO_PERMISSION)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_AUDIO_PERMISSION) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            launchProjectionConsent()
        } else {
            Toast.makeText(this, "内部音声の取得には音声録音権限が必要です。マイク入力は使用しません。", Toast.LENGTH_LONG).show()
            PlaybackCapturePermission.showRequest(this)
            finish()
        }
    }

    @Suppress("DEPRECATION")
    private fun launchProjectionConsent() {
        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
        } catch (error: Exception) {
            EventLog.log("Car audio: could not open playback-capture consent: $error")
            Toast.makeText(this, "音声キャプチャの許可画面を開けませんでした", Toast.LENGTH_LONG).show()
            PlaybackCapturePermission.showRequest(this)
            finish()
        }
    }

    @Deprecated("Deprecated in Android; retained for the MediaProjection consent result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CAPTURE) return
        if (resultCode == RESULT_OK && data != null) {
            try {
                ContextCompat.startForegroundService(
                    this,
                    Intent(this, PlaybackAudioCaptureService::class.java)
                        .putExtra(PlaybackAudioCaptureService.EXTRA_RESULT_CODE, resultCode)
                        .putExtra(PlaybackAudioCaptureService.EXTRA_RESULT_DATA, data)
                )
                EventLog.log("Car audio: phone playback-capture permission granted")
            } catch (error: Exception) {
                EventLog.log("Car audio: could not start playback-capture service: $error")
                Toast.makeText(this, "音声出力を開始できませんでした", Toast.LENGTH_LONG).show()
                PlaybackCapturePermission.showRequest(this)
            }
        } else {
            EventLog.log("Car audio: playback-capture permission declined")
            Toast.makeText(this, "音声出力には内部音声キャプチャの許可が必要です", Toast.LENGTH_LONG).show()
            PlaybackCapturePermission.showRequest(this)
        }
        finish()
    }

    companion object {
        private const val REQUEST_CAPTURE = 4815
        private const val REQUEST_AUDIO_PERMISSION = 4816
    }
}

/** Holds an audio-only MediaProjection session for the duration of the car connection. */
class PlaybackAudioCaptureService : Service() {
    private var projection: MediaProjection? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (resultCode != Activity.RESULT_OK || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val notification = runningNotification()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            val manager = getSystemService(MediaProjectionManager::class.java)
            val created = manager.getMediaProjection(resultCode, data)
                ?: throw IllegalStateException("Android did not provide a MediaProjection token")
            projection = created
            created.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    EventLog.log("Car audio: Android stopped the playback-capture session")
                    stopSelf()
                }
            }, Handler(Looper.getMainLooper()))
            CarAudio.setPlaybackProjection(created)
            EventLog.log("Car audio: audio-only MediaProjection is active; no VirtualDisplay is created")
        } catch (error: Exception) {
            EventLog.log("Car audio: playback-capture projection failed: $error")
            PlaybackCapturePermission.showRequest(this)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        CarAudio.setPlaybackProjection(null)
        projection?.let { runCatching { it.stop() } }
        projection = null
        super.onDestroy()
    }

    private fun runningNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "ALPICar 音声出力", NotificationManager.IMPORTANCE_LOW)
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF0B63CE.toInt())
            .setContentTitle("ALPICar 音声出力中")
            .setContentText("スマホ内部の再生音だけを車載器へ送信中（画面・マイク不使用）")
            .setOngoing(true)
            .build()
    }

    companion object {
        const val EXTRA_RESULT_CODE = "playback_capture_result_code"
        const val EXTRA_RESULT_DATA = "playback_capture_result_data"
        private const val ACTION_STOP = "com.simoneluconi.betterauto.audio.STOP_PLAYBACK_CAPTURE"
        private const val CHANNEL_ID = "car_playback_capture_active"
        private const val NOTIFICATION_ID = 4817
    }
}
