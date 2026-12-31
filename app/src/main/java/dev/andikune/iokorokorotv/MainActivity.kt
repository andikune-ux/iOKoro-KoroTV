package dev.andikune.iokorokorotv

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Color
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.vectordrawable.graphics.drawable.VectorDrawableCompat
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Switch
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.net.HttpURLConnection
import java.net.URL
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import dev.andikune.iokorokorotv.data.KaraokeDatabase
import dev.andikune.iokorokorotv.data.QueueItem
import dev.andikune.iokorokorotv.youtube.KaraokeSearchResult
import dev.andikune.iokorokorotv.youtube.NewPipeKaraokeSearchProvider

private const val UI_SETTINGS_PREFS = "iokoro_ui_settings"
private const val KEY_GESTURE_ENABLED = "developer_gesture_enabled"
private const val KEY_COPY_TEXT_ENABLED = "developer_copy_text_enabled"
private const val KEY_UI_SCALE = "developer_ui_scale"
private const val MAX_THUMBNAIL_CACHE_BYTES = 24L * 1024L * 1024L
private const val REQUEST_VOICE_SEARCH = 4207
private const val PERSONALIZATION_PREFS = "iokoro_personalization"
private const val KEY_SELECTED_AVATAR = "selected_avatar"
private const val KEY_SELECTED_GENRE = "selected_genre"

class MainActivity : Activity() {
    private val karaokeProvider by lazy { NewPipeKaraokeSearchProvider(applicationContext) }
    private lateinit var database: KaraokeDatabase
    private lateinit var ui: ResponsiveUi
    private lateinit var updateChecker: UpdateChecker
    private val backgroundColor = KoroTheme.background
    private val accent = KoroTheme.accent
    private lateinit var content: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var rootLayout: LinearLayout
    private lateinit var headerView: LinearLayout
    private lateinit var homeScroll: ScrollView
    private var playerFullscreen = false
    private var focusBeforeFullscreen: View? = null
    private var consumeFullscreenKeySequence = false
    private var gestureHost: DeveloperGestureFrameLayout? = null
    private lateinit var playerPanel: PersistentPlayerPanel
    private var recommendationContainer: LinearLayout? = null
    private var recommendationScroll: ScrollView? = null
    private var recommendationSectionCard: View? = null
    private var recommendationsLoaded = false
    private var recommendationsLoading = false
    private var recommendationItems: List<KaraokeSearchResult> = emptyList()
    private var recommendationScrollY = 0
    private var recommendationFocusedVideoId: String? = null
    private val recommendationProvider by lazy { karaokeProvider }
    private val thumbnailExecutor = Executors.newFixedThreadPool(3)
    private val thumbnailRequests = java.util.Collections.synchronizedMap(java.util.WeakHashMap<ImageView, String>())
    private val thumbnailMemoryCache = object : LruCache<String, android.graphics.Bitmap>(4 * 1024) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeQueue: List<QueueItem> = emptyList()
    private var activeQueueIndex = -1
    private var currentPlaybackItem: KaraokeSearchResult? = null
    private var celebrationDialog: KaraokeCelebrationDialog? = null
    private var lastCelebrationScore = -1
    private lateinit var navItems: List<TextView>
    private lateinit var settingsIcon: KoroGearIconView
    private var activeSection = 0
    private var backPressCount = 0
    private var lastBackPressAt = 0L
    private var searchGeneration = 0
    private var playbackRequestGeneration = 0
    private var prefetchGeneration = 0
    private var activeSearchInput: EditText? = null
    private var voiceSearchPending = false
    private var selectedAvatar = "Cowok"
    private var selectedGenre = "Bebas"
    private var startupSelectionCompleted = false
    private var focusActivityListener: android.view.ViewTreeObserver.OnGlobalFocusChangeListener? = null
    @Volatile private var activityDestroyed = false
    private var downloadReceiverRegistered = false
    private var downloadDialog: Dialog? = null
    private var downloadProgress: ProgressBar? = null
    private var downloadPercent: TextView? = null
    private var downloadDetails: TextView? = null
    private var downloadStatus: TextView? = null
    private var downloadPauseButton: Button? = null
    private var downloadCancelButton: Button? = null
    private var downloadInstallButton: Button? = null
    private var downloadCurrentState: String = UpdateDownloadService.STATE_IDLE
    private var downloadPopupDismissed = false
    private val downloadReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            if (intent?.action != UpdateDownloadService.ACTION_PROGRESS) return
            renderDownloadProgress(
                intent.getStringExtra(UpdateDownloadService.EXTRA_STATE) ?: UpdateDownloadService.STATE_IDLE,
                intent.getLongExtra(UpdateDownloadService.EXTRA_DOWNLOADED, 0L),
                intent.getLongExtra(UpdateDownloadService.EXTRA_TOTAL, 0L),
                intent.getIntExtra(UpdateDownloadService.EXTRA_PERCENT, 0),
                intent.getFloatExtra(UpdateDownloadService.EXTRA_SPEED, 0f),
                intent.getLongExtra(UpdateDownloadService.EXTRA_ETA, -1L),
                intent.getStringExtra(UpdateDownloadService.EXTRA_MESSAGE) ?: "Unduhan"
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ResponsiveUi(this, ResponsiveUi.DEFAULT_SCALE)
        database = KaraokeDatabase(this)
        updateChecker = UpdateChecker(this)
        getSharedPreferences(PERSONALIZATION_PREFS, MODE_PRIVATE).let { prefs ->
            selectedAvatar = prefs.getString(KEY_SELECTED_AVATAR, "Cowok") ?: "Cowok"
            selectedGenre = prefs.getString(KEY_SELECTED_GENRE, "Bebas") ?: "Bebas"
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
            window.statusBarColor = backgroundColor
            window.navigationBarColor = backgroundColor
        }
        buildScreen()
        // Periksa rilis sebelum dialog pemilihan avatar/genre ditampilkan.
        updateChecker.onAppForeground {
            if (!isFinishing && !activityDestroyed) showAvatarSelectionDialog()
        }
    }

    override fun onResume() {
        super.onResume()
        registerDownloadReceiver()
        restoreDownloadProgress(showTerminalPopup = false)
        // Saat aplikasi kembali dari latar belakang, cek update langsung dijalankan.
        // Pemeriksaan pertama sudah dilakukan sebelum dialog avatar/genre ditampilkan.
        if (::updateChecker.isInitialized && startupSelectionCompleted) updateChecker.onAppForeground()
    }

    override fun onPause() {
        if (::updateChecker.isInitialized) updateChecker.onAppBackground()
        super.onPause()
    }

