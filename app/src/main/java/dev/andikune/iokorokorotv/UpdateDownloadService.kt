package dev.andikune.iokorokorotv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.IBinder
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

class UpdateDownloadService : Service() {
    @Volatile private var cancelled = false
    @Volatile private var paused = false
    private val pauseLock = Object()
    @Volatile private var worker: Thread? = null
    @Volatile private var currentConnection: HttpURLConnection? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> { paused = true; publishState(STATE_PAUSED, message = "Unduhan dijeda"); return START_STICKY }
            ACTION_RESUME -> { paused = false; synchronized(pauseLock) { pauseLock.notifyAll() }; publishState(STATE_DOWNLOADING, message = "Melanjutkan unduhan"); return START_STICKY }
            ACTION_CANCEL -> {
                cancelled = true
                synchronized(pauseLock) { pauseLock.notifyAll() }
                currentConnection?.disconnect()
                if (worker?.isAlive != true) {
                    publishState(STATE_CANCELLED, message = "Unduhan dibatalkan")
                    (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                        .notify(NOTIFICATION_ID, notification("Unduhan dibatalkan", 0, false))
                    stopForeground(false)
                    stopSelf(startId)
                }
                return START_NOT_STICKY
            }
        }
        val url = intent?.getStringExtra(EXTRA_URL)
        val version = intent?.getStringExtra(EXTRA_VERSION) ?: "terbaru"
        val name = intent?.getStringExtra(EXTRA_NAME) ?: "iOKoro-KoroTV-$version.apk"
        if (url.isNullOrBlank() || !url.startsWith(TRUSTED_PREFIX)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (worker?.isAlive == true) return START_STICKY
        cancelled = false
        paused = false
        createChannel()
        startForeground(NOTIFICATION_ID, notification("Menyiapkan unduhan $version", 0, true))
        publishState(STATE_DOWNLOADING, version, name, 0, 0, -1, 0f, 0L, "Menyiapkan unduhan")
        worker = Thread {
            var connection: HttpURLConnection? = null
            val directory = File(Environment.getExternalStorageDirectory(), "iOKoro-KoroTV/Pembaruan Aplikasi")
            val temporary = File(directory, "$name.part")
            try {
                if (!directory.exists() && !directory.mkdirs()) throw IllegalStateException("Folder tujuan tidak dapat dibuat.")
                val destination = File(directory, name)
                connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "iOKoro-KoroTV-Updater")
                }
                currentConnection = connection
                val status = connection.responseCode
                if (status !in 200..299) throw IllegalStateException("Server mengembalikan HTTP $status.")
                val total = connection.contentLength.toLong()
                connection.inputStream.use { input ->
                    FileOutputStream(temporary).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        var lastUpdate = System.currentTimeMillis()
                        var lastBytes = 0L
                        while (true) {
                            synchronized(pauseLock) {
                                while (paused && !cancelled) pauseLock.wait()
                            }
                            if (cancelled) throw InterruptedException("Unduhan dibatalkan.")
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            downloaded += count
                            val now = System.currentTimeMillis()
                            if (now - lastUpdate >= 350) {
                                val speed = ((downloaded - lastBytes).toFloat() * 1000f / (now - lastUpdate)).toLong().coerceAtLeast(0)
                                val percent = if (total > 0) ((downloaded * 100) / total).toInt().coerceIn(0, 100) else 0
                                val eta = if (speed > 0 && total > downloaded) (total - downloaded) / speed else -1L
                                val text = if (total > 0) "Mengunduh $version • $percent%" else "Mengunduh $version • ${formatSize(downloaded)}"
                                (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification(text, percent, true))
                                publishState(STATE_DOWNLOADING, version, name, downloaded, total, percent, speed.toFloat(), eta, "Mengunduh")
                                lastUpdate = now
                                lastBytes = downloaded
                            }
                        }
                        output.fd.sync()
                        if (cancelled) throw InterruptedException("Unduhan dibatalkan.")
                        if (total > 0L && downloaded != total) {
                            throw IllegalStateException("Ukuran unduhan tidak sesuai dengan ukuran file dari server.")
                        }
                        val percent = if (total > 0) 100 else 0
                        publishState(STATE_DOWNLOADING, version, name, downloaded, total, percent, 0f, 0L, "Memverifikasi APK")
                    }
                }
                if (!temporary.exists() || temporary.length() <= 0L) throw IllegalStateException("File APK kosong.")
                val apkInfo = packageManager.getPackageArchiveInfo(temporary.absolutePath, 0)
                    ?: throw IllegalStateException("File unduhan bukan APK yang valid atau rusak.")
                if (apkInfo.packageName != packageName) {
                    throw IllegalStateException("Paket APK tidak cocok dengan aplikasi iOKoro-KoroTV.")
                }
                if (cancelled) throw InterruptedException("Unduhan dibatalkan.")
                if (destination.exists() && !destination.delete()) throw IllegalStateException("APK lama tidak dapat diganti.")
                if (!temporary.renameTo(destination)) throw IllegalStateException("Gagal menyimpan APK final.")
                (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification("Unduhan selesai: $name", 100, false))
                publishState(STATE_COMPLETED, version, name, destination.length(), destination.length(), 100, 0f, 0L, "Unduhan selesai")
            } catch (error: Exception) {
                if (cancelled || error is InterruptedException) {
                    temporary.delete()
                    publishState(STATE_CANCELLED, version, name, 0, 0, 0, 0f, 0L, "Unduhan dibatalkan")
                    (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                        .notify(NOTIFICATION_ID, notification("Unduhan dibatalkan", 0, false))
                } else {
                    temporary.delete()
                    (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification("Unduhan gagal: ${error.message ?: "kesalahan"}", 0, false))
                    publishState(STATE_FAILED, version, name, 0, 0, 0, 0f, 0L, error.message ?: "Unduhan gagal")
                }
            } finally {
                currentConnection?.disconnect()
                currentConnection = null
                stopForeground(false)
                stopSelf()
            }
        }.apply { setName("iOKoro-UpdateDownload"); start() }
        return START_STICKY
    }

    private fun publishState(state: String, version: String? = null, name: String? = null, downloaded: Long = -1, total: Long = -1, percent: Int = -1, speed: Float = -1f, eta: Long = -2, message: String) {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val actualDownloaded = if (downloaded >= 0L) downloaded else prefs.getLong(KEY_DOWNLOADED, 0L)
        val actualTotal = if (total >= 0L) total else prefs.getLong(KEY_TOTAL, 0L)
        val actualPercent = if (percent >= 0) percent else prefs.getInt(KEY_PERCENT, 0)
        val actualSpeed = if (speed >= 0f) speed else prefs.getFloat(KEY_SPEED, 0f)
        val actualEta = if (eta != -2L) eta else prefs.getLong(KEY_ETA, -1L)
        val editor = prefs.edit().putString(KEY_STATE, state).putLong(KEY_DOWNLOADED, actualDownloaded)
            .putLong(KEY_TOTAL, actualTotal).putInt(KEY_PERCENT, actualPercent).putFloat(KEY_SPEED, actualSpeed)
            .putLong(KEY_ETA, actualEta).putString(KEY_MESSAGE, message).putLong(KEY_UPDATED, System.currentTimeMillis())
        if (version != null) editor.putString(KEY_VERSION, version)
        if (name != null) editor.putString(KEY_NAME, name)
        editor.apply()
        val intent = Intent(ACTION_PROGRESS).setPackage(packageName).apply {
            putExtra(EXTRA_STATE, state); putExtra(EXTRA_VERSION, version ?: prefs.getString(KEY_VERSION, ""))
            putExtra(EXTRA_NAME, name ?: prefs.getString(KEY_NAME, ""))
            putExtra(EXTRA_DOWNLOADED, actualDownloaded); putExtra(EXTRA_TOTAL, actualTotal); putExtra(EXTRA_PERCENT, actualPercent)
            putExtra(EXTRA_SPEED, actualSpeed); putExtra(EXTRA_ETA, actualEta); putExtra(EXTRA_MESSAGE, message)
        }
        sendBroadcast(intent)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Pembaruan aplikasi", NotificationManager.IMPORTANCE_LOW))
        }
    }

    @Suppress("DEPRECATION")
    private fun notification(message: String, progress: Int, ongoing: Boolean): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        builder.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("iOKoro-KoroTV")
            .setContentText(message).setOngoing(ongoing).setOnlyAlertOnce(true)
            .setProgress(100, progress.coerceIn(0, 100), false)
        @Suppress("DEPRECATION")
        return builder.getNotification()
    }

    private fun formatSize(bytes: Long): String = if (bytes >= 1024 * 1024)
        String.format("%.1f MB", bytes / (1024f * 1024f)) else String.format("%.0f KB", bytes / 1024f)

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_VERSION = "version"
        const val EXTRA_NAME = "name"
        const val ACTION_PROGRESS = "dev.andikune.iokorokorotv.UPDATE_PROGRESS"
        const val ACTION_PAUSE = "dev.andikune.iokorokorotv.UPDATE_PAUSE"
        const val ACTION_RESUME = "dev.andikune.iokorokorotv.UPDATE_RESUME"
        const val ACTION_CANCEL = "dev.andikune.iokorokorotv.UPDATE_CANCEL"
        const val EXTRA_STATE = "state"
        const val EXTRA_DOWNLOADED = "downloaded"
        const val EXTRA_TOTAL = "total"
        const val EXTRA_PERCENT = "percent"
        const val EXTRA_SPEED = "speed"
        const val EXTRA_ETA = "eta"
        const val EXTRA_MESSAGE = "message"
        const val STATE_IDLE = "idle"
        const val STATE_DOWNLOADING = "downloading"
        const val STATE_PAUSED = "paused"
        const val STATE_COMPLETED = "completed"
        const val STATE_FAILED = "failed"
        const val STATE_CANCELLED = "cancelled"
        const val PREFS = "iokoro_update_download"
        const val KEY_STATE = "state"
        const val KEY_VERSION = "version"
        const val KEY_NAME = "name"
        const val KEY_DOWNLOADED = "downloaded"
        const val KEY_TOTAL = "total"
        const val KEY_PERCENT = "percent"
        const val KEY_SPEED = "speed"
        const val KEY_ETA = "eta"
        const val KEY_MESSAGE = "message"
        const val KEY_UPDATED = "updated"
        private const val CHANNEL_ID = "iokoro_update_download"
        private const val NOTIFICATION_ID = 7402
        private const val TRUSTED_PREFIX = "https://github.com/andikune-ux/dev.andikune-apps/releases/download/iokoro-v."
    }
}
