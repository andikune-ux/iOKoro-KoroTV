package dev.andikune.iokorokorotv

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Public GitHub Releases checker. APK installation is delegated to Android so
 * package identity and signing-certificate continuity are enforced by PackageManager.
 */
class UpdateChecker(private val activity: Activity) {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var isChecking = false

    fun check(showUpToDate: Boolean = false, force: Boolean = false) {
        val prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (isChecking) return
        if (!force && now - prefs.getLong(KEY_LAST_CHECK, 0L) < CHECK_INTERVAL_MS) return
        isChecking = true

        executor.execute {
            val result = runCatching { fetchLatestRelease() }
            prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
            mainHandler.post {
                isChecking = false
                if (activity.isFinishing) return@post
                result.onSuccess { release ->
                    val current = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "0"
                    if (compareVersions(release.version, current) > 0) {
                        showUpdateDialog(release)
                    } else if (showUpToDate) {
                        Toast.makeText(activity, "iOKoro-KoroTV sudah versi terbaru.", Toast.LENGTH_SHORT).show()
                    }
                }.onFailure {
                    if (showUpToDate) Toast.makeText(activity, "Pemeriksaan update gagal: ${it.message ?: "jaringan tidak tersedia"}", Toast.LENGTH_LONG).show()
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
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("GitHub HTTP ${connection.responseCode}")
            }
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            if (json.optBoolean("draft") || json.optBoolean("prerelease")) {
                throw IllegalStateException("Rilis terbaru bukan rilis stabil.")
            }
            val tag = json.optString("tag_name")
            val version = tag.removePrefix("v").trim()
            if (parseVersion(version) == null) throw IllegalStateException("Format versi rilis tidak valid.")
            val assets = json.optJSONArray("assets") ?: throw IllegalStateException("APK rilis tidak ditemukan.")
            val apks = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
                .filter { it.optString("name").endsWith(".apk", true) }
            if (apks.size != 1) throw IllegalStateException("Rilis harus menyediakan tepat satu APK universal.")
            val url = apks[0].optString("browser_download_url")
            if (!url.startsWith(TRUSTED_DOWNLOAD_PREFIX)) throw IllegalStateException("URL APK bukan dari repositori resmi.")
            return ReleaseInfo(version, json.optString("name", "iOKoro-KoroTV $tag"),
                json.optString("body", "Pembaruan tersedia."), url)
        } finally {
            connection.disconnect()
        }
    }

    private fun showUpdateDialog(release: ReleaseInfo) {
        AlertDialog.Builder(activity)
            .setTitle("Pembaruan tersedia")
            .setMessage("Versi terbaru: ${release.version}\n\n${release.notes.take(1800)}\n\nUnduh APK dari GitHub Releases?")
            .setNegativeButton("Nanti", null)
            .setPositiveButton("Unduh APK") { _, _ ->
                runCatching {
                    val manager = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    val request = DownloadManager.Request(Uri.parse(release.downloadUrl)).apply {
                        setTitle("iOKoro-KoroTV ${release.version}")
                        setDescription("Mengunduh pembaruan aplikasi")
                        setMimeType("application/vnd.android.package-archive")
                        setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        setDestinationInExternalFilesDir(
                            activity,
                            Environment.DIRECTORY_DOWNLOADS,
                            "iOKoro-KoroTV-${release.version}.apk"
                        )
                    }
                    manager.enqueue(request)
                    Toast.makeText(activity, "Unduhan dimulai. Buka notifikasi unduhan untuk memasang APK.", Toast.LENGTH_LONG).show()
                }.onFailure {
                    Toast.makeText(activity, "Tidak dapat memulai unduhan: ${it.message ?: "kesalahan"}", Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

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

    fun shutdown() { executor.shutdownNow() }

    private data class ReleaseInfo(val version: String, val name: String, val notes: String, val downloadUrl: String)

    companion object {
        private const val RELEASE_API = "https://api.github.com/repos/andikune-ux/iOKoro-KoroTV/releases/latest"
        private const val TRUSTED_DOWNLOAD_PREFIX = "https://github.com/andikune-ux/iOKoro-KoroTV/releases/download/"
        private const val PREFS = "iokoro_update_preferences"
        private const val KEY_LAST_CHECK = "last_check"
        private const val CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    }
}