    @Suppress("DEPRECATION")
    private fun registerDownloadReceiver() {
        if (downloadReceiverRegistered) return
        val filter = android.content.IntentFilter(UpdateDownloadService.ACTION_PROGRESS)
        ContextCompat.registerReceiver(
            this,
            downloadReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        downloadReceiverRegistered = true
    }

    private fun restoreDownloadProgress(showTerminalPopup: Boolean = false) {
        val prefs = getSharedPreferences(UpdateDownloadService.PREFS, MODE_PRIVATE)
        val state = prefs.getString(UpdateDownloadService.KEY_STATE, UpdateDownloadService.STATE_IDLE) ?: UpdateDownloadService.STATE_IDLE
        if (state == UpdateDownloadService.STATE_IDLE) return

        // Jangan pulihkan progres lama yang proses unduhannya sudah berhenti.
        val updatedAt = prefs.getLong(UpdateDownloadService.KEY_UPDATED, 0L)
        if (state == UpdateDownloadService.STATE_DOWNLOADING &&
            (updatedAt <= 0L || System.currentTimeMillis() - updatedAt > 60_000L)
        ) {
            clearRestoredDownloadState(prefs)
            return
        }

        // Status selesai hanya valid jika APK memang lebih baru dari aplikasi terpasang.
        if (state == UpdateDownloadService.STATE_COMPLETED) {
            val name = prefs.getString(UpdateDownloadService.KEY_NAME, "").orEmpty()
            val apk = File(updateChecker.downloadDirectory(), name)
            if (!updateChecker.isNewerApk(apk)) {
                clearRestoredDownloadState(prefs)
                return
            }
        }

        renderDownloadProgress(
            state,
            prefs.getLong(UpdateDownloadService.KEY_DOWNLOADED, 0L),
            prefs.getLong(UpdateDownloadService.KEY_TOTAL, 0L),
            prefs.getInt(UpdateDownloadService.KEY_PERCENT, 0),
            prefs.getFloat(UpdateDownloadService.KEY_SPEED, 0f),
            prefs.getLong(UpdateDownloadService.KEY_ETA, -1L),
            prefs.getString(UpdateDownloadService.KEY_MESSAGE, "Unduhan") ?: "Unduhan",
            showTerminalPopup
        )
    }

    private fun clearRestoredDownloadState(prefs: android.content.SharedPreferences) {
        prefs.edit()
            .putString(UpdateDownloadService.KEY_STATE, UpdateDownloadService.STATE_IDLE)
            .putLong(UpdateDownloadService.KEY_DOWNLOADED, 0L)
            .putLong(UpdateDownloadService.KEY_TOTAL, 0L)
            .putInt(UpdateDownloadService.KEY_PERCENT, 0)
            .putFloat(UpdateDownloadService.KEY_SPEED, 0f)
            .putLong(UpdateDownloadService.KEY_ETA, -1L)
            .putString(UpdateDownloadService.KEY_MESSAGE, "Belum ada unduhan aktif")
            .putLong(UpdateDownloadService.KEY_UPDATED, System.currentTimeMillis())
            .remove(UpdateDownloadService.KEY_VERSION)
            .remove(UpdateDownloadService.KEY_NAME)
            .apply()
        downloadCurrentState = UpdateDownloadService.STATE_IDLE
    }

    private fun renderDownloadProgress(
        state: String,
        downloaded: Long,
        total: Long,
        percent: Int,
        speed: Float,
        eta: Long,
        message: String,
        showTerminalPopup: Boolean = true
    ) {
        if (activityDestroyed || isFinishing) return
        val previousState = downloadCurrentState
        if (state == UpdateDownloadService.STATE_COMPLETED) {
            val prefs = getSharedPreferences(UpdateDownloadService.PREFS, MODE_PRIVATE)
            val name = prefs.getString(UpdateDownloadService.KEY_NAME, "").orEmpty()
            if (!updateChecker.isNewerApk(File(updateChecker.downloadDirectory(), name))) {
                clearRestoredDownloadState(prefs)
                downloadDialog?.dismiss()
                return
            }
        }
        downloadCurrentState = state
        if (state == UpdateDownloadService.STATE_DOWNLOADING &&
            previousState != UpdateDownloadService.STATE_DOWNLOADING &&
            previousState != UpdateDownloadService.STATE_PAUSED) {
            downloadPopupDismissed = false
        }
        if (showTerminalPopup &&
            (state == UpdateDownloadService.STATE_COMPLETED || state == UpdateDownloadService.STATE_FAILED) &&
            previousState != state) {
            downloadPopupDismissed = false
        }
        val active = state == UpdateDownloadService.STATE_DOWNLOADING || state == UpdateDownloadService.STATE_PAUSED
        val terminalEvent = showTerminalPopup &&
            (state == UpdateDownloadService.STATE_COMPLETED || state == UpdateDownloadService.STATE_FAILED)
        if (downloadDialog == null && !downloadPopupDismissed && (active || terminalEvent)) {
            createDownloadDialog()
        }

        // Apply values after dialog creation so restored progress is never reset to 0%.
        val safePercent = percent.coerceIn(0, 100)
        downloadProgress?.progress = safePercent
        downloadPercent?.text = safePercent.toString() + "%"
        val totalText = if (total > 0L) formatDownloadSize(total) else "Belum diketahui"
        val speedText = if (speed > 0f && state == UpdateDownloadService.STATE_DOWNLOADING)
            formatDownloadSize(speed.toLong()) + "/dtk" else "—"
        val etaText = if (eta >= 0L && state == UpdateDownloadService.STATE_DOWNLOADING) formatDuration(eta) else "—"
        downloadDetails?.text = "Terunduh  " + formatDownloadSize(downloaded) + " / " + totalText +
            "\nKecepatan  " + speedText + "\nEstimasi  " + etaText
        downloadStatus?.text = when (state) {
            UpdateDownloadService.STATE_PAUSED -> "UNDUHAN DIJEDA"
            UpdateDownloadService.STATE_COMPLETED -> "PEMBARUAN SIAP DIPASANG"
            UpdateDownloadService.STATE_FAILED -> "UNDUHAN GAGAL  •  " + message
            UpdateDownloadService.STATE_CANCELLED -> "UNDUHAN DIBATALKAN"
            else -> "SEDANG MENGUNDUH  •  " + message
        }
        downloadPauseButton?.text = if (state == UpdateDownloadService.STATE_PAUSED) "Lanjutkan" else "Jeda"
        downloadPauseButton?.visibility = if (active) View.VISIBLE else View.GONE
        downloadCancelButton?.visibility = if (active) View.VISIBLE else View.GONE
        downloadInstallButton?.visibility = if (state == UpdateDownloadService.STATE_COMPLETED) View.VISIBLE else View.GONE

        // Perbarui daftar APK ketika unduhan baru benar-benar selesai disimpan.
        if (state == UpdateDownloadService.STATE_COMPLETED &&
            previousState != UpdateDownloadService.STATE_COMPLETED &&
            activeSection == 3
        ) {
            showSettings()
        }

        downloadDialog?.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.88f).toInt().coerceAtMost(ui.dp(560)),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun createDownloadDialog() {
        val dialog = Dialog(this)
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(22), ui.dp(20), ui.dp(22), ui.dp(18))
            setBackgroundDrawable(android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(19, 23, 36), Color.rgb(29, 27, 52), Color.rgb(18, 25, 38))
            ).apply {
                cornerRadius = ui.dp(24).toFloat()
                setStroke(ui.dp(1), Color.rgb(76, 75, 112))
            })
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val brand = TextView(this).apply {
            text = "iO"
            textSize = ui.sp(if (ui.isCompactPhone) 11f else 16f)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setBackgroundDrawable(android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(KoroTheme.accent, KoroTheme.cyan)
            ).apply { cornerRadius = ui.dp(11).toFloat() })
        }
        header.addView(brand, LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)))
        val heading = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(11), 0, 0, 0) }
        heading.addView(TextView(this).apply {
            text = "iOKORO-KOROTV"
            textSize = ui.sp(11f)
            setTextColor(KoroTheme.cyan)
            typeface = Typeface.DEFAULT_BOLD
        })
        heading.addView(TextView(this).apply {
            text = "Pembaruan aplikasi"
            textSize = ui.sp(17f)
            setTextColor(KoroTheme.textPrimary)
            typeface = Typeface.DEFAULT_BOLD
        })
        header.addView(heading, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val close = TextView(this).apply {
            text = "×"
            textSize = ui.sp(27f)
            gravity = Gravity.CENTER
            setTextColor(KoroTheme.textSecondary)
            isFocusable = true
            isClickable = true
            contentDescription = "Tutup popup, unduhan tetap berjalan"
            bindPopupFocusOutline(this, 22)
            setOnClickListener { dismissDownloadPopup() }
        }
        header.addView(close, LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)))
        outer.addView(header)

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16))
            setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(29, 34, 51))
                cornerRadius = ui.dp(18).toFloat()
                setStroke(ui.dp(1), Color.rgb(58, 66, 91))
            })
        }
        downloadStatus = TextView(this).apply {
            text = "MENYIAPKAN UNDUHAN"
            textSize = ui.sp(10f)
            setTextColor(KoroTheme.cyan)
            typeface = Typeface.DEFAULT_BOLD
        }
        statusCard.addView(downloadStatus)
        downloadPercent = TextView(this).apply {
            text = "0%"
            textSize = ui.sp(34f)
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, ui.dp(8), 0, ui.dp(12))
        }
        statusCard.addView(downloadPercent)
        downloadProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressDrawable = android.graphics.drawable.LayerDrawable(arrayOf(
                android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.rgb(54, 61, 81))
                    cornerRadius = ui.dp(8).toFloat()
                },
                android.graphics.drawable.ClipDrawable(
                    android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                        intArrayOf(KoroTheme.accent, KoroTheme.cyan)
                    ).apply { cornerRadius = ui.dp(8).toFloat() },
                    Gravity.LEFT,
                    android.graphics.drawable.ClipDrawable.HORIZONTAL
                )
            )).apply {
                setId(0, android.R.id.background)
                setId(1, android.R.id.progress)
            }
        }
        statusCard.addView(downloadProgress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(9)))
        downloadDetails = TextView(this).apply {
            text = "Terunduh  0 B\nKecepatan  —\nEstimasi  —"
            textSize = ui.sp(11f)
            setTextColor(KoroTheme.textSecondary)
            setPadding(0, ui.dp(13), 0, 0)
            setLineSpacing(ui.dp(3).toFloat(), 1f)
        }
        statusCard.addView(downloadDetails)
        val statusParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        statusParams.topMargin = ui.dp(20)
        outer.addView(statusCard, statusParams)

        // Pada HP, tombol aksi ditumpuk vertikal agar tombol Instal tidak terjepit
        // oleh tiga kolom sempit atau tertutup area bawah dialog.
        val compactPhone = ui.isCompactPhone
        val actions = LinearLayout(this).apply {
            orientation = if (compactPhone) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        downloadPauseButton = popupActionButton("Jeda", true) {
            sendDownloadCommand(if (downloadCurrentState == UpdateDownloadService.STATE_PAUSED) UpdateDownloadService.ACTION_RESUME else UpdateDownloadService.ACTION_PAUSE)
        }
        downloadCancelButton = popupActionButton("Batalkan", false) {
            sendDownloadCommand(UpdateDownloadService.ACTION_CANCEL)
        }
        downloadInstallButton = popupActionButton("Instal", true) {
            val fileName = getSharedPreferences(UpdateDownloadService.PREFS, MODE_PRIVATE)
                .getString(UpdateDownloadService.KEY_NAME, "") ?: ""
            dismissDownloadPopup()
            updateChecker.install(java.io.File(updateChecker.downloadDirectory(), fileName))
        }.apply {
            visibility = View.GONE
            isEnabled = true
            isClickable = true
            isFocusable = true
            contentDescription = "Instal pembaruan aplikasi"
        }
        if (compactPhone) {
            val phoneActionHeight = ui.touchHeight(48)
            actions.addView(downloadPauseButton, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, phoneActionHeight
            ))
            actions.addView(downloadCancelButton, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, phoneActionHeight
            ).apply { topMargin = ui.dp(8) })
            actions.addView(downloadInstallButton, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, phoneActionHeight
            ).apply { topMargin = ui.dp(8) })
        } else {
            actions.addView(downloadPauseButton, LinearLayout.LayoutParams(0, ui.touchHeight(48), 1f))
            actions.addView(downloadCancelButton, LinearLayout.LayoutParams(0, ui.touchHeight(48), 1f).apply { leftMargin = ui.dp(10) })
            actions.addView(downloadInstallButton, LinearLayout.LayoutParams(0, ui.touchHeight(48), 1f).apply { leftMargin = ui.dp(10) })
        }
        val actionParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        actionParams.topMargin = ui.dp(14)
        outer.addView(actions, actionParams)

        val footer = TextView(this).apply {
            text = "TUTUP"
            textSize = ui.sp(11f)
            gravity = Gravity.CENTER
            setTextColor(KoroTheme.textSecondary)
            typeface = Typeface.DEFAULT_BOLD
            isFocusable = true
            isClickable = true
            setPadding(0, ui.dp(14), 0, ui.dp(5))
            bindPopupFocusOutline(this, 10)
            setOnClickListener { dismissDownloadPopup() }
        }
        outer.addView(footer)
        if (isCopyTextEnabled()) {
            downloadStatus?.setTextIsSelectable(true)
            downloadPercent?.setTextIsSelectable(true)
            downloadDetails?.setTextIsSelectable(true)
        }
        dialog.setContentView(outer)
        dialog.setOnDismissListener {
            downloadPopupDismissed = true
            downloadDialog = null
            downloadProgress = null
            downloadPercent = null
            downloadDetails = null
            downloadStatus = null
            downloadPauseButton = null
            downloadCancelButton = null
            downloadInstallButton = null
        }
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        dialog.window?.attributes = dialog.window?.attributes?.apply { dimAmount = 0.72f }
        dialog.setCancelable(true)
        downloadDialog = dialog
        val activeDownload = downloadCurrentState == UpdateDownloadService.STATE_DOWNLOADING ||
            downloadCurrentState == UpdateDownloadService.STATE_PAUSED
        downloadPauseButton?.visibility = if (activeDownload) View.VISIBLE else View.GONE
        downloadCancelButton?.visibility = if (activeDownload) View.VISIBLE else View.GONE
        val completedName = getSharedPreferences(UpdateDownloadService.PREFS, MODE_PRIVATE)
            .getString(UpdateDownloadService.KEY_NAME, "").orEmpty()
        val installReady = downloadCurrentState == UpdateDownloadService.STATE_COMPLETED &&
            updateChecker.isNewerApk(File(updateChecker.downloadDirectory(), completedName))
        downloadInstallButton?.visibility = if (installReady) View.VISIBLE else View.GONE
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.88f).toInt().coerceAtMost(ui.dp(560)),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        // Dialog uses its own window: wait until that window is attached and focused
        // before requesting the initial D-pad target so its focus outline is drawn.
        val initialFocusTarget = when (downloadCurrentState) {
            UpdateDownloadService.STATE_COMPLETED -> downloadInstallButton
            UpdateDownloadService.STATE_DOWNLOADING,
            UpdateDownloadService.STATE_PAUSED -> downloadPauseButton
            else -> footer
        }
        dialog.window?.decorView?.post {
            initialFocusTarget?.takeIf { it.isShown && it.isEnabled }?.requestFocus()
        }
        KoroMotion.animateIn(outer, 0L, 12f)
    }

    private fun showVideoActionDialog(item: KaraokeSearchResult) {
        val focusReturnTarget = currentFocus
        val dialog = Dialog(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(20), ui.dp(18), ui.dp(20), ui.dp(18))
            setBackgroundDrawable(rounded(KoroTheme.surface, 20))
        }
        panel.addView(label("Pilih tindakan", if (ui.isCompactPhone) 15 else 19, KoroTheme.textPrimary, true))
        panel.addView(label(item.title, if (ui.isCompactPhone) 11 else 13, KoroTheme.textSecondary, false).apply {
            maxLines = 2
            setPadding(0, ui.dp(6), 0, ui.dp(14))
        })
        val queueButton = popupActionButton("Tambahkan ke Antrian", true) {
            dialog.dismiss()
            val added = database.addToQueue(item.videoId, item.title, item.channelName)
            refreshQueueUi()
            toast(if (added) "Ditambahkan ke antrian" else "Video sudah ada di antrian")
        }.apply {
            isFocusableInTouchMode = true
            contentDescription = "Tambahkan ke Antrian"
        }
        panel.addView(queueButton, ViewGroup.LayoutParams.MATCH_PARENT, ui.touchHeight(if (ui.isCompactPhone) 44 else 50))
        val playButton = popupActionButton("Putar Sekarang", false) {
            dialog.dismiss()
            playNow(item)
        }.apply {
            isFocusableInTouchMode = true
            contentDescription = "Putar Sekarang"
        }
        val playButtonParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ui.touchHeight(if (ui.isCompactPhone) 44 else 50)
        ).apply { topMargin = ui.dp(9) }
        panel.addView(playButton, playButtonParams)
        dialog.setContentView(panel)
        dialog.setOnDismissListener {
            // Kembalikan fokus ke pemicu dialog jika masih berada di hierarki aktif.
            val target = focusReturnTarget
            target?.post {
                if (target.isShown && target.isEnabled && target.parent != null) {
                    target.requestFocus()
                } else {
                    firstFocusable(content)?.requestFocus()
                }
            }
        }
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
            dialog.window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.88f).toInt().coerceAtMost(ui.dp(460)),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            queueButton.requestFocus()
            KoroMotion.animateIn(panel, 0L, ui.px(10).toFloat(), 260L)
        }
        dialog.show()
    }

    private fun refreshQueueUi() {
        playerPanel.setUpcomingQueue(database.getQueue())
        scheduleUpcomingPrefetch()
        refreshUpcomingVideoPreview()
        if (activeSection == 1) showQueue()
    }

    private fun youtubeThumbnailUrl(videoUrl: String): String? {
        val value = videoUrl.trim()
        val directId = value.takeIf { it.matches(Regex("[A-Za-z0-9_-]{6,20}")) }
        val uri = runCatching { android.net.Uri.parse(value) }.getOrNull()
        val host = uri?.host?.lowercase().orEmpty()
        val videoId = directId ?: when {
            host == "youtu.be" -> uri?.lastPathSegment
            host == "youtube.com" || host.endsWith(".youtube.com") ||
                host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com") -> uri?.let { parsed ->
                parsed.getQueryParameter("v")
                    ?: parsed.pathSegments.firstOrNull { it == "shorts" || it == "embed" || it == "live" }
                        ?.let { marker ->
                            val segments = parsed.pathSegments
                            segments.getOrNull(segments.indexOf(marker) + 1)
                        }
            }
            else -> null
        }?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{6,20}")) } ?: return null
        return "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
    }

    private fun refreshUpcomingVideoPreview() {
        if (!::playerPanel.isInitialized) return
        val queuedItems = database.getQueue()
        val activeNext = activeQueue.getOrNull(activeQueueIndex + 1)
            ?.takeIf { candidate -> queuedItems.any { it.videoId == candidate.videoId } }
        val queuedNext = activeNext ?: queuedItems.firstOrNull()
        if (queuedNext != null) {
            playerPanel.setUpcomingVideo(
                queuedNext.title,
                youtubeThumbnailUrl(queuedNext.videoId)
            )
            return
        }

        val currentId = currentPlaybackItem?.videoId
        val currentIndex = recommendationItems.indexOfFirst { it.videoId == currentId }
        val nextRecommendation = if (currentIndex >= 0) {
            recommendationItems.drop(currentIndex + 1).firstOrNull { it.videoId != currentId }
                ?: recommendationItems.firstOrNull { it.videoId != currentId }
        } else {
            recommendationItems.firstOrNull { it.videoId != currentId }
        }
        playerPanel.setUpcomingVideo(
            nextRecommendation?.title,
            nextRecommendation?.thumbnailUrl ?: nextRecommendation?.let { youtubeThumbnailUrl(it.videoId) }
        )
    }

    private fun playNow(item: KaraokeSearchResult) {
        database.removeFromQueueByVideoId(item.videoId)
        refreshQueueUi()
        activeQueue = emptyList()
        activeQueueIndex = -1
        resolveAndPlay(item)
    }

    private fun bindPopupFocusOutline(view: View, cornerDp: Int) {
        val base: android.graphics.drawable.GradientDrawable =
            (view.background as? android.graphics.drawable.GradientDrawable)
                ?.constantState?.newDrawable()?.mutate() as? android.graphics.drawable.GradientDrawable
                ?: android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.TRANSPARENT)
                    cornerRadius = ui.dp(cornerDp).toFloat()
                }
        view.setOnFocusChangeListener { target, focused ->
            val drawable: android.graphics.drawable.GradientDrawable =
                (base.constantState?.newDrawable()?.mutate() as? android.graphics.drawable.GradientDrawable)
                    ?: android.graphics.drawable.GradientDrawable().apply {
                        setColor(Color.TRANSPARENT)
                    }
            drawable.cornerRadius = ui.dp(cornerDp).toFloat()
            drawable.setStroke(
                if (focused) ui.dp(2) else 0,
                if (focused) Color.WHITE else Color.TRANSPARENT
            )
            target.setBackgroundDrawable(drawable)
            target.animate().cancel()
            target.animate()
                .scaleX(if (focused) ui.focusScale else 1f)
                .scaleY(if (focused) ui.focusScale else 1f)
                .alpha(if (focused) 1f else 0.92f)
                .setDuration(ui.focusDurationMs)
                .start()
            target.invalidate()
        }
    }

    private fun popupActionButton(title: String, primary: Boolean, action: () -> Unit): Button {
        return Button(this).apply {
            text = title
            textSize = ui.sp(12f)
            isAllCaps = false
            isFocusable = true
            setTextColor(Color.WHITE)
            setBackgroundDrawable(android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                if (primary) intArrayOf(KoroTheme.accent, Color.rgb(93, 78, 210))
                else intArrayOf(Color.rgb(56, 62, 81), Color.rgb(45, 51, 68))
            ).apply { cornerRadius = ui.dp(13).toFloat() })
            bindPopupFocusOutline(this, 13)
            setOnClickListener { action() }
            // Focus animation is combined inside bindPopupFocusOutline so its listener is not overwritten.
            KoroMotion.bindPress(this)
        }
    }

    private fun dismissDownloadPopup() {
        downloadPopupDismissed = true
        downloadDialog?.dismiss()
    }

    private fun sendDownloadCommand(action: String) {
        val command = Intent(this, UpdateDownloadService::class.java).setAction(action)
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(command) else startService(command)
        } catch (error: Exception) {
            toast("Aksi unduhan gagal: " + (error.message ?: "kesalahan"))
        }
    }

    private fun formatDownloadSize(bytes: Long): String = if (bytes >= 1024L * 1024L)
        String.format("%.1f MB", bytes / (1024f * 1024f))
    else if (bytes >= 1024L) String.format("%.0f KB", bytes / 1024f) else bytes.toString() + " B"

    private fun formatDuration(seconds: Long): String = when {
        seconds >= 3600 -> (seconds / 3600).toString() + "j " + ((seconds % 3600) / 60) + "m"
        seconds >= 60 -> (seconds / 60).toString() + "m " + (seconds % 60) + "d"
        else -> seconds.toString() + " detik"
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(backgroundColor)
            isFocusable = true
            isFocusableInTouchMode = true
        }
        rootLayout = root
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.gap(14), ui.gap(8), ui.gap(14), ui.gap(8))
            setBackgroundColor(KoroTheme.header)
        }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val logo = TextView(this@MainActivity).apply {
                text = "▶"
                textSize = ui.sp(22f)
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setBackgroundDrawable(GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    intArrayOf(Color.rgb(111, 73, 255), Color.rgb(226, 55, 205), Color.rgb(255, 153, 83))).apply {
                    cornerRadius = ui.dp(15).toFloat()
                })
            }
            addView(logo, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
            val brandText = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                addView(label("iOKoro-KoroTV", if (ui.isCompactPhone) 12 else 18, KoroTheme.textPrimary, true))
                addView(label("Karaoke & Media Player", 9, KoroTheme.textSecondary, false))
            }
            addView(brandText, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = ui.dp(9) })
            KoroMotion.animateIn(logo, 80L, ui.px(5).toFloat(), 300L)
            KoroMotion.animateIn(brandText, 130L, ui.px(4).toFloat(), 320L)
        }
        header.addView(brand, LinearLayout.LayoutParams(ui.dp(if (ui.isCompactPhone) 142 else 238), ui.dp(54)))
        val navScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            isSmoothScrollingEnabled = true
            clipChildren = false
        }
        val navContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 0)
        }
        val titles = listOf("⌂ Beranda", "♫ Antrian", "♡ Favorit")
        navItems = titles.mapIndexed { index, title ->
            label(title, 14, if (index == 0) KoroTheme.textPrimary else KoroTheme.textSecondary, true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8))
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                setBackgroundDrawable(focusBackground(if (index == 0) accent else Color.TRANSPARENT, 18))
                setOnFocusChangeListener { focusedView, hasFocus ->
                    KoroMotion.animateFocus(focusedView, hasFocus, 1.045f, 155L)
                    if (hasFocus) {
                        navScroll.post {
                            val targetX = (focusedView.left - ui.dp(12)).coerceAtLeast(0)
                            navScroll.smoothScrollTo(targetX, 0)
                        }
                    }
                }
                KoroMotion.animateFocus(this, index == activeSection, 1.025f, 180L)
                setOnClickListener { showSection(index) }
            }.also {
                navContainer.addView(it, LinearLayout.LayoutParams(ui.dp(150), ui.touchHeight(46)))
            }
        }
        navScroll.addView(navContainer, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        header.addView(navScroll, LinearLayout.LayoutParams(0, ui.dp(54), 1f))
        val clock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(label(java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date()),
                if (ui.isCompactPhone) 11 else 19, KoroTheme.textPrimary, true).apply { gravity = Gravity.CENTER })
            addView(label(java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date()),
                8, KoroTheme.textSecondary, false).apply { gravity = Gravity.CENTER })
        }
        header.addView(clock, LinearLayout.LayoutParams(ui.dp(if (ui.isCompactPhone) 48 else 76), ui.dp(50)))
        settingsIcon = KoroGearIconView(this).apply {
            contentDescription = "Pengaturan"
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            setPadding(ui.dp(13), ui.dp(13), ui.dp(13), ui.dp(13))
            setIconColors(KoroTheme.textSecondary, KoroTheme.header)
            setBackgroundDrawable(focusBackground(Color.TRANSPARENT, 16))
            setOnClickListener { showSection(3) }
        }
        header.addView(settingsIcon, LinearLayout.LayoutParams(ui.dp(50), ui.touchHeight(50)).apply {
            leftMargin = ui.dp(6)
        })
        headerView = header
        root.addView(header, ViewGroup.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            isFocusable = false
        }
        playerPanel = PersistentPlayerPanel(this, ui)
        playerPanel.onLoadUpcomingThumbnail = { url, image -> loadThumbnail(url, image) }
        playerPanel.onPrevious = { playPreviousInQueue() }
        playerPanel.onNext = { playNextInQueue() }
        playerPanel.onPlaybackCompleted = { showKaraokeCelebration() }
        playerPanel.onRequestFullscreen = { enterPlayerFullscreen() }
        playerPanel.onRequestExitFullscreen = { exitPlayerFullscreen() }
        playerPanel.canAutoEnterFullscreen = {
            !activityDestroyed &&
                !isFinishing &&
                activeSearchInput?.hasFocus() != true &&
                !isSoftKeyboardVisible()
        }
        playerPanel.onQueueItemSelected = { selected ->
            showVideoActionDialog(
                KaraokeSearchResult(selected.videoId, selected.title, selected.channel, null, null,
                    dev.andikune.iokorokorotv.youtube.KaraokeQuery.classify(selected.title))
            )
        }
        body.addView(playerPanel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, ui.playerWeight))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            isFocusable = false
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            setPadding(if (ui.isCompactPhone) ui.gap(7) else ui.gap(14), if (ui.isCompactPhone) ui.gap(7) else ui.gap(14), if (ui.isCompactPhone) ui.gap(7) else ui.gap(14), if (ui.isCompactPhone) ui.gap(12) else ui.gap(24))
        }
        content.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View?, child: View?) {
                if (child != null && isCopyTextEnabled()) {
                    applyDeveloperTextSelection(child, true)
                }
            }

            override fun onChildViewRemoved(parent: View?, child: View?) = Unit
        })
        homeScroll = scroll
        scroll.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        body.addView(scroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, ui.contentWeight))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        // Seluruh UI ditempatkan pada satu kanvas TV 16:9 (960 x 540 dp).
        // Kanvas diperkecil proporsional agar seluruh tampilan masuk ke layar perangkat.
        val tvCanvas = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            addView(root, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ))
        }
        val host = DeveloperGestureFrameLayout(this) { scale ->
            getSharedPreferences(UI_SETTINGS_PREFS, MODE_PRIVATE).edit()
                .putFloat(KEY_UI_SCALE, scale)
                .apply()
        }.apply {
            setGestureEnabled(isGestureEnabled())
            setScaleFactor(loadUiScale())
            addView(tvCanvas, FrameLayout.LayoutParams(
                ui.px(ResponsiveUi.TV_CANVAS_WIDTH_DP),
                ui.px(ResponsiveUi.TV_CANVAS_HEIGHT_DP),
                Gravity.CENTER
            ))
        }
        gestureHost = host
        setContentView(host)
        val focusBorderOverlay = DpadFocusBorderOverlay(this).apply {
            isClickable = false
            isFocusable = false
            ViewCompat.setImportantForAccessibility(this, ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO)
        }
        host.addView(focusBorderOverlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        focusActivityListener = android.view.ViewTreeObserver.OnGlobalFocusChangeListener { _, newFocus ->
            val borderTarget = newFocus?.takeIf { candidate ->
                isDescendantOf(candidate, host) &&
                    candidate !== playerPanel &&
                    !playerPanel.isVideoSurfaceFocusTarget(candidate) &&
                    candidate.width < host.width * 0.90f &&
                    candidate.height < host.height * 0.65f
            }
            focusBorderOverlay.setFocusedView(borderTarget)
            if (newFocus != null && ::playerPanel.isInitialized) {
                // Perpindahan fokus tetap dihitung sebagai aktivitas, termasuk di pemutar.
                playerPanel.registerUserActivity()
            }
        }
        root.viewTreeObserver.addOnGlobalFocusChangeListener(focusActivityListener)
        // Redraw border whenever any nested list scrolls; this keeps its bounds aligned.
        host.viewTreeObserver.addOnScrollChangedListener {
            focusBorderOverlay.invalidate()
        }
        host.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            focusBorderOverlay.invalidate()
        }
        playerPanel.attachUpcomingPreviewToScreen(tvCanvas)
        showHome()
        navItems.firstOrNull()?.requestFocus()
        // Dialog avatar ditampilkan setelah pemeriksaan update awal selesai.
    }

    private fun showAvatarSelectionDialog() {
        if (isFinishing || activityDestroyed) return
        val dialog = Dialog(this)
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            setBackgroundDrawable(rounded(KoroTheme.surface, 22))
        }
        outer.addView(label("PILIH AVATAR", if (ui.isCompactPhone) 13 else 19, KoroTheme.textPrimary, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, ui.dp(3), 0, ui.dp(4))
        })
        outer.addView(label("Pilih avatar untuk menyesuaikan rekomendasi karaoke", if (ui.isCompactPhone) 8 else 11, KoroTheme.textSecondary, false).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, ui.dp(12))
        })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val avatars = listOf(
            Triple("Cowok", Color.rgb(103, 178, 255), "cowok"),
            Triple("Cewek", Color.rgb(245, 145, 190), "cewek"),
            Triple("Pasangan", Color.rgb(183, 153, 255), "pasangan"),
            Triple("Grup", Color.rgb(111, 218, 174), "grup")
        )
        avatars.forEachIndexed { index, (title, tint, kind) ->
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                setPadding(ui.dp(2), ui.dp(2), ui.dp(2), ui.dp(2))
                setBackgroundDrawable(focusBackground(Color.TRANSPARENT, 13))
                contentDescription = "Pilih avatar $title"
            }
            val avatarIconRes = when (kind) {
                "cowok" -> R.drawable.avatar_man_external
                "cewek" -> R.drawable.avatar_woman_external
                "pasangan" -> R.drawable.avatar_couple_external
                else -> R.drawable.avatar_group_external
            }
            val avatarIcon = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "Ikon avatar $title"
                setImageResource(avatarIconRes)
            }
            val glow = AvatarGlowFrame(this).apply {
                addView(avatarIcon, FrameLayout.LayoutParams(
                    ui.dp(if (ui.isCompactPhone) 43 else 68),
                    ui.dp(if (ui.isCompactPhone) 43 else 68),
                    Gravity.CENTER
                ))
            }
            tile.addView(glow, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ui.dp(if (ui.isCompactPhone) 61 else 91)
            ))
            tile.addView(label(title, if (ui.isCompactPhone) 8 else 12, KoroTheme.textPrimary, true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, ui.dp(5), 0, ui.dp(2))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            tile.setOnClickListener {
                selectedAvatar = title
                getSharedPreferences(PERSONALIZATION_PREFS, MODE_PRIVATE).edit()
                    .putString(KEY_SELECTED_AVATAR, selectedAvatar).apply()
                dialog.dismiss()
                showGenreSelectionDialog(selectedAvatar)
            }
            KoroMotion.bindFocus(tile, 1.045f, 150L)
            KoroMotion.animateIn(tile, index * 45L, ui.dp(7).toFloat(), 230L)
            row.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = ui.dp(2)
                rightMargin = ui.dp(2)
            })
        }
        outer.addView(row, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.setContentView(outer)
        dialog.setCancelable(false)
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.96f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        (row.getChildAt(0) as? View)?.requestFocus()
    }

    private fun genresForAvatar(avatar: String): List<String> {
        val all = listOf(
            "Bebas", "Pop Indonesia", "Dangdut", "Koplo", "Pop Barat", "Pop Korea",
            "Rock", "Slow Rock", "Lagu Lawas", "Akustik", "Campursari", "Keroncong",
            "Lagu Daerah", "Lagu Galau", "Lagu Romantis", "Duet", "Lagu Pesta",
            "Reggae", "R&B", "Hip-Hop", "Rap", "Metal", "Jazz", "Blues",
            "Religi", "Mandarin", "Jepang", "India", "Disco", "EDM", "Remix",
            "Soundtrack Film", "Anak-anak", "Country", "Instrumental"
        )
        val priority = when (avatar) {
            "Cewek" -> listOf(
                "Bebas", "Pop Indonesia", "Pop Barat", "Pop Korea", "Dangdut", "Lagu Galau",
                "Lagu Romantis", "Slow Rock", "Akustik", "Lagu Lawas", "R&B", "Koplo",
                "India", "Jepang", "Mandarin", "Religi"
            )
            "Pasangan" -> listOf(
                "Bebas", "Pop Indonesia", "Duet", "Lagu Romantis", "Dangdut", "Pop Barat",
                "Slow Rock", "Koplo", "Pop Korea", "Akustik", "Lagu Lawas", "Campursari",
                "Soundtrack Film", "India", "Jepang", "Mandarin"
            )
            "Grup" -> listOf(
                "Bebas", "Dangdut", "Koplo", "Lagu Pesta", "Pop Indonesia", "Pop Barat",
                "Rock", "Lagu Daerah", "Campursari", "Lagu Lawas", "Reggae", "Disco",
                "Remix", "Hip-Hop", "Anak-anak", "Religi"
            )
            else -> listOf(
                "Bebas", "Dangdut", "Pop Indonesia", "Koplo", "Rock", "Slow Rock",
                "Pop Barat", "Campursari", "Lagu Lawas", "Akustik", "Reggae", "Hip-Hop",
                "Metal", "Religi", "Jazz", "Blues"
            )
        }
        return priority + all.filterNot { it in priority }
    }

    private fun showGenreSelectionDialog(avatar: String) {
        if (isFinishing || activityDestroyed) return
        val dialog = Dialog(this)
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(10))
            setBackgroundDrawable(rounded(KoroTheme.surface, 22))
        }
        outer.addView(label("PILIH GENRE KARAOKE", if (ui.isCompactPhone) 12 else 18, KoroTheme.textPrimary, true).apply {
            gravity = Gravity.CENTER
        })
        outer.addView(label("Avatar $avatar • Genre pilihan menjadi prioritas rekomendasi", if (ui.isCompactPhone) 8 else 11, KoroTheme.textSecondary, false).apply {
            gravity = Gravity.CENTER
            setPadding(0, ui.dp(4), 0, ui.dp(10))
        })
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val genres = genresForAvatar(avatar)
        genres.chunked(4).forEachIndexed { rowIndex, group ->
            val genreRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            group.forEachIndexed { columnIndex, genre ->
                val tile = TextView(this).apply {
                    text = genre
                    textSize = ui.sp(if (ui.isCompactPhone) 8.5f else 11f)
                    setTextColor(KoroTheme.textPrimary)
                    typeface = if (genre == "Bebas") Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    gravity = Gravity.CENTER
                    maxLines = 2
                    isFocusable = true
                    isFocusableInTouchMode = true
                    isClickable = true
                    setPadding(ui.dp(3), ui.dp(4), ui.dp(3), ui.dp(4))
                    setBackgroundDrawable(rounded(
                        if (genre == selectedGenre) KoroTheme.accentPressed else KoroTheme.surfaceRaised, 12
                    ))
                    contentDescription = "Pilih genre $genre"
                    setOnClickListener {
                        selectedGenre = genre
                        getSharedPreferences(PERSONALIZATION_PREFS, MODE_PRIVATE).edit()
                            .putString(KEY_SELECTED_AVATAR, selectedAvatar)
                            .putString(KEY_SELECTED_GENRE, selectedGenre)
                            .apply()
                        dialog.dismiss()
                        startupSelectionCompleted = true
                        recommendationScrollY = 0
                        recommendationFocusedVideoId = null
                        recommendationsLoading = false
                        loadRecommendations(retry = true)
                        // Jalankan pemeriksaan pertama setelah popup pemilihan awal selesai.
                        updateChecker.onAppForeground()
                    }
                }
                bindPopupFocusOutline(tile, 12)
                KoroMotion.animateIn(tile, (rowIndex * 4 + columnIndex) * 18L, ui.dp(4).toFloat(), 190L)
                genreRow.addView(tile, LinearLayout.LayoutParams(0, ui.dp(if (ui.isCompactPhone) 43 else 54), 1f).apply {
                    leftMargin = ui.dp(3)
                    rightMargin = ui.dp(3)
                    bottomMargin = ui.dp(6)
                })
            }
            repeat(4 - group.size) {
                genreRow.addView(View(this), LinearLayout.LayoutParams(0, ui.dp(if (ui.isCompactPhone) 43 else 54), 1f))
            }
            grid.addView(genreRow)
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            addView(grid, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        outer.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ui.dp(if (ui.isCompactPhone) 218 else 286)
        ))
        val back = popupActionButton("‹  Kembali ke Avatar", false) {
            dialog.dismiss()
            showAvatarSelectionDialog()
        }
        outer.addView(back, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.touchHeight(42)).apply {
            topMargin = ui.dp(7)
        })
        dialog.setContentView(outer)
        dialog.setCancelable(false)
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.96f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        grid.getChildAt(0)?.let { firstRow ->
            (firstRow as? ViewGroup)?.getChildAt(0)?.requestFocus()
        }
    }

    private fun recommendationGenreKeywords(genre: String): List<String> = when (genre) {
        "Dangdut" -> listOf("dangdut")
        "Koplo" -> listOf("koplo", "kendang")
        "Pop Indonesia" -> listOf("pop indonesia", "lagu indonesia", "indonesia pop")
        "Pop Barat" -> listOf("pop barat", "western", "english")
        "Pop Korea" -> listOf("kpop", "k-pop", "korea")
        "Slow Rock" -> listOf("slow rock", "slowrock")
        "Rock" -> listOf("rock")
        "Campursari" -> listOf("campursari")
        "Keroncong" -> listOf("keroncong")
        "Lagu Daerah" -> listOf("lagu daerah", "daerah")
        "Lagu Galau" -> listOf("galau", "sad song")
        "Lagu Romantis" -> listOf("romantis", "romantic", "love song")
        "Duet" -> listOf("duet")
        "Lagu Pesta" -> listOf("party", "pesta")
        "Reggae" -> listOf("reggae")
        "R&B" -> listOf("r&b", "rnb")
        "Hip-Hop" -> listOf("hip hop", "hip-hop")
        "Rap" -> listOf("rap")
        "Metal" -> listOf("metal")
        "Jazz" -> listOf("jazz")
        "Blues" -> listOf("blues")
        "Religi" -> listOf("religi", "rohani", "islami")
        "Mandarin" -> listOf("mandarin", "chinese")
        "Jepang" -> listOf("jepang", "japanese", "j-pop", "jpop")
        "India" -> listOf("india", "hindi", "bollywood")
        "Disco" -> listOf("disco")
        "EDM" -> listOf("edm", "electronic dance")
        "Remix" -> listOf("remix")
        "Soundtrack Film" -> listOf("soundtrack", "ost")
        "Anak-anak" -> listOf("anak", "kids", "children")
        "Country" -> listOf("country")
        "Instrumental" -> listOf("instrumental", "minus one")
        "Akustik" -> listOf("akustik", "acoustic")
        "Lagu Lawas" -> listOf("lawas", "nostalgia", "oldies")
        else -> emptyList()
    }

    private fun recommendationAvatarKeywords(avatar: String): List<String> = when (avatar) {
        "Cewek" -> listOf("suara wanita", "suara perempuan", "vokal wanita", "vokal perempuan",
            "female vocal", "female karaoke", "versi wanita", "penyanyi wanita", "cewek")
        "Pasangan" -> listOf("duet", "male and female", "pria wanita", "cowok cewek",
            "pasangan", "duo vocal", "duo vokal")
        "Grup" -> listOf("group vocal", "group vocals", "grup vokal", "vokal grup",
            "paduan suara", "choir", "vocal group")
        else -> listOf("suara pria", "suara laki laki", "vokal pria", "vokal laki laki",
            "male vocal", "male karaoke", "versi pria", "penyanyi pria", "cowok")
    }

    private fun recommendationAvatarSearchTerms(avatar: String): List<String> = when (avatar) {
        "Cewek" -> listOf("suara wanita", "female vocal", "versi cewek")
        "Pasangan" -> listOf("duet pria wanita", "duet pasangan")
        "Grup" -> listOf("vokal grup", "group vocal")
        else -> listOf("suara pria", "male vocal", "versi cowok")
    }

    private fun recommendationGenreSearchTerms(genre: String): List<String> = when (genre) {
        "Dangdut" -> listOf("dangdut")
        "Koplo" -> listOf("koplo", "dangdut koplo")
        "Hip-Hop" -> listOf("hip hop", "hip-hop")
        "Pop Indonesia" -> listOf("pop indonesia", "lagu indonesia")
        "Pop Barat" -> listOf("pop barat", "western pop")
        "Pop Korea" -> listOf("kpop", "k-pop")
        "Slow Rock" -> listOf("slow rock", "slowrock")
        "Lagu Galau" -> listOf("lagu galau", "galau")
        "Lagu Romantis" -> listOf("lagu romantis", "romantic")
        "Lagu Lawas" -> listOf("lagu lawas", "nostalgia", "oldies")
        "Lagu Daerah" -> listOf("lagu daerah")
        "Lagu Pesta" -> listOf("lagu pesta", "party")
        "Soundtrack Film" -> listOf("soundtrack", "ost")
        "Anak-anak" -> listOf("lagu anak", "anak anak")
        else -> recommendationGenreKeywords(genre)
    }

    private fun recommendationSearchQueries(): List<String> {
        if (selectedGenre == "Bebas") {
            return listOf(
                "karaoke populer Indonesia viral terbaru",
                "karaoke " + recommendationAvatarSearchTerms(selectedAvatar).first() + " Indonesia",
                "karaoke duet populer Indonesia"
            ).distinct()
        }
        val genre = recommendationGenreSearchTerms(selectedGenre).firstOrNull() ?: selectedGenre.lowercase()
        val voice = recommendationAvatarSearchTerms(selectedAvatar).first()
        return listOf(
            "karaoke $genre $voice Indonesia",
            "karaoke $genre Indonesia",
            "karaoke $genre populer Indonesia",
            "karaoke $genre viral terbaru",
            "karaoke populer Indonesia viral terbaru"
        ).distinct()
    }

    private fun rankRecommendations(items: List<KaraokeSearchResult>): List<KaraokeSearchResult> {
        val selectedKeywords = recommendationGenreSearchTerms(selectedGenre)
        val avatarKeywords = recommendationAvatarKeywords(selectedAvatar)
        val oppositeAvatarKeywords = when (selectedAvatar) {
            "Cewek" -> listOf("suara pria", "male vocal", "versi cowok", "penyanyi pria")
            "Cowok" -> listOf("suara wanita", "female vocal", "versi cewek", "penyanyi wanita")
            else -> emptyList()
        }
        val trendKeywords = listOf("viral", "trending", "terbaru", "2026", "2025", "hits", "populer")
        return items.withIndex().sortedWith(
            compareByDescending<IndexedValue<KaraokeSearchResult>> { indexed ->
                val item = indexed.value
                val text = (item.title + " " + item.channelName)
                    .lowercase(java.util.Locale.ROOT)
                    .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
                var score = 0
                val genreMatch = selectedGenre != "Bebas" &&
                    selectedKeywords.any { text.contains(it.lowercase(java.util.Locale.ROOT)) }
                if (genreMatch) score += 120
                if (selectedGenre != "Bebas" && !genreMatch) score -= 8
                if (avatarKeywords.any { text.contains(it) }) score += 32
                if (oppositeAvatarKeywords.any { text.contains(it) }) score -= 22
                if (selectedAvatar == "Pasangan" && text.contains("duet")) score += 28
                if (selectedAvatar == "Grup" &&
                    listOf("grup", "group", "vocal group", "vokal grup").any { text.contains(it) }) score += 28
                if (trendKeywords.any { text.contains(it) }) score += 7
                if (item.matchType == dev.andikune.iokorokorotv.youtube.MatchType.KARAOKE) score += 10
                if (item.matchType == dev.andikune.iokorokorotv.youtube.MatchType.MINUS_ONE ||
                    item.matchType == dev.andikune.iokorokorotv.youtube.MatchType.BACKING_TRACK) score += 6
                if (text.contains("karaoke") || text.contains("minus one")) score += 4
                score
            }.thenBy { indexed -> indexed.index }
        ).map { it.value }.distinctBy { it.videoId }
    }

    private fun showSection(index: Int) {
        if (activeSection == 0) saveRecommendationPosition()
        if (activeSection != index) {
            searchGeneration++
            karaokeProvider.cancelSearch()
        }
        activeSection = index
        navItems.forEachIndexed { i, view ->
            view.setTextColor(if (i == index) KoroTheme.textPrimary else KoroTheme.textSecondary)
            view.setBackgroundDrawable(focusBackground(if (i == index) accent else Color.TRANSPARENT, 18))
            view.animate().scaleX(if (i == index) 1.025f else 1f).scaleY(if (i == index) 1.025f else 1f)
                .alpha(if (i == index) 1f else 0.9f).setDuration(210L)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
        settingsIcon.setIconColors(if (index == 3) KoroTheme.textPrimary else KoroTheme.textSecondary, if (index == 3) accent else KoroTheme.header)
        settingsIcon.setBackgroundDrawable(focusBackground(if (index == 3) accent else Color.TRANSPARENT, 16))
        when (index) {
            0 -> showHome()
            1 -> showQueue()
            2 -> showFavorites()
            else -> showSettings()
        }
    }

    private fun showHome() {
        recommendationScroll?.let { recommendationScrollY = it.scrollY }
        currentFocus?.let { focused ->
            val card = recommendationSectionCard
            if (card != null && isDescendantOf(focused, card)) {
                recommendationFocusedVideoId = focused.tag as? String ?: recommendationFocusedVideoId
            }
        }
        activeSection = 0
        content.removeAllViews()
        recommendationContainer = null
        recommendationScroll = null
        recommendationSectionCard = null
        addSearchPanel(0)
        addRecommendationsSection()
        loadRecommendations()
        val queue = database.getQueue()
        playerPanel.setUpcomingQueue(queue)
        val favorites = database.getFavorites()
        val history = database.getHistory()
        val metrics = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isFocusableInTouchMode = true
            contentDescription = "Ringkasan antrean, favorit, dan riwayat"
            setBackgroundDrawable(focusBackground(Color.TRANSPARENT, 14))
        }
        metrics.addView(metricCard("ANTREAN", queue.size.toString()), LinearLayout.LayoutParams(0, ui.dp(if (ui.isCompactPhone) 54 else 76), 1f).apply { rightMargin = ui.gap(4) })
        metrics.addView(metricCard("FAVORIT", favorites.size.toString()), LinearLayout.LayoutParams(0, ui.dp(if (ui.isCompactPhone) 54 else 76), 1f).apply { leftMargin = ui.gap(2); rightMargin = ui.gap(2) })
        metrics.addView(metricCard("RIWAYAT", history.size.toString()), LinearLayout.LayoutParams(0, ui.dp(if (ui.isCompactPhone) 54 else 76), 1f).apply { leftMargin = ui.gap(4) })
        content.addView(metrics, ViewGroup.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        KoroMotion.animateIn(metrics, 95L, ui.px(7).toFloat(), 240L)
        addSectionTitle("Baru Diputar")
        addSectionSubtitle("Lanjutkan sesi karaoke terakhir")
        if (history.isEmpty()) addEmptyCard("Riwayat pemutaran akan muncul di sini.")
        else history.take(4).forEach { addStoredItem(it, true) }
            }

    private fun addSearchPanel(section: Int) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(if (ui.isCompactPhone) 7 else 16), ui.dp(if (ui.isCompactPhone) 7 else 14), ui.dp(if (ui.isCompactPhone) 7 else 16), ui.dp(if (ui.isCompactPhone) 7 else 14))
            setBackgroundDrawable(rounded(KoroTheme.surface, 18))
        }
        // Search selalu memakai kartu penuh; saat idle hanya ikon di sisi kiri yang terlihat.
        val searchRow = FrameLayout(this).apply {
            setBackgroundDrawable(rounded(KoroTheme.background, 18))
        }
        val searchHeight = ui.dp(if (ui.isCompactPhone) 42 else 54)
        val input = EditText(this).apply {
            hint = "Cari karaoke"
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setHintTextColor(KoroTheme.textSecondary)
            setTextColor(Color.WHITE)
            textSize = ui.sp(if (ui.isCompactPhone) 11f else 16f)
            setSingleLine(true)
            setPadding(ui.dp(54), ui.dp(if (ui.isCompactPhone) 7 else 12), ui.dp(54), ui.dp(if (ui.isCompactPhone) 7 else 12))
            isFocusable = true
            isFocusableInTouchMode = true
            setBackgroundColor(Color.TRANSPARENT)
            visibility = View.GONE
        }
        activeSearchInput = input
        val searchIcon = TextView(this).apply {
            text = "⌕"
            textSize = ui.sp(if (ui.isCompactPhone) 27f else 30f)
            gravity = Gravity.CENTER
            setTextColor(KoroTheme.textPrimary)
            contentDescription = "Buka pencarian karaoke"
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            setBackgroundDrawable(focusBackground(Color.TRANSPARENT, 18))
        }
        searchRow.addView(input, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        searchRow.addView(searchIcon, FrameLayout.LayoutParams(
            ui.dp(54), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START or Gravity.CENTER_VERTICAL
        ))
        val micIcon = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_btn_speak_now)
            setColorFilter(KoroTheme.textPrimary)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Cari karaoke menggunakan suara"
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            setBackgroundDrawable(focusBackground(Color.TRANSPARENT, 16))
            visibility = View.GONE
        }
        searchRow.addView(micIcon, FrameLayout.LayoutParams(
            ui.dp(48), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END or Gravity.CENTER_VERTICAL
        ))
        panel.addView(searchRow, ViewGroup.LayoutParams.MATCH_PARENT, searchHeight)

        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var searchButton: Button
        fun setSearchExpanded(expanded: Boolean, focusInput: Boolean = false) {
            // Kartu Search tetap selebar area yang tersedia; hanya teks input yang dibuka/tutup.
            searchIcon.visibility = View.VISIBLE
            micIcon.visibility = if (expanded) View.VISIBLE else View.GONE
            if (expanded) {
                input.visibility = View.VISIBLE
                input.alpha = 1f
                if (focusInput) {
                    input.requestFocus()
                    input.post {
                        (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                            ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
                    }
                }
            } else {
                (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                    ?.hideSoftInputFromWindow(input.windowToken, 0)
                input.clearFocus()
                input.visibility = View.GONE
            }
        }
        fun collapseIfFocusMovedAway() {
            panel.post {
                if (voiceSearchPending) return@post
                val focused = currentFocus
                if (focused !== input && focused !== searchIcon && focused !== micIcon && focused !== searchButton) {
                    setSearchExpanded(false)
                }
            }
        }
        searchIcon.setOnClickListener {
            setSearchExpanded(true, focusInput = true)
            if (::playerPanel.isInitialized) playerPanel.registerUserActivity()
        }
        micIcon.setOnClickListener {
            if (::playerPanel.isInitialized) playerPanel.registerUserActivity()
            val voiceIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "id-ID")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Sebutkan judul lagu karaoke")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            try {
                voiceSearchPending = true
                startActivityForResult(voiceIntent, REQUEST_VOICE_SEARCH)
            } catch (_: android.content.ActivityNotFoundException) {
                voiceSearchPending = false
                toast("Pencarian suara tidak tersedia di perangkat ini.")
            } catch (_: SecurityException) {
                voiceSearchPending = false
                toast("Aplikasi pengenalan suara tidak memiliki izin mikrofon.")
            }
        }
        micIcon.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && ::playerPanel.isInitialized) playerPanel.registerUserActivity()
            else if (!hasFocus) collapseIfFocusMovedAway()
        }
        // Kondisi awal: kartu panjang tetap tampil dengan ikon saja.
        setSearchExpanded(false)
        searchIcon.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && ::playerPanel.isInitialized) playerPanel.registerUserActivity()
        }
        input.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && ::playerPanel.isInitialized) playerPanel.registerUserActivity()
            else if (!hasFocus) collapseIfFocusMovedAway()
        }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (::playerPanel.isInitialized) playerPanel.registerUserActivity()
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        val performSearch: () -> Unit = {
            val query = input.text?.toString().orEmpty().trim()
            if (query.isNotEmpty()) {
                (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                    ?.hideSoftInputFromWindow(input.windowToken, 0)
                results.removeAllViews()
                results.addView(label("Mencari lagu karaoke…", 14, KoroTheme.textSecondary, false))
                val generation = ++searchGeneration
                karaokeProvider.search(query) { response ->
                    runOnUiThread {
                        if (activityDestroyed || generation != searchGeneration || activeSection != section || isFinishing) return@runOnUiThread
                        results.removeAllViews()
                        response.onSuccess { items ->
                            if (items.isEmpty()) {
                                results.addView(label("Tidak ditemukan hasil yang cocok dengan kategori karaoke.", 14, KoroTheme.textSecondary, false))
                            } else {
                                items.forEach { addSearchResult(results, it) }
                            }
                        }.onFailure { error ->
                            results.addView(label(error.message ?: "Pencarian gagal.", 14, 0xFFFF9B9B.toInt(), false))
                        }
                        applyDeveloperTextSelection(results, isCopyTextEnabled())
                        setSearchExpanded(false)
                    }
                }
            }
        }
        input.setOnEditorActionListener { _, actionId, event ->
            val enterPressed = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_SEARCH || enterPressed) {
                performSearch()
                true
            } else false
        }
        searchButton = actionButton(if (ui.isCompactPhone) "⌕ CARI" else "⌕  CARI KARAOKE") {
            performSearch()
            setSearchExpanded(false)
        }
        searchButton.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && ::playerPanel.isInitialized) playerPanel.registerUserActivity()
            else if (!hasFocus) collapseIfFocusMovedAway()
        }
        panel.addView(searchButton, ViewGroup.LayoutParams.MATCH_PARENT, ui.touchHeight(48))
        panel.addView(results, ViewGroup.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        searchIcon.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && ::playerPanel.isInitialized) playerPanel.registerUserActivity()
            else if (!hasFocus) collapseIfFocusMovedAway()
        }
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        params.bottomMargin = ui.gap(14)
        content.addView(panel, params)
        KoroMotion.animateIn(panel, 0L, ui.px(8).toFloat(), 260L)
    }

    private fun addRecommendationsSection() {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            setBackgroundDrawable(rounded(KoroTheme.surface, 22))
        }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        heading.addView(label("★  Cocok Buat Kamu", if (ui.isCompactPhone) 13 else 18, KoroTheme.textPrimary, true),
            LinearLayout.LayoutParams(0, -2, 1f))
        heading.addView(label("LAGU PILIHAN  ›", 9, KoroTheme.textSecondary, true))
        card.addView(heading, LinearLayout.LayoutParams(-1, ui.dp(38)))
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        recommendationContainer = container
        if (recommendationItems.isEmpty()) {
            container.addView(label("Memuat rekomendasi karaoke…", 12, KoroTheme.textSecondary, false).apply {
                setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            })
        } else {
            renderRecommendations(container)
        }
        val recommendationListScroll = ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            isFocusable = false
            isFocusableInTouchMode = false
            clipToPadding = false
            setPadding(0, 0, 0, ui.dp(2))
        }
        recommendationScroll = recommendationListScroll
        recommendationListScroll.addView(container, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        recommendationListScroll.viewTreeObserver.addOnScrollChangedListener {
            loadVisibleRecommendationThumbnails()
        }
        // Tampilkan enam baris rekomendasi sekaligus; guliran tetap berada di dalam daftar.
        val recommendationRowHeight = if (ui.isCompactPhone) 46 else 76
        val recommendationRowGap = 5
        card.addView(recommendationListScroll, ViewGroup.LayoutParams.MATCH_PARENT,
            ui.dp((recommendationRowHeight + recommendationRowGap) * 6))
        recommendationListScroll.post {
            restoreRecommendationPosition()
            loadVisibleRecommendationThumbnails()
        }
        content.addView(card, ViewGroup.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        KoroMotion.animateIn(card, 55L, ui.px(9).toFloat(), 280L)
        recommendationSectionCard = card
        applyDeveloperTextSelection(container, isCopyTextEnabled())
    }

    private fun loadRecommendations(retry: Boolean = false) {
        if ((recommendationsLoading && !retry) || (recommendationsLoaded && !retry)) return
        if (retry) {
            recommendationsLoaded = false
            recommendationsLoading = false
        }
        recommendationsLoading = true
        recommendationContainer?.let { container ->
            container.removeAllViews()
            container.addView(label("Memuat rekomendasi karaoke…", 12, KoroTheme.textSecondary, false).apply {
                setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            })
        }
        val recommendationQueries = recommendationSearchQueries()
        recommendationProvider.searchRecommendations(recommendationQueries) { result, isFinal ->
            runOnUiThread {
                if (activityDestroyed || isFinishing) return@runOnUiThread
                recommendationsLoading = !isFinal
                result.onSuccess { items ->
                    if (items.isNotEmpty()) {
                        recommendationItems = rankRecommendations(items)
                        recommendationsLoaded = true
                    } else if (isFinal) {
                        recommendationsLoaded = false
                    }
                }.onFailure {
                    if (isFinal && recommendationItems.isEmpty()) recommendationsLoaded = false
                }
                recommendationContainer?.let { container ->
                    result.onSuccess {
                        if (recommendationItems.isNotEmpty()) {
                            renderRecommendations(container)
                        } else if (isFinal) {
                            showRecommendationMessage(
                                container,
                                "Belum ada rekomendasi yang dapat ditampilkan. Periksa koneksi internet lalu coba lagi."
                            )
                        }
                    }.onFailure { error ->
                        if (isFinal && recommendationItems.isEmpty()) {
                            val detail = error.message?.takeIf { it.isNotBlank() }
                            showRecommendationMessage(
                                container,
                                if (detail == null) "Gagal memuat rekomendasi. Periksa koneksi internet lalu coba lagi."
                                else "Gagal memuat rekomendasi: $detail"
                            )
                        }
                    }
                    applyDeveloperTextSelection(container, isCopyTextEnabled())
                    recommendationScroll?.post { restoreRecommendationPosition() }
                }
            }
        }
    }

    private fun showRecommendationMessage(container: LinearLayout, message: String) {
        container.addView(label(message, 12, KoroTheme.textSecondary, false).apply {
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(8))
            setBackgroundDrawable(rounded(KoroTheme.surface, 14))
        })
        container.addView(actionButton("↻  Coba Lagi") {
            loadRecommendations(retry = true)
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ui.touchHeight(44)
        ).apply {
            topMargin = ui.dp(6)
        })
    }

    private fun renderRecommendations(container: LinearLayout) {
        container.removeAllViews()
        recommendationItems.forEach { item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                contentDescription = "Putar rekomendasi ${item.title}"
                tag = item.videoId
                setPadding(ui.dp(8), ui.dp(7), ui.dp(8), ui.dp(7))
                setBackgroundDrawable(focusBackground(KoroTheme.surface, 14))
                setOnClickListener { showVideoActionDialog(item) }
            }
            KoroMotion.bindFocus(row, ui.focusScale, ui.focusDurationMs)
            var recommendationThumbnail: ImageView? = null
            row.setOnFocusChangeListener { focusedView, hasFocus ->
                KoroMotion.animateFocus(focusedView, hasFocus, ui.focusScale, ui.focusDurationMs)
                recommendationThumbnail?.let { image ->
                    image.animate()
                        .scaleX(if (hasFocus) 1.07f else 1f)
                        .scaleY(if (hasFocus) 1.07f else 1f)
                        .translationY(if (hasFocus) -ui.dp(1).toFloat() else 0f)
                        .alpha(if (hasFocus) 1f else 0.94f)
                        .setDuration(if (hasFocus) 170L else 190L)
                        .setInterpolator(android.view.animation.DecelerateInterpolator())
                        .start()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        image.elevation = if (hasFocus) ui.dp(7).toFloat() else ui.dp(1).toFloat()
                    }
                }
                if (hasFocus) {
                    focusedView.post {
                        val scroll = recommendationScroll
                        if (scroll != null && isDescendantOf(focusedView, scroll)) {
                            val rect = android.graphics.Rect(0, 0, focusedView.width, focusedView.height)
                            scroll.offsetDescendantRectToMyCoords(focusedView, rect)
                            when {
                                rect.top < scroll.scrollY -> scroll.smoothScrollTo(0, rect.top.coerceAtLeast(0))
                                rect.bottom > scroll.scrollY + scroll.height -> scroll.smoothScrollTo(0, rect.bottom - scroll.height)
                            }
                        }
                    }
                }
            }
            KoroMotion.animateIn(row, recommendationItems.indexOf(item) * 42L, ui.px(8).toFloat(), ui.entranceDurationMs)
            val thumbnail = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundDrawable(rounded(KoroTheme.surfaceRaised, 11))
                contentDescription = "Thumbnail ${item.title}"
            }
            recommendationThumbnail = thumbnail
            thumbnail.tag = item.thumbnailUrl
            row.addView(thumbnail, LinearLayout.LayoutParams(ui.dp(if (ui.isCompactPhone) 54 else 104), ui.dp(if (ui.isCompactPhone) 34 else 60)))
            val details = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ui.dp(10), 0, ui.dp(4), 0)
            }
            details.addView(label(item.title, if (ui.isCompactPhone) 9 else 13, KoroTheme.textPrimary, true).apply { maxLines = 2 })
            details.addView(label(item.channelName.ifBlank { "Karaoke" }, 10, KoroTheme.textSecondary, false).apply {
                maxLines = 1
                setPadding(0, ui.dp(3), 0, 0)
            })
            row.addView(details, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(if (ui.isCompactPhone) 46 else 76))
            lp.bottomMargin = ui.dp(5)
            container.addView(row, lp)
        }
        recommendationScroll?.post { loadVisibleRecommendationThumbnails() }
    }

    private fun loadVisibleRecommendationThumbnails() {
        val scroll = recommendationScroll ?: return
        val container = recommendationContainer ?: return
        if (scroll.height <= 0) return
        val viewportTop = scroll.scrollY
        val viewportBottom = viewportTop + scroll.height
        for (index in 0 until container.childCount) {
            val row = container.getChildAt(index) as? ViewGroup ?: continue
            if (row.bottom < viewportTop || row.top > viewportBottom) continue
            val image = row.getChildAt(0) as? ImageView ?: continue
            loadThumbnail(image.tag as? String, image)
        }
    }

    private fun saveRecommendationPosition() {
        recommendationScroll?.let { recommendationScrollY = it.scrollY }
        currentFocus?.let { focused ->
            val card = recommendationSectionCard
            if (card != null && isDescendantOf(focused, card)) {
                recommendationFocusedVideoId = focused.tag as? String ?: recommendationFocusedVideoId
            }
        }
    }

    private fun restoreRecommendationPosition() {
        val scroll = recommendationScroll ?: return
        scroll.scrollTo(0, recommendationScrollY.coerceAtLeast(0))
        val targetId = recommendationFocusedVideoId ?: return
        val container = recommendationContainer ?: return
        for (index in 0 until container.childCount) {
            val row = container.getChildAt(index)
            if (row.tag == targetId && row.isFocusable) {
                row.requestFocus()
                break
            }
        }
    }

    private fun loadThumbnail(url: String?, imageView: ImageView) {
        if (url.isNullOrBlank()) return
        thumbnailMemoryCache.get(url)?.let { cached ->
            if (imageView.tag == url) imageView.setImageBitmap(cached)
            return
        }
        // Cache diperiksa lebih dulu: request yang sudah selesai tidak boleh
        // membuat ImageView kosong hanya karena URL-nya pernah dimuat.
        if (thumbnailRequests[imageView] == url) return
        thumbnailRequests[imageView] = url
        thumbnailExecutor.execute {
            val cacheDirectory = File(cacheDir, "recommendation_thumbnails")
            val cacheFile = File(cacheDirectory, Integer.toHexString(url.hashCode()) + ".img")
            val bitmap = runCatching {
                if (cacheFile.exists() && cacheFile.length() > 0L) {
                    BitmapFactory.decodeFile(cacheFile.absolutePath)
                } else null
            }.getOrNull() ?: runCatching {
                cacheDirectory.mkdirs()
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 8000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Mozilla/5.0 iOKoro-KoroTV")
                }
                try {
                    connection.inputStream.use { input ->
                        FileOutputStream(cacheFile).use { output -> input.copyTo(output) }
                    }
                } finally {
                    connection.disconnect()
                }
                BitmapFactory.decodeFile(cacheFile.absolutePath)
            }.getOrNull()
            if (bitmap != null) {
                thumbnailMemoryCache.put(url, bitmap)
                runCatching {
                    val files = cacheDirectory.listFiles()?.sortedBy { it.lastModified() }.orEmpty()
                    var totalBytes = files.sumOf { it.length() }
                    for (file in files) {
                        if (totalBytes <= MAX_THUMBNAIL_CACHE_BYTES) break
                        val length = file.length()
                        if (file.delete()) totalBytes -= length
                    }
                }
                mainHandler.post {
                    if (thumbnailRequests[imageView] == url) {
                        thumbnailRequests.remove(imageView)
                    }
                    if (!activityDestroyed && imageView.tag == url) {
                        imageView.setImageBitmap(bitmap)
                        KoroMotion.reveal(imageView)
                    }
                }
            } else {
                thumbnailRequests.remove(imageView)
                runCatching { cacheFile.delete() }
            }
        }
    }

    private fun focusSearchField() {
        activeSearchInput?.let { input ->
            input.requestFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun addSearchResult(parent: LinearLayout, item: KaraokeSearchResult) {
        // Samakan susunan, ukuran thumbnail, tinggi baris, dan teks dengan rekomendasi.
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            contentDescription = "Putar ${item.title}"
            tag = item.videoId
            setPadding(ui.dp(8), ui.dp(7), ui.dp(8), ui.dp(7))
            setBackgroundDrawable(focusBackground(KoroTheme.surface, 14))
            setOnClickListener { showVideoActionDialog(item) }
        }
        KoroMotion.bindFocus(row, ui.focusScale, ui.focusDurationMs)

        var resultThumbnail: ImageView? = null
        row.setOnFocusChangeListener { focusedView, hasFocus ->
            KoroMotion.animateFocus(focusedView, hasFocus, ui.focusScale, ui.focusDurationMs)
            resultThumbnail?.let { image ->
                image.animate()
                    .scaleX(if (hasFocus) 1.07f else 1f)
                    .scaleY(if (hasFocus) 1.07f else 1f)
                    .translationY(if (hasFocus) -ui.dp(1).toFloat() else 0f)
                    .alpha(if (hasFocus) 1f else 0.94f)
                    .setDuration(if (hasFocus) 170L else 190L)
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .start()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    image.elevation = if (hasFocus) ui.dp(7).toFloat() else ui.dp(1).toFloat()
                }
            }
            if (hasFocus) {
                focusedView.post {
                    focusedView.requestRectangleOnScreen(
                        android.graphics.Rect(0, 0, focusedView.width, focusedView.height), true
                    )
                }
            }
        }

        val thumbnail = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundDrawable(rounded(KoroTheme.surfaceRaised, 11))
            contentDescription = "Thumbnail ${item.title}"
            tag = item.thumbnailUrl
        }
        resultThumbnail = thumbnail
        row.addView(
            thumbnail,
            LinearLayout.LayoutParams(
                ui.dp(if (ui.isCompactPhone) 54 else 104),
                ui.dp(if (ui.isCompactPhone) 34 else 60)
            )
        )

        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(10), 0, ui.dp(4), 0)
        }
        details.addView(label(item.title, if (ui.isCompactPhone) 9 else 13, KoroTheme.textPrimary, true).apply {
            maxLines = 2
        })
        details.addView(label(item.channelName.ifBlank { "Karaoke" }, 10, KoroTheme.textSecondary, false).apply {
            maxLines = 1
            setPadding(0, ui.dp(3), 0, 0)
        })
        row.addView(details, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ui.dp(if (ui.isCompactPhone) 46 else 76)
        )
        lp.bottomMargin = ui.dp(5)
        parent.addView(row, lp)
        KoroMotion.animateIn(row, (parent.childCount - 1).coerceAtLeast(0) * 42L, ui.px(8).toFloat(), ui.entranceDurationMs)
        thumbnail.post { loadThumbnail(item.thumbnailUrl, thumbnail) }
    }

    private fun resolveAndPlay(item: KaraokeSearchResult, queueItems: List<QueueItem>? = null, queueIndex: Int = -1) {
        currentPlaybackItem = item
        playerPanel.setUpcomingVideo(null, null)
        val requestId = ++playbackRequestGeneration
        playerPanel.showLoading(item.title, item.channelName.ifBlank { "Karaoke" })
        karaokeProvider.resolve(item.videoId) { resolved ->
            runOnUiThread {
                if (activityDestroyed || isFinishing || requestId != playbackRequestGeneration) return@runOnUiThread
                resolved.onSuccess { stream ->
                    if (!queueItems.isNullOrEmpty() && queueIndex >= 0) {
                        activeQueue = queueItems
                        activeQueueIndex = queueIndex
                    } else {
                        activeQueue = emptyList()
                        activeQueueIndex = -1
                    }
                    database.recordPlayback(item.videoId, stream.title, stream.channelName)
                    refreshUpcomingVideoPreview()
                    playResolvedStream(item, stream, requestId, 0)
                    scheduleUpcomingPrefetch()
                }.onFailure { error ->
                    playerPanel.showError(error.message ?: "Alamat stream video tidak dapat diperoleh.")
                }
            }
        }
    }

    /**
     * Resolve and warm at most two upcoming queue entries. NewPipe resolution is
     * deliberately sequential because its resolver owns a single cancellable task.
     */
    private fun scheduleUpcomingPrefetch() {
        if (activityDestroyed || isFinishing || !::playerPanel.isInitialized) return
        val generation = ++prefetchGeneration
        playerPanel.cancelPrefetch()
        val upcoming = database.getQueue().take(2)
        if (upcoming.isEmpty()) return

        val resolvedStreams = ArrayList<dev.andikune.iokorokorotv.youtube.ResolvedKaraokeStream>(2)
        fun resolveAt(index: Int) {
            if (generation != prefetchGeneration || activityDestroyed || isFinishing) return
            if (index >= upcoming.size) {
                if (generation == prefetchGeneration && !activityDestroyed && !isFinishing) {
                    playerPanel.prefetchUpcoming(resolvedStreams)
                }
                return
            }
            val item = upcoming[index]
            karaokeProvider.resolve(item.videoId) { result ->
                runOnUiThread {
                    if (generation != prefetchGeneration || activityDestroyed || isFinishing) return@runOnUiThread
                    result.onSuccess { resolvedStreams.add(it) }
                    resolveAt(index + 1)
                }
            }
        }
        resolveAt(0)
    }

    private fun playResolvedStream(
        item: KaraokeSearchResult,
        stream: dev.andikune.iokorokorotv.youtube.ResolvedKaraokeStream,
        requestId: Int,
        retryAttempt: Int,
        resumePositionMs: Long = 0L
    ) {
        val retryHandler: ((String, Long) -> Unit)? = if (retryAttempt == 0) {
            { playbackError, resumePosition ->
                if (!activityDestroyed && !isFinishing && requestId == playbackRequestGeneration) {
                    playerPanel.showLoading(
                        item.title,
                        item.channelName.ifBlank { "Karaoke" },
                        "STREAM BERMASALAH • MEMPERBARUI ALAMAT…"
                    )
                    karaokeProvider.invalidate(item.videoId)
                    karaokeProvider.resolve(item.videoId) { refreshed ->
                        runOnUiThread {
                            if (activityDestroyed || isFinishing || requestId != playbackRequestGeneration) return@runOnUiThread
                            refreshed.onSuccess { freshStream ->
                                playResolvedStream(item, freshStream, requestId, 1, resumePosition)
                            }.onFailure { error ->
                                playerPanel.showError(
                                    "Stream gagal diperbarui: ${error.message ?: playbackError}"
                                )
                            }
                        }
                    }
                }
            }
        } else null

        playerPanel.play(stream.streamUrl, stream.title, stream.channelName, retryHandler, stream.audioStreamUrl, stream.videoMimeType, stream.audioMimeType, stream.videoDashManifest, stream.audioDashManifest, resumePositionMs)
    }

    private fun playQueueItem(items: List<QueueItem>, index: Int) {
        if (index !in items.indices) return
        val item = items[index]
        database.removeFromQueueByVideoId(item.videoId)
        refreshQueueUi()
        activeQueue = items
        activeQueueIndex = index
        resolveAndPlay(
            KaraokeSearchResult(item.videoId, item.title, item.channel, null, null,
                dev.andikune.iokorokorotv.youtube.KaraokeQuery.classify(item.title)),
            items,
            index
        )
    }

    private fun playNextInQueue() {
        val nextItem = database.getQueue().firstOrNull()
        if (nextItem == null) {
            activeQueue = emptyList()
            activeQueueIndex = -1
            refreshQueueUi()
            return
        }
        val historyThroughCurrent = if (activeQueueIndex in activeQueue.indices) {
            activeQueue.take(activeQueueIndex + 1)
        } else {
            emptyList()
        }
        val nextSession = historyThroughCurrent + nextItem
        database.removeFromQueueByVideoId(nextItem.videoId)
        refreshQueueUi()
        activeQueue = nextSession
        activeQueueIndex = nextSession.lastIndex
        resolveAndPlay(
            KaraokeSearchResult(nextItem.videoId, nextItem.title, nextItem.channel, null, null,
                dev.andikune.iokorokorotv.youtube.KaraokeQuery.classify(nextItem.title)),
            nextSession,
            nextSession.lastIndex
        )
    }

    private fun enterPlayerFullscreen() {
        if (playerFullscreen || !::playerPanel.isInitialized) return
        focusBeforeFullscreen = currentFocus
        playerFullscreen = true
        rootLayout.layoutTransition = android.animation.LayoutTransition().apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
                enableTransitionType(android.animation.LayoutTransition.CHANGING)
            }
            setDuration(220L)
        }
        body.layoutTransition = android.animation.LayoutTransition().apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
                enableTransitionType(android.animation.LayoutTransition.CHANGING)
            }
            setDuration(220L)
        }
        headerView.visibility = View.GONE
        homeScroll.visibility = View.GONE
        body.orientation = LinearLayout.VERTICAL
        playerPanel.setFullscreenPresentation(true)
        playerPanel.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        body.requestLayout()
        playerPanel.requestFocus()
    }

    private fun exitPlayerFullscreen() {
        if (!playerFullscreen || !::playerPanel.isInitialized) return
        playerFullscreen = false
        headerView.visibility = View.VISIBLE
        homeScroll.visibility = View.VISIBLE
        body.orientation = LinearLayout.HORIZONTAL
        playerPanel.setFullscreenPresentation(false)
        playerPanel.layoutParams = LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, ui.playerWeight
        )
        body.requestLayout()
        val target = focusBeforeFullscreen
        focusBeforeFullscreen = null
        playerPanel.post {
            if (!playerFullscreen && target != null && target.isShown &&
                target.isEnabled && target.parent != null && target.requestFocus()
            ) return@post
            if (!playerFullscreen) {
                firstFocusable(content)?.requestFocus() ?: navItems.getOrNull(activeSection)?.requestFocus()
            }
        }
    }

    private fun showKaraokeCelebration() {
        if (activityDestroyed || isFinishing || celebrationDialog != null) return
        playerPanel.setCelebrationActive(true)
        if (playerFullscreen) exitPlayerFullscreen()
        val messages = listOf(
            "Luar biasa!",
            "Penampilan yang hebat!",
            "Kamu keren!",
            "Suaramu mantap!",
            "Terus semangat!",
            "Penampilan mengagumkan!",
            "Bakatmu luar biasa!",
            "Kamu tampil dengan hebat!",
            "Makin percaya diri, ya!",
            "Energi panggungmu luar biasa!"
        )
        var score = kotlin.random.Random.nextInt(72, 101)
        if (score == lastCelebrationScore) score = if (score >= 100) 72 else score + 1
        lastCelebrationScore = score
        val currentItem = currentPlaybackItem
        val popup = KaraokeCelebrationDialog(
            this,
            score,
            messages[kotlin.random.Random.nextInt(messages.size)],
            onRestart = {
                celebrationDialog = null
                exitPlayerFullscreen()
                playerPanel.setCelebrationActive(false)
                if (currentItem != null) resolveAndPlay(currentItem)
            },
            onNext = {
                celebrationDialog = null
                exitPlayerFullscreen()
                playerPanel.setCelebrationActive(false)
                playCelebrationNext()
            }
        )
        celebrationDialog = popup
        popup.show()
    }

    private fun playCelebrationNext() {
        val queued = database.getQueue().firstOrNull()
        if (queued != null) {
            playNextInQueue()
            return
        }

        val currentId = currentPlaybackItem?.videoId
        val currentIndex = recommendationItems.indexOfFirst { it.videoId == currentId }
        val nextRecommendation = if (currentIndex >= 0) {
            recommendationItems.drop(currentIndex + 1).firstOrNull { it.videoId != currentId }
                ?: recommendationItems.firstOrNull { it.videoId != currentId }
        } else {
            recommendationItems.firstOrNull { it.videoId != currentId }
        }

        if (nextRecommendation != null) {
            playNow(nextRecommendation)
        } else {
            toast("Belum ada rekomendasi video berikutnya.")
            playerPanel.showError("Video selesai. Pilih lagu lain dari Cocok Buat Kamu atau cari lagu karaoke.")
        }
    }

    private fun playPreviousInQueue() {
        val previous = activeQueueIndex - 1
        if (activeQueue.isNotEmpty() && previous in activeQueue.indices) playQueueItem(activeQueue, previous)
    }

    private fun showQueue() {
        activeSection = 1
        content.removeAllViews()
        addSearchPanel(1)
        val items = database.getQueue()
        playerPanel.setUpcomingQueue(items)
        addSectionTitle("Antrean pemutaran")
        addSectionSubtitle("${items.size} lagu menunggu giliran")
        if (items.isEmpty()) {
            addEmptyCard("Antrean masih kosong. Cari lagu melalui kolom di atas.")
            addActionCard("⌕  Cari lagu untuk antrean") { focusSearchField() }
        } else {
            addActionCard("▶  Putar seluruh antrean") { playNextInQueue() }
            addActionCard("＋  Tambah lagu lagi") { focusSearchField() }
        }
        if (items.isNotEmpty()) {
            val queueItemsContainer = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            }
            items.forEach { item ->
                addStoredItem(item, false, true, parent = queueItemsContainer)
            }
            val queueScroll = ScrollView(this).apply {
                isFillViewport = false
                isVerticalScrollBarEnabled = true
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
                isFocusable = false
                isFocusableInTouchMode = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) isNestedScrollingEnabled = false
                clipToPadding = false
                setPadding(0, ui.dp(2), 0, ui.dp(4))
                addView(queueItemsContainer, ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ))
            }
            content.addView(queueScroll, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(if (ui.isCompactPhone) 250 else 390)
            ).apply { topMargin = ui.dp(4) })
            keepFocusedChildVisible(queueScroll, queueItemsContainer)
            addActionCard("⌫  Kosongkan antrean") { database.clearQueue(); showQueue(); toast("Antrean dikosongkan") }
        }
    }

    private fun showFavorites() {
        activeSection = 2
        content.removeAllViews()
        addSearchPanel(2)
        val items = database.getFavorites()
        addSectionTitle("Koleksi favorit")
        addSectionSubtitle("${items.size} lagu tersimpan untuk sesi karaoke berikutnya")
        if (items.isEmpty()) {
            addEmptyCard("Belum ada favorit. Cari lagu melalui kolom di atas.")
            addActionCard("⌕  Temukan lagu") { focusSearchField() }
        }
        items.forEach { addStoredItem(it, false, false, true) }
    }

    private fun loadUiScale(): Float =
        ResponsiveUi.normalizeScale(getSharedPreferences(UI_SETTINGS_PREFS, MODE_PRIVATE)
            .getFloat(KEY_UI_SCALE, ResponsiveUi.DEFAULT_SCALE))

    private fun isGestureEnabled(): Boolean =
        getSharedPreferences(UI_SETTINGS_PREFS, MODE_PRIVATE)
            .getBoolean(KEY_GESTURE_ENABLED, false)

    private fun isCopyTextEnabled(): Boolean =
        getSharedPreferences(UI_SETTINGS_PREFS, MODE_PRIVATE)
            .getBoolean(KEY_COPY_TEXT_ENABLED, false)

    private fun addDeveloperModeSettings() {
        content.addView(label("Mode Developer", 16, KoroTheme.textPrimary, true).apply {
            setPadding(ui.dp(4), ui.dp(10), ui.dp(4), ui.dp(4))
        })

        fun addDeveloperSwitch(
            title: String,
            subtitle: String,
            key: String,
            onChanged: (Boolean) -> Unit
        ) {
            val preferences = getSharedPreferences(UI_SETTINGS_PREFS, MODE_PRIVATE)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ui.dp(16), ui.dp(10), ui.dp(12), ui.dp(10))
                setBackgroundDrawable(rounded(KoroTheme.surface, 16))
            }
            val description = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            description.addView(label(title, 14, KoroTheme.textPrimary, true))
            description.addView(label(subtitle, 11, KoroTheme.textSecondary, false))
            row.addView(description, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val modeSwitch = Switch(this).apply {
                isChecked = preferences.getBoolean(key, false)
                contentDescription = title
                isFocusable = true
                isFocusableInTouchMode = true
                setOnCheckedChangeListener { _, checked ->
                    preferences.edit().putBoolean(key, checked).apply()
                    onChanged(checked)
                }
            }
            row.addView(modeSwitch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.touchHeight(52)))
            content.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = ui.dp(8) })
        }

        addDeveloperSwitch(
            "Gesture",
            "Cubit dua jari untuk memperbesar atau memperkecil seluruh UI.",
            KEY_GESTURE_ENABLED
        ) { enabled ->
            gestureHost?.setGestureEnabled(enabled)
        }

        addDeveloperSwitch(
            "Salin Teks",
            "Pilih dan salin teks informasi yang diizinkan.",
            KEY_COPY_TEXT_ENABLED
        ) { enabled ->
            applyDeveloperTextSelection(content, enabled)
        }
    }

    private fun saveUiScale(value: Float) {
        val scale = ResponsiveUi.normalizeScale(value)
        getSharedPreferences(UI_SETTINGS_PREFS, MODE_PRIVATE).edit()
            .putFloat(KEY_UI_SCALE, scale)
            .apply()
        gestureHost?.setScaleFactor(scale)
    }

    private fun applyDeveloperTextSelection(view: View, enabled: Boolean) {
        if (view is TextView) {
            val excluded = view is EditText ||
                view is Button ||
                view is Switch ||
                view is android.widget.CompoundButton
            var interactiveParent = false
            var ancestor = view.parent as? View
            while (ancestor != null) {
                if (ancestor.isClickable || ancestor.isLongClickable) {
                    interactiveParent = true
                    break
                }
                ancestor = ancestor.parent as? View
            }
            if (!excluded && !view.isClickable && !view.isLongClickable && !interactiveParent) {
                view.setTextIsSelectable(enabled && !view.text.isNullOrBlank())
            }
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                applyDeveloperTextSelection(view.getChildAt(index), enabled)
            }
        }
    }

    private fun showSettings() {
        activeSection = 3
        activeSearchInput = null
        content.removeAllViews()
        addSectionTitle("Pengaturan")
        addSectionSubtitle("Kelola aplikasi dan sesi karaoke")
        val versionName = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "—" } catch (_: Exception) { "—" }
        val about = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16))
            setBackgroundDrawable(rounded(KoroTheme.surface, 18))
        }
        about.addView(label("iOKoro-KoroTV", 17, KoroTheme.textPrimary, true))
        about.addView(label("Versi $versionName", 12, KoroTheme.textSecondary, false).apply { setPadding(0, ui.dp(4), 0, ui.dp(8)) })
        about.addView(label("Pemutar internal • Android TV dan touchscreen", 13, KoroTheme.textSecondary, false))
        content.addView(about, ViewGroup.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        addDeveloperModeSettings()
        addSectionTitle("Pembaruan aplikasi")
        addActionCard("↻  Periksa pembaruan") { updateChecker.check(showUpToDate = true, force = true) }
        val updateState = getSharedPreferences(UpdateDownloadService.PREFS, MODE_PRIVATE)
            .getString(UpdateDownloadService.KEY_STATE, UpdateDownloadService.STATE_IDLE)
        if (updateState != null && updateState != UpdateDownloadService.STATE_IDLE) {
            addActionCard("▣  Tampilkan progres unduhan") { downloadPopupDismissed = false; restoreDownloadProgress(showTerminalPopup = true) }
        }
        if (!updateChecker.hasStorageAccess()) {
            addActionCard("Izin folder pembaruan") { updateChecker.requestStorageAccess() }
            addEmptyCard("Izinkan akses file agar APK tersimpan di Internal storage/iOKoro-KoroTV/Pembaruan Aplikasi.")
        }
        addSectionTitle("Riwayat unduhan")
        val downloadedApks = updateChecker.downloadedApks()
        if (downloadedApks.isEmpty()) {
            addEmptyCard("Belum ada APK pembaruan yang diunduh.")
        } else {
            downloadedApks.forEach { apk ->
                val row = LinearLayout(this).apply {
                    orientation = if (ui.isCompactPhone) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10))
                    setBackgroundDrawable(rounded(KoroTheme.surface, 16))
                }
                val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                info.addView(label(apk.name, 13, KoroTheme.textPrimary, true).apply { maxLines = 2 })
                info.addView(label(String.format("%.1f MB", apk.length() / (1024f * 1024f)), 11, KoroTheme.textSecondary, false))
                if (ui.isCompactPhone) {
                    row.addView(info, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                } else {
                    row.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
                val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                actions.addView(actionButton("↓") { updateChecker.install(apk) }.apply {
                    contentDescription = "Instal ${apk.name}"
                    minWidth = ui.dp(48)
                    setPadding(ui.dp(8), 0, ui.dp(8), 0)
                }, LinearLayout.LayoutParams(ui.dp(48), ui.touchHeight(46)))
                actions.addView(actionButton("×") {
                    if (updateChecker.delete(apk)) showSettings()
                }.apply {
                    contentDescription = "Hapus ${apk.name}"
                    minWidth = ui.dp(48)
                    setPadding(ui.dp(8), 0, ui.dp(8), 0)
                }, LinearLayout.LayoutParams(ui.dp(48), ui.touchHeight(46)).apply { leftMargin = ui.dp(6) })
                row.addView(actions)
                val rowParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                rowParams.bottomMargin = ui.dp(8)
                content.addView(row, rowParams)
            }
        }
        addSectionTitle("Tentang pemutaran")
        addEmptyCard("Audio dan video diputar melalui pemutar internal iOKoro-KoroTV. NewPipe Extractor hanya digunakan untuk pencarian dan resolusi stream.")
        addSectionTitle("Kelola data")
        addActionCard("Hapus riwayat pemutaran") { database.clearHistory(); showSettings(); toast("Riwayat dihapus") }
        addActionCard("Kosongkan antrean") { database.clearQueue(); showSettings(); toast("Antrean dikosongkan") }
    }

    private fun addStoredItem(item: QueueItem, history: Boolean, removable: Boolean = false, favorite: Boolean = false, parent: LinearLayout = content) {
        val card = LinearLayout(this).apply {
            orientation = if (ui.isCompactPhone) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(if (ui.isCompactPhone) 7 else 20), ui.dp(if (ui.isCompactPhone) 7 else 16), ui.dp(if (ui.isCompactPhone) 7 else 20), ui.dp(if (ui.isCompactPhone) 7 else 16)); setBackgroundDrawable(rounded(KoroTheme.surface, 18))
        }
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
            setBackgroundDrawable(focusBackground(Color.TRANSPARENT, 10))
            contentDescription = "Putar ${item.title}"
        }
        details.addView(label(item.title, if (ui.isCompactPhone) 11 else 16, KoroTheme.textPrimary, true).apply { maxLines = 2 })
        if (!ui.isCompactPhone) details.addView(label(item.channel, 12, KoroTheme.textSecondary, false).apply { setPadding(0, ui.dp(3), 0, 0) })
        details.setOnClickListener {
            val result = KaraokeSearchResult(item.videoId, item.title, item.channel, null, null,
                dev.andikune.iokorokorotv.youtube.KaraokeQuery.classify(item.title))
            showVideoActionDialog(result)
        }
        if (ui.isCompactPhone) {
            card.addView(details, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        } else {
            card.addView(details, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        if (removable) {
            val ordering = LinearLayout(this).apply {
                orientation = if (ui.isCompactPhone) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            }
            ordering.addView(actionButton("↑  NAIK") { database.moveQueue(item.position, -1); showQueue() })
            ordering.addView(actionButton("↓  TURUN") { database.moveQueue(item.position, 1); showQueue() })
            actions.addView(ordering)
            actions.addView(actionButton("HAPUS") { database.removeFromQueue(item.position); showQueue(); toast("Lagu dihapus dari antrean") })
        }
        if (favorite) actions.addView(actionButton("♡ HAPUS") { database.removeFavorite(item.videoId); showFavorites(); toast("Dihapus dari favorit") })
        if (history) actions.addView(actionButton("HAPUS") { database.removeHistory(item.videoId); showHome(); toast("Riwayat dihapus") })
        if (actions.childCount > 0) {
            if (ui.isCompactPhone) {
                val actionScroll = HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
                }
                actionScroll.addView(actions)
                keepFocusedChildVisible(actionScroll, actions)
                card.addView(actionScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.touchHeight(52)))
            } else {
                card.addView(actions)
            }
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.setMargins(0, 0, 0, ui.gap(10))
        parent.addView(card, lp)
        KoroMotion.animateIn(card, (parent.childCount - 1).coerceAtLeast(0) * 36L, ui.px(7).toFloat(), ui.entranceDurationMs)
    }

    private fun keepFocusedChildVisible(scroll: ScrollView, container: ViewGroup) {
        fun bind(view: View) {
            var insideHorizontalScroll = false
            var ancestor = view.parent as? View
            while (ancestor != null && ancestor !== container) {
                if (ancestor is HorizontalScrollView) {
                    insideHorizontalScroll = true
                    break
                }
                ancestor = ancestor.parent as? View
            }
            if (view.isFocusable && !insideHorizontalScroll) {
                view.setOnFocusChangeListener { focused, hasFocus ->
                    KoroMotion.animateFocus(focused, hasFocus, ui.focusScale, ui.focusDurationMs)
                    if (hasFocus) {
                        focused.post {
                            focused.requestRectangleOnScreen(
                                android.graphics.Rect(0, 0, focused.width, focused.height), true
                            )
                        }
                    }
                }
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) bind(view.getChildAt(index))
            }
        }
        bind(container)
    }

    private fun keepFocusedChildVisible(scroll: HorizontalScrollView, container: ViewGroup) {
        fun bind(view: View) {
            if (view.isFocusable) {
                view.setOnFocusChangeListener { focused, hasFocus ->
                    KoroMotion.animateFocus(focused, hasFocus, ui.focusScale, ui.focusDurationMs)
                    if (hasFocus) {
                        scroll.post {
                            val rect = android.graphics.Rect(0, 0, focused.width, focused.height)
                            scroll.offsetDescendantRectToMyCoords(focused, rect)
                            scroll.smoothScrollTo((rect.left - ui.dp(12)).coerceAtLeast(0), 0)
                        }
                    }
                }
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) bind(view.getChildAt(index))
            }
        }
        bind(container)
    }

    private fun addSectionSubtitle(text: String) {
        if (!ui.isCompactPhone) content.addView(label(text, 13, KoroTheme.textSecondary, false).apply {
            setPadding(0, 0, 0, ui.dp(10))
        })
    }

    private fun metricCard(caption: String, value: String): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
            setBackgroundDrawable(rounded(KoroTheme.surface, 16))
            addView(label(value, if (ui.isCompactPhone) 14 else 22, KoroTheme.textPrimary, true).apply { gravity = Gravity.CENTER })
            addView(label(caption, if (ui.isCompactPhone) 8 else 10, KoroTheme.textSecondary, true).apply { gravity = Gravity.CENTER })
        }

    private fun addActionCard(text: String, click: () -> Unit) {
        val view = actionButton(text, click)
        content.addView(view, ViewGroup.LayoutParams.MATCH_PARENT, ui.touchHeight(52))
        KoroMotion.animateIn(view, (content.childCount - 1).coerceAtLeast(0) * 28L, ui.px(6).toFloat(), 220L)
    }

    private fun actionButton(text: String, click: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            isFocusable = true
            isFocusableInTouchMode = true
            isAllCaps = false
            minHeight = ui.touchHeight(48)
            minWidth = ui.dp(64)
            textSize = ui.sp(if (ui.isCompactPhone) 10f else 14f)
            setPadding(ui.dp(if (ui.isCompactPhone) 7 else 16), ui.dp(8), ui.dp(if (ui.isCompactPhone) 7 else 16), ui.dp(8))
            setTextColor(KoroTheme.textPrimary)
            setBackgroundDrawable(focusBackground(KoroTheme.surfaceRaised, 16))
            KoroMotion.bindFocus(this, ui.focusScale, ui.focusDurationMs)
            KoroMotion.bindPress(this, focusedScale = ui.focusScale)
            setOnClickListener { click() }
        }

    private fun focusBackground(normalColor: Int, radius: Int): android.graphics.drawable.StateListDrawable =
        android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(accent, radius))
            addState(intArrayOf(android.R.attr.state_pressed), rounded(KoroTheme.accentPressed, radius))
            addState(intArrayOf(), rounded(normalColor, radius))
        }

    private fun addSectionTitle(title: String) {
        val heading = label(title, if (ui.isCompactPhone) 14 else 24, KoroTheme.textPrimary, true).apply {
            setPadding(0, ui.dp(if (ui.isCompactPhone) 10 else 22), 0, ui.dp(5))
        }
        content.addView(heading)
        KoroMotion.animateIn(heading, 20L, ui.px(6).toFloat(), 240L)
    }

    private fun addEmptyCard(message: String) {
        val empty = label(message, 15, KoroTheme.textSecondary, false).apply {
            setPadding(ui.dp(if (ui.isCompactPhone) 8 else 20), ui.dp(if (ui.isCompactPhone) 8 else 18), ui.dp(if (ui.isCompactPhone) 8 else 20), ui.dp(if (ui.isCompactPhone) 8 else 18)); setBackgroundDrawable(rounded(KoroTheme.surface, 18))
        }
        content.addView(empty, ViewGroup.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        KoroMotion.animateIn(empty, 35L, ui.px(6).toFloat(), 240L)
    }

    private fun label(text: String, size: Int, color: Int, bold: Boolean): TextView =
        TextView(this).apply {
            this.text = text; textSize = ui.sp(size.toFloat()); setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = ui.dp(radius).toFloat() }

    private fun toast(message: String) = android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()

    @Deprecated("Deprecated in Android API; retained for minSdk 14 compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_VOICE_SEARCH) return
        voiceSearchPending = false
        if (resultCode != RESULT_OK) return
        val spokenText = data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
            ?.trim()
            .orEmpty()
        if (spokenText.isEmpty()) {
            toast("Suara tidak dikenali. Coba ulangi.")
            return
        }
        val input = activeSearchInput
        if (input == null || !input.isShown) {
            toast("Kolom pencarian tidak tersedia.")
            return
        }
        input.setText(spokenText)
        input.setSelection(input.text?.length ?: 0)
        input.post { input.onEditorAction(EditorInfo.IME_ACTION_SEARCH) }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == UpdateChecker.REQUEST_NOTIFICATIONS) {
            updateChecker.onNotificationPermissionResult(grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED)
        }
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (::playerPanel.isInitialized &&
            event.actionMasked != android.view.MotionEvent.ACTION_CANCEL &&
            event.actionMasked != android.view.MotionEvent.ACTION_HOVER_MOVE) {
            // Seluruh aktivitas sentuhan, termasuk geser/scroll, mereset penghitung idle.
            playerPanel.registerUserActivity()
        }
        return super.dispatchTouchEvent(event)
    }

    private fun isSoftKeyboardVisible(): Boolean {
        val decor = window.decorView
        val visibleFrame = android.graphics.Rect()
        decor.getWindowVisibleDisplayFrame(visibleFrame)
        val totalHeight = decor.rootView.height
        val obscuredHeight = totalHeight - visibleFrame.bottom
        return obscuredHeight > (totalHeight * 0.18f).toInt()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (::playerPanel.isInitialized && event.action == KeyEvent.ACTION_DOWN &&
            (playerFullscreen || consumeFullscreenKeySequence)) {
            playerPanel.registerUserActivity()
            if (playerFullscreen) {
                consumeFullscreenKeySequence = true
                if (event.keyCode == KeyEvent.KEYCODE_BACK ||
                    event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                    event.keyCode == KeyEvent.KEYCODE_ENTER) {
                    exitPlayerFullscreen()
                }
            }
            return true
        }
        if (event.action == KeyEvent.ACTION_UP && consumeFullscreenKeySequence) {
            consumeFullscreenKeySequence = false
            return true
        }
        if ((event.action == KeyEvent.ACTION_DOWN ||
                event.action == KeyEvent.ACTION_UP ||
                event.action == KeyEvent.ACTION_MULTIPLE) &&
            ::playerPanel.isInitialized) {
            // Tombol remote, pengulangan tombol, dan pelepasan tombol mereset idle timer.
            playerPanel.registerUserActivity()
        }
        if (event.action == KeyEvent.ACTION_DOWN && ::body.isInitialized && ::playerPanel.isInitialized) {
            val focused = currentFocus
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN &&
                focused != null &&
                focused !is EditText &&
                recommendationSectionCard?.let { isDescendantOf(focused, it) } == true
            ) {
                // Gunakan navigasi native terlebih dahulu. Jika tidak ada target
                // valid di dalam area konten, pindah ke bagian setelah rekomendasi.
                val next = android.view.FocusFinder.getInstance()
                    .findNextFocus(body, focused, View.FOCUS_DOWN)
                if (next == null || !isDescendantOf(next, content)) {
                    val nextSection = focusableAfterRecommendation()
                    if (nextSection != null) {
                        nextSection.requestFocus()
                        return true
                    }
                }
            }
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && focused != null && isDescendantOf(focused, playerPanel)) {
                val target = firstFocusable(content)
                if (target != null && target.requestFocus()) {
                    return true
                }
            }
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && focused != null && focused !is EditText && isDescendantOf(focused, content)) {
                val next = android.view.FocusFinder.getInstance().findNextFocus(body, focused, View.FOCUS_LEFT)
                if (next == null || !isDescendantOf(next, content)) {
                    playerPanel.requestPlayFocus()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun focusableAfterRecommendation(): View? {
        val section = recommendationSectionCard ?: return null
        val index = content.indexOfChild(section)
        if (index < 0) return null
        for (childIndex in index + 1 until content.childCount) {
            firstFocusable(content.getChildAt(childIndex))?.let { return it }
        }
        return null
    }

    private fun isDescendantOf(view: View, parent: View): Boolean {
        var current: View? = view
        while (current != null) {
            if (current === parent) return true
            current = current.parent as? View
        }
        return false
    }

    private fun firstFocusable(view: View): View? {
        // Jangan memilih child dari container yang tersembunyi/nonaktif.
        var ancestor: View? = view
        while (ancestor != null) {
            if (ancestor.visibility != View.VISIBLE || !ancestor.isEnabled) return null
            ancestor = ancestor.parent as? View
        }
        if (view.isFocusable && view.isEnabled && view.visibility == View.VISIBLE &&
            view.isShown
        ) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                val found = firstFocusable(view.getChildAt(index))
                if (found != null) return found
            }
        }
        return null
    }

    private fun handleBackRequest() {
        if (activeSection != 0) {
            backPressCount = 0
            lastBackPressAt = 0L
            showSection(0)
            return
        }

        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastBackPressAt > 2000L) backPressCount = 0
        lastBackPressAt = now
        backPressCount++

        if (backPressCount >= 3) {
            backPressCount = 0
            lastBackPressAt = 0L
            AlertDialog.Builder(this)
                .setTitle("Keluar dari iOKoro-KoroTV?")
                .setMessage("Apakah Anda yakin ingin keluar dari aplikasi?")
                .setPositiveButton("OKE") { _, _ -> finish() }
                .setNegativeButton("BATAL") { dialog, _ -> dialog.dismiss() }
                .setOnCancelListener { backPressCount = 0; lastBackPressAt = 0L }
                .show()
        }
    }

    override fun onBackPressed() {
        if (playerFullscreen) {
            exitPlayerFullscreen()
            return
        }
        handleBackRequest()
    }

    override fun onDestroy() {
        activityDestroyed = true
        if (playerFullscreen) exitPlayerFullscreen()
        if (downloadReceiverRegistered) {
            runCatching { unregisterReceiver(downloadReceiver) }
            downloadReceiverRegistered = false
        }
        downloadDialog?.dismiss()
        searchGeneration++
        playbackRequestGeneration++
        prefetchGeneration++
        if (::playerPanel.isInitialized) playerPanel.cancelPrefetch()
        karaokeProvider.shutdown()
        thumbnailExecutor.shutdownNow()
        thumbnailMemoryCache.evictAll()
        thumbnailRequests.clear()
        focusActivityListener?.let { listener ->
            if (::rootLayout.isInitialized && rootLayout.viewTreeObserver.isAlive) {
                rootLayout.viewTreeObserver.removeOnGlobalFocusChangeListener(listener)
            }
        }
        focusActivityListener = null
        if (::playerPanel.isInitialized) playerPanel.release()
        database.close()
        if (::updateChecker.isInitialized) updateChecker.shutdown()
        super.onDestroy()
    }
}


