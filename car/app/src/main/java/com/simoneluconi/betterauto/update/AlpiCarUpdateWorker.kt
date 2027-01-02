package com.simoneluconi.betterauto.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.simoneluconi.betterauto.InstallUpdateActivity
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.util.concurrent.TimeUnit

/** Checks the latest Car APK published after a successful phone build. */
class AlpiCarUpdateWorker(context: android.content.Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        checkForUpdate()
        Result.success()
    } catch (_: Exception) {
        Result.retry()
    }

    private fun checkForUpdate() {
        val client = OkHttpClient()
        val request = Request.Builder()
            .url(RELEASE_API)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "BetterAuto-Updater")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("GitHub release check failed: " + response.code)
            val releases = JSONArray(response.body?.string() ?: error("Empty release response"))
            val release = (0 until releases.length()).asSequence()
                .map { releases.getJSONObject(it) }
                .filter { it.optString("tag_name").startsWith("car-") }
                .maxByOrNull { it.optString("tag_name").substringAfterLast('-').toLongOrNull() ?: -1L }
                ?: return
            val runNumber = release.getString("tag_name").substringAfterLast('-').toLongOrNull() ?: return
            val latestVersionCode = 100_000L + runNumber
            val installedVersionCode = applicationContext.packageManager
                .getPackageInfo(applicationContext.packageName, 0).longVersionCode
            if (latestVersionCode <= installedVersionCode) return

            val assets = release.getJSONArray("assets")
            val asset = (0 until assets.length()).asSequence()
                .map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name") == APK_NAME } ?: return

            val updateDir = File(applicationContext.cacheDir, "updates").apply { mkdirs() }
            val apk = File(updateDir, APK_NAME)
            val cachedVersion = if (apk.exists()) {
                applicationContext.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)?.longVersionCode
            } else null
            if (cachedVersion != latestVersionCode) {
                val download = Request.Builder()
                    .url(asset.getString("browser_download_url"))
                    .header("User-Agent", "BetterAuto-Updater")
                    .build()
                client.newCall(download).execute().use { downloaded ->
                    if (!downloaded.isSuccessful) error("APK download failed: " + downloaded.code)
                    val temp = File(updateDir, APK_NAME + ".part")
                    temp.outputStream().use { output ->
                        downloaded.body?.byteStream()?.use { input -> input.copyTo(output) }
                            ?: error("Empty APK response")
                    }
                    val archive = applicationContext.packageManager.getPackageArchiveInfo(temp.absolutePath, 0)
                        ?: error("Downloaded file is not an APK")
                    if (archive.packageName != applicationContext.packageName ||
                        archive.longVersionCode != latestVersionCode
                    ) {
                        temp.delete()
                        error("Downloaded APK identity/version mismatch")
                    }
                    if (apk.exists()) apk.delete()
                    if (!temp.renameTo(apk)) error("Could not stage update APK")
                }
            }
            postUpdateNotification()
        }
    }

    private fun postUpdateNotification() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "BetterAuto updates", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val pendingIntent = android.app.PendingIntent.getActivity(
            applicationContext,
            7402,
            android.content.Intent(applicationContext, InstallUpdateActivity::class.java),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("BetterAutoの更新があります")
            .setContentText("更新ファイルを準備しました。タップしてインストールしてください。")
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        NotificationManagerCompat.from(applicationContext).notify(NOTIFICATION_ID, notification)
    }

    companion object {
        private const val RELEASE_API = "https://api.github.com/repos/ymdnok/AlpineNavi/releases?per_page=100"
        private const val APK_NAME = "BetterAuto.apk"
        private const val CHANNEL_ID = "betterauto_updates"
        private const val NOTIFICATION_ID = 7402
        private const val PERIODIC_NAME = "betterauto_daily_update_check"
        private const val IMMEDIATE_NAME = "betterauto_initial_update_check"

        fun schedule(context: android.content.Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val periodic = PeriodicWorkRequestBuilder<AlpiCarUpdateWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_NAME, ExistingPeriodicWorkPolicy.UPDATE, periodic
            )
            val immediate = OneTimeWorkRequestBuilder<AlpiCarUpdateWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_NAME, ExistingWorkPolicy.KEEP, immediate
            )
        }
    }
}
