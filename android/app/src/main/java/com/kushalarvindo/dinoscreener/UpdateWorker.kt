package com.kushalarvindo.dinoscreener

import android.Manifest
import android.app.Activity
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.TimeUnit

internal object UpdateInstallHost {
    @Volatile
    private var activeListener: ((Uri) -> Unit)? = null

    fun attach(listener: (Uri) -> Unit) {
        activeListener = listener
    }

    fun detach(listener: (Uri) -> Unit) {
        if (activeListener === listener) activeListener = null
    }

    fun dispatchIfActive(uri: Uri): Boolean {
        val listener = activeListener ?: return false
        listener(uri)
        return true
    }
}

internal object UpdateScheduler {
    private const val JOB_ID = 4107
    private const val LEGACY_CHANNEL_ID = "dinoscreener_updates"
    private const val CHANNEL_ID = "dinoscreener_updates_silent"
    private const val META_PREFS = "dinoscreener_meta"
    private const val KEY_LAST_BG_CHECK = "lastBgUpdateCheckMs"
    private const val KEY_NOTIFIED_VERSION = "notifiedUpdateVersion"
    private const val KEY_DOWNLOAD_ID = "pendingApkDownloadId"
    private const val KEY_DOWNLOAD_VERSION = "pendingApkVersion"
    private const val KEY_DOWNLOAD_LOCAL_PATH = "pendingApkLocalPath"
    internal const val ACTION_DOWNLOAD_UPDATE = "com.kushalarvindo.dinoscreener.ACTION_DOWNLOAD_UPDATE"
    internal const val ACTION_INSTALL_UPDATE_APK = "com.kushalarvindo.dinoscreener.ACTION_INSTALL_UPDATE_APK"
    internal const val EXTRA_URL = "apk_url"
    internal const val EXTRA_VERSION = "apk_version"
    internal const val EXTRA_INSTALL_URI = "install_apk_uri"
    private val MIN_INTERVAL_MS = TimeUnit.DAYS.toMillis(7)
    private val PERIOD_MS = TimeUnit.DAYS.toMillis(10)

    internal fun isAllowedApkUrl(url: String): Boolean = UpdatePolicy.isAllowedApkUrl(url)

    fun ensureScheduled(context: Context) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        val exists = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            scheduler.getPendingJob(JOB_ID) != null
        } else {
            scheduler.allPendingJobs.any { it.id == JOB_ID }
        }
        if (exists) return
        val builder = JobInfo.Builder(JOB_ID, ComponentName(context, UpdateCheckJobService::class.java))
            .setRequiresCharging(true)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            builder.setPeriodic(PERIOD_MS, TimeUnit.DAYS.toMillis(2))
        } else {
            builder.setPeriodic(PERIOD_MS)
        }
        runCatching { scheduler.schedule(builder.build()) }
    }

    fun shouldRunBackgroundCheck(context: Context): Boolean {
        val meta = context.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
        val last = meta.getLong(KEY_LAST_BG_CHECK, 0L)
        return System.currentTimeMillis() - last >= MIN_INTERVAL_MS
    }

    fun markChecked(context: Context) {
        context.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_LAST_BG_CHECK, System.currentTimeMillis()).apply()
    }

    private fun canPostNotifications(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannel(context: Context): NotificationManager? {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Silent release notices when charging"
                    enableVibration(false)
                    vibrationPattern = longArrayOf(0L)
                    setSound(null, null)
                    enableLights(false)
                }
            )
        }
        return nm
    }

    fun notifyIfNew(context: Context, version: String, downloadUrl: String) {
        val meta = context.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
        if (meta.getString(KEY_NOTIFIED_VERSION, null) == version) return
        if (!canPostNotifications(context)) return
        val nm = ensureChannel(context) ?: return
        val openIntent = Intent(context, Home::class.java).apply {
            putExtra("openUpdates", true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val downloadIntent = Intent(context, UpdateActionReceiver::class.java).apply {
            action = ACTION_DOWNLOAD_UPDATE
            putExtra(EXTRA_URL, downloadUrl)
            putExtra(EXTRA_VERSION, version)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val pendingOpen = PendingIntent.getActivity(context, 4108, openIntent, flags)
        val pendingDownload = PendingIntent.getBroadcast(context, 4112, downloadIntent, flags)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download_duotone)
            .setContentTitle("DinoScreener $version available")
            .setContentText("Update ready (${BuildConfig.VERSION_NAME} → $version). Tap to view or download.")
            .setAutoCancel(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setVibrate(longArrayOf(0L))
            .setContentIntent(pendingOpen)
            .addAction(R.drawable.ic_download_duotone, "Download APK", pendingDownload)
            .build()
        nm.notify(4109, notification)
        meta.edit().putString(KEY_NOTIFIED_VERSION, version).apply()
    }

    fun notifyInstallReady(context: Context, version: String, uri: Uri) {
        if (!canPostNotifications(context)) return
        val nm = ensureChannel(context) ?: return
        val tapIntent = Intent(context, Home::class.java).apply {
            action = ACTION_INSTALL_UPDATE_APK
            putExtra(EXTRA_INSTALL_URI, uri.toString())
            clipData = android.content.ClipData.newRawUri("apk", uri)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val pendingTap = PendingIntent.getActivity(context, 4110, tapIntent, flags)
        val label = if (version.isNotBlank()) "DinoScreener $version downloaded" else "DinoScreener update ready"
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_update_available_duotone)
            .setContentTitle(label)
            .setContentText("Tap to install the update.")
            .setAutoCancel(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setVibrate(longArrayOf(0L))
            .setContentIntent(pendingTap)
            .build()
        nm.notify(4109, notification)
    }

    fun launchApkInstallFlow(activity: Activity, uri: Uri): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(activity, "Allow installing updates from DinoScreener, then press Back.", Toast.LENGTH_LONG).show()
            runCatching {
                activity.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
                )
            }
            return false
        }
        val launched = runCatching {
            activity.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
            true
        }.getOrDefault(false)
        if (!launched) {
            Toast.makeText(activity, "Could not open installer. Check your Downloads folder.", Toast.LENGTH_LONG).show()
        }
        return launched
    }

    fun enqueueDownload(context: Context, apkUrl: String, version: String): Boolean {
        if (!isAllowedApkUrl(apkUrl)) return false
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return false
        val safeVer = version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val fileName = "DinoScreener-$safeVer.apk"
        return runCatching {
            val req = DownloadManager.Request(Uri.parse(apkUrl))
                .setTitle("DinoScreener $version")
                .setDescription("Downloading release APK")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            var localFilePath: String? = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            } else {
                val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                if (baseDir != null) {
                    val target = File(baseDir, fileName)
                    if (target.exists()) target.delete()
                    localFilePath = target.absolutePath
                }
                req.setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val id = dm.enqueue(req)
            context.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_DOWNLOAD_ID, id)
                .putString(KEY_DOWNLOAD_VERSION, version)
                .apply {
                    if (localFilePath != null) putString(KEY_DOWNLOAD_LOCAL_PATH, localFilePath)
                    else remove(KEY_DOWNLOAD_LOCAL_PATH)
                }
                .apply()
            true
        }.getOrDefault(false)
    }

    fun pendingDownloadId(context: Context): Long =
        context.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE).getLong(KEY_DOWNLOAD_ID, -1L)

    fun pendingDownloadVersion(context: Context): String =
        context.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE).getString(KEY_DOWNLOAD_VERSION, "").orEmpty()

    fun pendingDownloadLocalPath(context: Context): String =
        context.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE).getString(KEY_DOWNLOAD_LOCAL_PATH, "").orEmpty()

    fun clearPendingDownload(context: Context) {
        context.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_DOWNLOAD_ID)
            .remove(KEY_DOWNLOAD_VERSION)
            .remove(KEY_DOWNLOAD_LOCAL_PATH)
            .apply()
    }
}