/**
 * Border fokus global untuk kontrol yang menerima D-pad.
 * Digambar sebagai overlay agar background/ripple asli setiap kontrol tetap utuh.
 */
private class DpadFocusBorderOverlay(context: android.content.Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.6f * density
        color = Color.argb(92, 184, 166, 255)
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
        color = Color.argb(232, 255, 255, 255)
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(10, 184, 166, 255)
    }
    private var focusedView: View? = null
    private var targetLayoutListener: View.OnLayoutChangeListener? = null
    private val targetVisibleRect = android.graphics.Rect()
    private val overlayLocation = IntArray(2)
    private val bounds = android.graphics.RectF()

    init {
        // Keep drawing on the normal hardware-accelerated canvas. A cached software
        // layer plus a shadow can leave stale pixels when the focused row is scrolled.
        setLayerType(View.LAYER_TYPE_NONE, null)
        visibility = View.INVISIBLE
        isClickable = false
        isFocusable = false
    }

    fun setFocusedView(view: View?) {
        val next = view?.takeIf {
            it !== this && it.isShown && it.isEnabled && it.width > 0 && it.height > 0
        }
        if (focusedView === next) {
            invalidate()
            return
        }

        focusedView?.let { previous ->
            targetLayoutListener?.let(previous::removeOnLayoutChangeListener)
        }
        focusedView = next
        targetLayoutListener = next?.let {
            View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> invalidate() }
                .also(it::addOnLayoutChangeListener)
        }
        visibility = if (next == null) View.INVISIBLE else View.VISIBLE
        // Full invalidation clears the previous border rectangle as well as drawing
        // the new one, including after a focus change or a list scroll.
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val target = focusedView
        if (target == null || !target.isShown || !target.isEnabled ||
            target.width <= 0 || target.height <= 0 || !target.getGlobalVisibleRect(targetVisibleRect)
        ) {
            if (target != null) setFocusedView(null)
            return
        }

        getLocationOnScreen(overlayLocation)
        val scaleY = targetVisibleRect.height().toFloat() / target.height.toFloat()
        val left = (targetVisibleRect.left - overlayLocation[0]).toFloat()
        val top = (targetVisibleRect.top - overlayLocation[1]).toFloat()
        val right = (targetVisibleRect.right - overlayLocation[0]).toFloat()
        val bottom = (targetVisibleRect.bottom - overlayLocation[1]).toFloat()

        val inset = 2.0f * density * scaleY.coerceAtLeast(0.5f)
        bounds.set(left + inset, top + inset, right - inset, bottom - inset)
        if (bounds.width() <= 0f || bounds.height() <= 0f) {
            setFocusedView(null)
            return
        }

        val radius = (minOf(bounds.width(), bounds.height()) * 0.18f)
            .coerceIn(3.5f * density * scaleY, minOf(bounds.width(), bounds.height()) / 2f)

        val saveCount = canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(bounds, radius, radius, fillPaint)
        canvas.drawRoundRect(bounds, radius, radius, outerPaint)
        canvas.drawRoundRect(bounds, radius, radius, corePaint)
        canvas.restoreToCount(saveCount)
    }
}

