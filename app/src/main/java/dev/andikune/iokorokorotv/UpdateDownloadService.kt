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

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val url = intent?.getStringExtra(EXTRA_URL)
        val version = intent?.getStringExtra(EXTRA_VERSION) ?: "terbaru"
        val name = intent?.getStringExtra(EXTRA_NAME) ?: "iOKoro-KoroTV-$version.apk"
        if (url.isNullOrBlank() || !url.startsWith(TRUSTED_PREFIX)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        cancelled = false
        createChannel()
        startForeground(NOTIFICATION_ID, notification("Menyiapkan unduhan $version", 0, true))
        Thread {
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
                val status = connection.responseCode
                if (status !in 200..299) throw IllegalStateException("Server mengembalikan HTTP $status.")
                val total = connection.contentLength.toLong()
                connection.inputStream.use { input ->
                    FileOutputStream(temporary).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        var lastUpdate = 0L
                        while (true) {
                            if (cancelled) throw InterruptedException("Unduhan dibatalkan.")
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            downloaded += count
                            val now = System.currentTimeMillis()
                            if (now - lastUpdate > 500) {
                                val percent = if (total > 0) ((downloaded * 100) / total).toInt().coerceIn(0, 100) else 0
                                (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(
                                    NOTIFICATION_ID, notification("Mengunduh $version • ${formatSize(downloaded)}", percent, true)
                                )
                                lastUpdate = now
                            }
                        }
                        output.fd.sync()
                    }
                }
                if (!temporary.exists() || temporary.length() <= 0L) throw IllegalStateException("File APK kosong.")
                if (destination.exists() && !destination.delete()) throw IllegalStateException("APK lama tidak dapat diganti.")
                if (!temporary.renameTo(destination)) throw IllegalStateException("Gagal menyimpan APK final.")
                (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(
                    NOTIFICATION_ID, notification("Unduhan selesai: $name", 100, false)
                )
            } catch (error: Exception) {
                temporary.delete()
                (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(
                    NOTIFICATION_ID, notification("Unduhan gagal: ${error.message ?: "kesalahan"}", 0, false)
                )
            } finally {
                connection?.disconnect()
                stopForeground(false)
                stopSelf(startId)
            }
        }.start()
        return START_NOT_STICKY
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
        val safeProgress = progress.coerceIn(0, 100)
        val statusText = if (ongoing) "$message • $safeProgress%" else message
        builder.setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("iOKoro-KoroTV")
            .setContentText(statusText)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setProgress(100, safeProgress, false)
        @Suppress("DEPRECATION")
        return builder.getNotification()
    }

    private fun formatSize(bytes: Long): String =
        if (bytes >= 1024 * 1024) String.format("%.1f MB", bytes / (1024f * 1024f))
        else String.format("%.0f KB", bytes / 1024f)

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_VERSION = "version"
        const val EXTRA_NAME = "name"
        private const val CHANNEL_ID = "iokoro_update_download"
        private const val NOTIFICATION_ID = 7402
        private const val TRUSTED_PREFIX = "https://github.com/andikune-ux/iOKoro-KoroTV/releases/download/"
    }
}