class UpdateCheckJobService : JobService() {
    @Volatile
    private var worker: Thread? = null

    override fun onStartJob(params: JobParameters?): Boolean {
        if (!UpdateScheduler.shouldRunBackgroundCheck(applicationContext)) {
            return false
        }
        worker = Thread {
            try {
                val status = UpdateChecker.fetchLatestReleaseSync()
                if (status is UpdateChecker.Status.UpToDate || status is UpdateChecker.Status.Available) {
                    UpdateScheduler.markChecked(applicationContext)
                }
                if (status is UpdateChecker.Status.Available) {
                    UpdateScheduler.notifyIfNew(applicationContext, status.latestVersion, status.downloadUrl)
                }
            } finally {
                jobFinished(params, false)
            }
        }.also { it.start() }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        worker?.interrupt()
        worker = null
        return true
    }
}

class UpdateActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != UpdateScheduler.ACTION_DOWNLOAD_UPDATE) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        runCatching { nm?.cancel(4109) }
        val url = intent.getStringExtra(UpdateScheduler.EXTRA_URL).orEmpty()
        val version = intent.getStringExtra(UpdateScheduler.EXTRA_VERSION).orEmpty()
        if (url.isNotBlank()) {
            val started = UpdateScheduler.enqueueDownload(context, url, version)
            if (!started) {
                if (UpdateScheduler.isAllowedApkUrl(url) || url.startsWith("https://github.com/")) {
                    Toast.makeText(context, "Download failed to start. Check GitHub Releases.", Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(context, "Downloading DinoScreener $version…", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

class UpdateDownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
        if (id <= 0L || id != UpdateScheduler.pendingDownloadId(context)) return
        val version = UpdateScheduler.pendingDownloadVersion(context)
        val localPath = UpdateScheduler.pendingDownloadLocalPath(context)
        UpdateScheduler.clearPendingDownload(context)
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return
        val q = DownloadManager.Query().setFilterById(id)
        val statusOk = dm.query(q)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                idx >= 0 && cursor.getInt(idx) == DownloadManager.STATUS_SUCCESSFUL
            } else false
        } ?: false
        if (!statusOk) {
            Toast.makeText(context, "Update download failed. Try again from About.", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = (if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && localPath.isNotBlank()) {
            val file = File(localPath)
            if (file.isFile) {
                runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }.getOrNull()
            } else null
        } else null) ?: dm.getUriForDownloadedFile(id) ?: return
        if (!UpdateInstallHost.dispatchIfActive(uri)) {
            UpdateScheduler.notifyInstallReady(context, version, uri)
        }
    }
}