private class KoroGearIconView(context: android.content.Context) : View(context) {
    private val gearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var iconColor: Int = KoroTheme.textSecondary
    private var centerColor: Int = KoroTheme.header

    fun setIconColors(color: Int, center: Int) {
        iconColor = color
        centerColor = center
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return
        val center = side / 2f
        val outer = side * 0.43f
        val inner = side * 0.31f
        val radii = floatArrayOf(
            0.78f, 0.78f, 1f, 1f, 1f, 0.78f, 0.78f, 0.78f,
            0.78f, 0.78f, 1f, 1f, 1f, 0.78f, 0.78f, 0.78f,
            0.78f, 0.78f, 1f, 1f, 1f, 0.78f, 0.78f, 0.78f,
            0.78f, 0.78f, 1f, 1f, 1f, 0.78f, 0.78f, 0.78f
        )
        val gear = Path()
        for (i in radii.indices) {
            val angle = (Math.PI * 2.0 * i / radii.size) - Math.PI / 2.0
            val radius = outer * radii[i]
            val x = center + (kotlin.math.cos(angle) * radius).toFloat()
            val y = center + (kotlin.math.sin(angle) * radius).toFloat()
            if (i == 0) gear.moveTo(x, y) else gear.lineTo(x, y)
        }
        gear.close()
        gearPaint.color = iconColor
        canvas.drawPath(gear, gearPaint)
        gearPaint.color = centerColor
        canvas.drawCircle(center, center, inner, gearPaint)
        gearPaint.color = iconColor
        canvas.drawCircle(center, center, side * 0.105f, gearPaint)
    }
}

