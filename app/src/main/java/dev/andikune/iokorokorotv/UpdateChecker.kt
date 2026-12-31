package dev.andikune.iokorokorotv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class UpdateChecker(private val activity: Activity) {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var isChecking = false
    private var pendingNotificationRelease: ReleaseInfo? = null

    fun check(showUpToDate: Boolean = false, force: Boolean = false) {
        val prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (isChecking || (!force && now - prefs.getLong(KEY_LAST_CHECK, 0L) < CHECK_INTERVAL_MS)) return
        isChecking = true
        executor.execute {
            val result = runCatching { fetchLatestRelease() }
            if (result.isSuccess) {
                // Hanya pemeriksaan sukses yang memperbarui interval enam jam.
                prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
            }
            mainHandler.post {
                isChecking = false
                if (activity.isFinishing) return@post
                result.onSuccess { release ->
                    val current = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "0"
                    if (compareVersions(release.version, current) > 0) showUpdateDialog(release)
                    else if (showUpToDate) toast("iOKoro-KoroTV sudah versi terbaru.")
                }.onFailure {
                    if (showUpToDate) toast("Pemeriksaan update gagal: ${it.message ?: "jaringan tidak tersedia"}")
                }
            }
        }
    }

    private fun fetchLatestRelease(): ReleaseInfo {
        val connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 12000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "iOKoro-KoroTV-Updater")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IllegalStateException("GitHub HTTP ${connection.responseCode}")
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            if (json.optBoolean("draft") || json.optBoolean("prerelease")) throw IllegalStateException("Rilis terbaru bukan rilis stabil.")
            val tag = json.optString("tag_name")
            val version = tag.removePrefix("v").trim()
            if (parseVersion(version) == null) throw IllegalStateException("Format versi rilis tidak valid.")
            val assets = json.optJSONArray("assets") ?: throw IllegalStateException("APK rilis tidak ditemukan.")
            val apks = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }.filter { it.optString("name").endsWith(".apk", true) }
            if (apks.size != 1) throw IllegalStateException("Rilis harus menyediakan tepat satu APK universal.")
            val url = apks[0].optString("browser_download_url")
            if (!url.startsWith(TRUSTED_DOWNLOAD_PREFIX)) throw IllegalStateException("URL APK bukan dari repositori resmi.")
            return ReleaseInfo(version, json.optString("name", "iOKoro-KoroTV $tag"), json.optString("body", "Pembaruan tersedia."), url)
        } finally { connection.disconnect() }
    }

    private fun showUpdateDialog(release: ReleaseInfo) {
        android.app.AlertDialog.Builder(activity)
            .setTitle("Pembaruan tersedia")
            .setMessage("Versi terbaru: ${release.version}\n\n${release.notes.take(1800)}\n\nUnduh APK dari GitHub Releases?")
            .setNegativeButton("Nanti", null)
            .setPositiveButton("Unduh APK") { _, _ -> startDownload(release) }
            .show()
    }

    private fun startDownload(release: ReleaseInfo) {
        if (Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingNotificationRelease = release
            activity.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            toast("Izinkan notifikasi agar progres unduhan dapat ditampilkan.")
            return
        }
        if (!hasStorageAccess()) {
            requestStorageAccess()
            toast("Izinkan akses semua file agar APK dapat disimpan di Internal storage/iOKoro-KoroTV/Pembaruan Aplikasi.")
            return
        }
        val intent = Intent(activity, UpdateDownloadService::class.java)
            .putExtra(UpdateDownloadService.EXTRA_URL, release.downloadUrl)
            .putExtra(UpdateDownloadService.EXTRA_VERSION, release.version)
            .putExtra(UpdateDownloadService.EXTRA_NAME, "iOKoro-KoroTV-${release.version}.apk")
        try {
            if (Build.VERSION.SDK_INT >= 26) activity.startForegroundService(intent) else activity.startService(intent)
            toast("Unduhan berjalan di latar belakang.")
        } catch (error: Exception) {
            toast("Tidak dapat memulai unduhan: ${error.message ?: "kesalahan"}")
        }
    }

    fun onNotificationPermissionResult(granted: Boolean) {
        val release = pendingNotificationRelease
        pendingNotificationRelease = null
        if (granted && release != null) startDownload(release)
        else if (release != null) toast("Izin notifikasi ditolak. Unduhan tidak dimulai agar progres dapat dipantau.")
    }

    fun hasStorageAccess(): Boolean = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else Build.VERSION.SDK_INT < 23 || activity.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun requestStorageAccess() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${activity.packageName}")))
            } else if (Build.VERSION.SDK_INT >= 23) {
                activity.requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), REQUEST_STORAGE)
            }
        } catch (_: Exception) {
            if (Build.VERSION.SDK_INT >= 30) activity.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    fun downloadedApks(): List<File> {
        if (!hasStorageAccess()) return emptyList()
        val directory = downloadDirectory()
        return directory.listFiles()?.filter { it.isFile && it.extension.equals("apk", true) }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    fun isNewerApk(file: File): Boolean {
        if (!file.exists() || !file.isFile) return false
        return runCatching {
            val archive = activity.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
                ?: return@runCatching false
            if (archive.packageName != activity.packageName) return@runCatching false
            val installed = activity.packageManager.getPackageInfo(activity.packageName, 0)
            archive.versionCode > installed.versionCode
        }.getOrDefault(false)
    }

    fun install(file: File) {
        if (!file.exists() || !file.isFile) { toast("File APK tidak ditemukan."); return }
        if (!isNewerApk(file)) {
            toast("APK ini bukan versi yang lebih baru. Aplikasi sudah menggunakan versi yang sama atau lebih tinggi.")
            return
        }
        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
            toast("Aktifkan izin Izinkan dari sumber ini, lalu tekan Instal kembali.")
            return
        }
        try {
            val apkFile = file.canonicalFile
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.updates", apkFile)
            val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (Build.VERSION.SDK_INT >= 16) {
                    clipData = android.content.ClipData.newUri(
                        activity.contentResolver,
                        apkFile.name,
                        uri
                    )
                }
            }
            if (intent.resolveActivity(activity.packageManager) == null) {
                toast("Pemasang APK tidak tersedia di perangkat ini.")
                return
            }
            activity.startActivity(intent)
        } catch (error: Exception) { toast("Tidak dapat membuka pemasang APK: ${error.message ?: "kesalahan"}") }
    }

    fun delete(file: File): Boolean {
        val deleted = runCatching { file.exists() && file.delete() }.getOrDefault(false)
        toast(if (deleted) "APK dihapus." else "APK gagal dihapus.")
        return deleted
    }

    fun downloadDirectory(): File = File(Environment.getExternalStorageDirectory(), "iOKoro-KoroTV/Pembaruan Aplikasi")

    private fun parseVersion(value: String): List<Int>? {
        val normalized = value.trim().removePrefix("v").removePrefix("V")
        if (!normalized.matches(Regex("\\d+(\\.\\d+)*"))) return null
        return normalized.split(".").map { it.toIntOrNull() ?: return null }
    }

    private fun compareVersions(left: String, right: String): Int {
        val a = parseVersion(left) ?: return -1
        val b = parseVersion(right) ?: return 1
        for (index in 0 until maxOf(a.size, b.size)) {
            val result = a.getOrElse(index) { 0 }.compareTo(b.getOrElse(index) { 0 })
            if (result != 0) return result
        }
        return 0
    }

    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    fun shutdown() { executor.shutdownNow() }
    private data class ReleaseInfo(val version: String, val name: String, val notes: String, val downloadUrl: String)

    companion object {
        const val REQUEST_STORAGE = 7401
        const val REQUEST_NOTIFICATIONS = 7402
        private const val RELEASE_API = "https://api.github.com/repos/andikune-ux/iOKoro-KoroTV/releases/latest"
        private const val TRUSTED_DOWNLOAD_PREFIX = "https://github.com/andikune-ux/iOKoro-KoroTV/releases/download/"
        private const val PREFS = "iokoro_update_preferences"
        private const val KEY_LAST_CHECK = "last_check"
        private const val CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    }
}