/** Native equivalent of NSiO's continuously moving avatar glow frame. */
/** Native equivalent of NSiO's rounded-path avatar glow, recolored white and lavender. */
private class AvatarGlowFrame(
    context: android.content.Context
) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private fun dp(value: Float): Float = value * density

    private val animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2500L
        repeatCount = android.animation.ValueAnimator.INFINITE
        interpolator = android.view.animation.LinearInterpolator()
        addUpdateListener { invalidate() }
    }
    private val lavender = Color.rgb(184, 166, 255)
    private val white = Color.WHITE
    private val broadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(8f)
        color = lavender
        alpha = 118
        maskFilter = android.graphics.BlurMaskFilter(dp(15f), android.graphics.BlurMaskFilter.Blur.NORMAL)
    }
    private val nearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3f)
        color = lavender
        alpha = 155
        maskFilter = android.graphics.BlurMaskFilter(dp(8f), android.graphics.BlurMaskFilter.Blur.NORMAL)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = android.graphics.RectF()
    private val path = Path()
    private val pathMeasure = android.graphics.PathMeasure()
    private val point = FloatArray(2)

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        setPadding(dp(2f).toInt(), dp(2f).toInt(), dp(2f).toInt(), dp(2f).toInt())
        setBackgroundDrawable(GradientDrawable().apply {
            setColor(KoroTheme.surfaceRaised)
            cornerRadius = dp(23f)
            setStroke(dp(1f).toInt().coerceAtLeast(1), 0x557D8AA5)
        })
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
            elevation = dp(5f)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (width <= 0 || height <= 0) return

        val inset = dp(4f)
        rect.set(inset, inset, width - inset, height - inset)
        val radius = dp(23f)
        canvas.drawRoundRect(rect, radius, radius, broadPaint)
        canvas.drawRoundRect(rect, radius, radius, nearPaint)

        path.reset()
        path.addRoundRect(rect, radius, radius, Path.Direction.CW)
        pathMeasure.setPath(path, false)
        val pathLength = pathMeasure.length
        if (pathLength <= 0f) return

        // Dua ring terpisah: putih dan lavender, masing-masing memiliki trail sendiri.
        val phase = animator.animatedValue as? Float ?: 0f
        val dotCount = 30
        val tailLength = 0.34f
        val rings = arrayOf(
            Triple(0f, white, lavender),
            Triple(0.5f, lavender, white)
        )
        for ((ringOffset, ringColor, highlightColor) in rings) {
            for (index in 0 until dotCount) {
                val t = phase + ringOffset - (index.toFloat() / dotCount) * tailLength
                val progress = ((t % 1f) + 1f) % 1f
                pathMeasure.getPosTan(progress * pathLength, point, null)

                val linear = 1f - index.toFloat() / dotCount
                val alpha = (linear * linear * 0.88f + linear * 0.12f).coerceIn(0f, 1f)
                val radiusDot = dp(7f) * (0.42f + 0.58f * linear)
                val coreAlpha = (alpha * 255f).toInt().coerceIn(0, 255)
                val highlightAlpha = (alpha * 0.48f * 255f).toInt().coerceIn(0, 255)
                val softAlpha = (alpha * 0.16f * 255f).toInt().coerceIn(0, 255)

                dotPaint.shader = android.graphics.RadialGradient(
                    point[0], point[1], radiusDot,
                    intArrayOf(
                        (coreAlpha shl 24) or (ringColor and 0x00FFFFFF),
                        (highlightAlpha shl 24) or (highlightColor and 0x00FFFFFF),
                        (softAlpha shl 24) or (ringColor and 0x00FFFFFF),
                        0x00000000
                    ),
                    floatArrayOf(0f, 0.38f, 0.76f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                dotPaint.maskFilter = android.graphics.BlurMaskFilter(
                    radiusDot * 0.5f,
                    android.graphics.BlurMaskFilter.Blur.NORMAL
                )
                canvas.drawCircle(point[0], point[1], radiusDot, dotPaint)
            }
        }
        dotPaint.shader = null
        dotPaint.maskFilter = null
    }
}
