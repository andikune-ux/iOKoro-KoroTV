package dev.andikune.iokorokorotv

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.andikune.iokorokorotv.data.KaraokeDatabase
import dev.andikune.iokorokorotv.data.QueueItem
import dev.andikune.iokorokorotv.youtube.KaraokeSearchResult
import dev.andikune.iokorokorotv.youtube.NewPipeKaraokeSearchProvider

class MainActivity : Activity() {
    private val karaokeProvider = NewPipeKaraokeSearchProvider()
    private lateinit var database: KaraokeDatabase
    private lateinit var ui: ResponsiveUi
    private lateinit var updateChecker: UpdateChecker
    private val backgroundColor = KoroTheme.background
    private val accent = KoroTheme.accent
    private lateinit var content: LinearLayout
    private lateinit var navItems: List<TextView>
    private lateinit var settingsIcon: KoroGearIconView
    private var activeSection = 0
    private var searchGeneration = 0
    private var activeSearchInput: EditText? = null
    @Volatile private var activityDestroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ResponsiveUi(this)
        database = KaraokeDatabase(this)
        updateChecker = UpdateChecker(this)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
            window.statusBarColor = backgroundColor
            window.navigationBarColor = backgroundColor
        }
        buildScreen()
    }

    override fun onResume() {
        super.onResume()
        if (::content.isInitialized) {
            when (activeSection) {
                0 -> showHome()
                1 -> showQueue()
                2 -> showFavorites()
                else -> showSettings()
            }
        }
        if (::updateChecker.isInitialized) updateChecker.check()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(backgroundColor)
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8))
            setBackgroundColor(KoroTheme.header)
        }
        val brand = label("iOKORO", 17, KoroTheme.textPrimary, true).apply {
            isSingleLine = true
            maxLines = 1
        }
        header.addView(brand, LinearLayout.LayoutParams(ui.dp(150), ui.dp(54)))
        val navScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            isSmoothScrollingEnabled = true
            clipChildren = false
        }
        val navContainer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val titles = listOf("⌂ Beranda", "♫ Antrian", "♡ Favorit")
        navItems = titles.mapIndexed { index, title ->
            label(title, 14, if (index == 0) KoroTheme.textPrimary else KoroTheme.textSecondary, true).apply {
                gravity = Gravity.CENTER
                setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                setBackgroundDrawable(focusBackground(if (index == 0) accent else Color.TRANSPARENT, 18))
                setOnFocusChangeListener { focusedView, hasFocus ->
                    if (hasFocus) {
                        navScroll.post {
                            val targetX = (focusedView.left - ui.dp(12)).coerceAtLeast(0)
                            navScroll.smoothScrollTo(targetX, 0)
                        }
                    }
                }
                setOnClickListener { showSection(index) }
            }.also { navContainer.addView(it, LinearLayout.LayoutParams(-2, ui.touchHeight(46))) }
        }
        navScroll.addView(navContainer)
        header.addView(navScroll, LinearLayout.LayoutParams(0, ui.dp(54), 1f))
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
        root.addView(header, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(22), ui.dp(18), ui.dp(22), ui.dp(24)) }
        val contentWidth = if (ui.widthDp > 1280) ui.contentWidthDp else ViewGroup.LayoutParams.MATCH_PARENT
        scroll.addView(content, FrameLayout.LayoutParams(contentWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        showHome()
        navItems.firstOrNull()?.requestFocus()
    }

    private fun showSection(index: Int) {
        if (activeSection != index) {
            searchGeneration++
            karaokeProvider.cancelSearch()
        }
        activeSection = index
        navItems.forEachIndexed { i, view ->
            view.setTextColor(if (i == index) KoroTheme.textPrimary else KoroTheme.textSecondary)
            view.setBackgroundDrawable(focusBackground(if (i == index) accent else Color.TRANSPARENT, 18))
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
        activeSection = 0
        content.removeAllViews()
        addSearchPanel(0)
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(34), ui.dp(28), ui.dp(34), ui.dp(28))
            setBackgroundDrawable(GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Color.rgb(91, 54, 174), Color.rgb(27, 116, 166))).apply { cornerRadius = ui.dp(26).toFloat() })
        }
        hero.addView(label("iOKORO • KARAOKE ENTERTAINMENT", 12, Color.rgb(224, 210, 255), true))
        hero.addView(label("Waktunya bernyanyi.", 30, Color.WHITE, true))
        hero.addView(label("Temukan lagu favorit, susun antrean, lalu nikmati karaoke di layar besar.", 16, KoroTheme.textPrimary, false))
        hero.addView(label("KARAOKE  •  INSTRUMENTAL  •  MINUS ONE", 12, Color.WHITE, true).apply { setPadding(0, ui.dp(8), 0, ui.dp(10)) })
        val heroActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        heroActions.addView(actionButton("⌕  Cari lagu") { focusSearchField() }, LinearLayout.LayoutParams(-2, ui.touchHeight(48)))
        heroActions.addView(actionButton("♫  Buka antrean") { showSection(1) }.apply { setTextColor(Color.WHITE); setBackgroundDrawable(focusBackground(KoroTheme.accentPressed, 14)) }, LinearLayout.LayoutParams(-2, ui.touchHeight(48)).apply { leftMargin = ui.dp(8) })
        if (ui.isCompactPhone) {
            val heroActionScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
                clipToPadding = false
            }
            heroActionScroll.addView(heroActions, FrameLayout.LayoutParams(-2, -2))
            hero.addView(heroActionScroll, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        } else {
            hero.addView(heroActions)
        }
        content.addView(hero, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        val queue = database.getQueue()
        val favorites = database.getFavorites()
        val history = database.getHistory()
        val metrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        metrics.addView(metricCard("ANTREAN", queue.size.toString()), LinearLayout.LayoutParams(0, ui.dp(76), 1f).apply { rightMargin = ui.dp(6) })
        metrics.addView(metricCard("FAVORIT", favorites.size.toString()), LinearLayout.LayoutParams(0, ui.dp(76), 1f).apply { leftMargin = ui.dp(3); rightMargin = ui.dp(3) })
        metrics.addView(metricCard("RIWAYAT", history.size.toString()), LinearLayout.LayoutParams(0, ui.dp(76), 1f).apply { leftMargin = ui.dp(6) })
        content.addView(metrics, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        addSectionTitle("Antrian Berikutnya")
        addSectionSubtitle("Lagu yang siap diputar setelah ini")
        if (queue.isEmpty()) addEmptyCard("Antrean masih kosong. Cari lagu untuk memulai.")
        else queue.take(3).forEach { addStoredItem(it, false) }
        addSectionTitle("Baru Diputar")
        addSectionSubtitle("Lanjutkan sesi karaoke terakhir")
        if (history.isEmpty()) addEmptyCard("Riwayat pemutaran akan muncul di sini.")
        else history.take(4).forEach { addStoredItem(it, true) }
    }

    private fun addSearchPanel(section: Int) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
            setBackgroundDrawable(rounded(KoroTheme.surface, 18))
        }
        panel.addView(label("Cari lagu langsung", 17, KoroTheme.textPrimary, true))
        panel.addView(label("Judul lagu atau penyanyi • karaoke, instrumental, minus one", 12, KoroTheme.textSecondary, false).apply {
            setPadding(0, ui.dp(3), 0, ui.dp(10))
        })
        val input = EditText(this).apply {
            hint = "Ketik judul lagu atau penyanyi"
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setHintTextColor(KoroTheme.textSecondary)
            setTextColor(Color.WHITE)
            textSize = ui.sp(16f)
            setSingleLine(true)
            setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
            isFocusable = true
            isFocusableInTouchMode = true
            setBackgroundDrawable(rounded(KoroTheme.background, 14))
        }
        activeSearchInput = input
        panel.addView(input, LinearLayout.LayoutParams.MATCH_PARENT, ui.dp(54))
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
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
        panel.addView(actionButton("⌕  CARI KARAOKE") { performSearch() },
            LinearLayout.LayoutParams.MATCH_PARENT, ui.touchHeight(48))
        panel.addView(results, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        params.bottomMargin = ui.dp(14)
        content.addView(panel, params)
    }

    private fun focusSearchField() {
        activeSearchInput?.let { input ->
            input.requestFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun addSearchResult(parent: LinearLayout, item: KaraokeSearchResult) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16))
            setBackgroundDrawable(focusBackground(KoroTheme.surfaceRaised, 18))
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            contentDescription = "Putar ${item.title}"
            setOnClickListener { resolveAndPlay(item) }
        }
        card.addView(label(item.title, 17, KoroTheme.textPrimary, true).apply { maxLines = 2 })
        val matchLabel = TextView(this).apply {
            text = item.matchType.name.replace('_', ' ')
            textSize = ui.sp(10f)
            setTextColor(Color.rgb(221, 210, 255))
            setPadding(ui.dp(10), ui.dp(5), ui.dp(10), ui.dp(5))
            setBackgroundDrawable(rounded(Color.rgb(61, 43, 96), 20))
        }
        card.addView(matchLabel, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(7) })
        card.addView(label(item.channelName, 12, KoroTheme.textSecondary, false).apply { setPadding(0, ui.dp(4), 0, ui.dp(10)) })
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val playAction = actionButton("PUTAR") { resolveAndPlay(item) }.apply { minWidth = 96 }
        actions.addView(playAction, LinearLayout.LayoutParams(-2, ui.touchHeight(48)))
        val queueAction = actionButton("ANTRIKAN") {
            database.addToQueue(item.videoId, item.title, item.channelName)
            toast("Ditambahkan ke antrian")
        }.apply { minWidth = 112 }
        actions.addView(queueAction, LinearLayout.LayoutParams(-2, ui.touchHeight(48)))
        val favoriteButton = actionButton(if (database.isFavorite(item.videoId)) "★ FAVORIT" else "♡ FAVORIT") { }
        favoriteButton.setOnClickListener {
            if (database.isFavorite(item.videoId)) {
                database.removeFavorite(item.videoId)
                favoriteButton.text = "♡ FAVORIT"
                toast("Dihapus dari favorit")
            } else {
                database.addFavorite(item.videoId, item.title, item.channelName)
                favoriteButton.text = "★ FAVORIT"
                toast("Disimpan ke favorit")
            }
        }
        favoriteButton.minWidth = 112
        actions.addView(favoriteButton, LinearLayout.LayoutParams(-2, ui.touchHeight(48)))
        val actionsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        actionsScroll.addView(actions, FrameLayout.LayoutParams(-2, -2))
        keepFocusedChildVisible(actionsScroll, actions)
        card.addView(actionsScroll, LinearLayout.LayoutParams.MATCH_PARENT, ui.touchHeight(52))
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.setMargins(0, 0, 0, ui.dp(12))
        parent.addView(card, lp)
    }

    private fun resolveAndPlay(item: KaraokeSearchResult, queueItems: List<QueueItem>? = null, queueIndex: Int = -1) {
        toast("Menyiapkan stream…")
        karaokeProvider.resolve(item.videoId) { resolved ->
            runOnUiThread {
                if (activityDestroyed || isFinishing) return@runOnUiThread
                resolved.onSuccess { stream ->
                                        startActivity(Intent(this, PlayerActivity::class.java)
                        .putExtra(PlayerActivity.EXTRA_MEDIA_URL, stream.streamUrl)
                        .putExtra(PlayerActivity.EXTRA_TITLE, stream.title)
                        .putExtra(PlayerActivity.EXTRA_VIDEO_ID, item.videoId)
                        .putExtra(PlayerActivity.EXTRA_CHANNEL, stream.channelName).apply {
                            if (!queueItems.isNullOrEmpty() && queueIndex >= 0) {
                                putStringArrayListExtra(PlayerActivity.EXTRA_QUEUE_IDS, ArrayList(queueItems.map { it.videoId }))
                                putStringArrayListExtra(PlayerActivity.EXTRA_QUEUE_TITLES, ArrayList(queueItems.map { it.title }))
                                putExtra(PlayerActivity.EXTRA_QUEUE_INDEX, queueIndex)
                            }
                        })
                }.onFailure { if (!isFinishing) toast(it.message ?: "Stream tidak dapat diputar.") }
            }
        }
    }

    private fun playQueueItem(items: List<QueueItem>, index: Int) {
        if (index !in items.indices) return
        val item = items[index]
        resolveAndPlay(
            KaraokeSearchResult(item.videoId, item.title, item.channel, null, null, dev.andikune.iokorokorotv.youtube.KaraokeQuery.classify(item.title)),
            items,
            index
        )
    }

    private fun showQueue() {
        activeSection = 1
        content.removeAllViews()
        addSearchPanel(1)
        val items = database.getQueue()
        addSectionTitle("Antrean pemutaran")
        addSectionSubtitle("${items.size} lagu menunggu giliran")
        if (items.isEmpty()) {
            addEmptyCard("Antrean masih kosong. Cari lagu melalui kolom di atas.")
            addActionCard("⌕  Cari lagu untuk antrean") { focusSearchField() }
        } else {
            addActionCard("▶  Putar seluruh antrean") { playQueueItem(items, 0) }
            addActionCard("＋  Tambah lagu lagi") { focusSearchField() }
        }
        items.forEach { item ->
            addStoredItem(item, false, true)
        }
        if (items.isNotEmpty()) addActionCard("⌫  Kosongkan antrean") { database.clearQueue(); showQueue(); toast("Antrean dikosongkan") }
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
        content.addView(about, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        addSectionTitle("Pembaruan aplikasi")
        addActionCard("↻  Periksa pembaruan") { updateChecker.check(showUpToDate = true, force = true) }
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
                val rowParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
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

    private fun addStoredItem(item: QueueItem, history: Boolean, removable: Boolean = false, favorite: Boolean = false) {
        val card = LinearLayout(this).apply {
            orientation = if (ui.isCompactPhone) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(16)); setBackgroundDrawable(rounded(KoroTheme.surface, 18))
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
        details.addView(label(item.title, 16, KoroTheme.textPrimary, true).apply { maxLines = 2 })
        details.addView(label(item.channel, 12, KoroTheme.textSecondary, false).apply { setPadding(0, ui.dp(3), 0, 0) })
        details.setOnClickListener {
            if (removable) playQueueItem(database.getQueue(), database.getQueue().indexOfFirst { it.position == item.position })
            else resolveAndPlay(KaraokeSearchResult(item.videoId, item.title, item.channel, null, null, dev.andikune.iokorokorotv.youtube.KaraokeQuery.classify(item.title)))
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
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.setMargins(0, 0, 0, ui.dp(10))
        content.addView(card, lp)
    }

    private fun keepFocusedChildVisible(scroll: HorizontalScrollView, container: ViewGroup) {
        fun bind(view: View) {
            if (view.isFocusable) {
                view.setOnFocusChangeListener { focused, hasFocus ->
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
        content.addView(label(text, 13, KoroTheme.textSecondary, false).apply {
            setPadding(0, 0, 0, ui.dp(10))
        })
    }

    private fun metricCard(caption: String, value: String): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
            setBackgroundDrawable(rounded(KoroTheme.surface, 16))
            addView(label(value, 22, KoroTheme.textPrimary, true).apply { gravity = Gravity.CENTER })
            addView(label(caption, 10, KoroTheme.textSecondary, true).apply { gravity = Gravity.CENTER })
        }

    private fun addActionCard(text: String, click: () -> Unit) {
        val view = actionButton(text, click)
        content.addView(view, LinearLayout.LayoutParams.MATCH_PARENT, ui.touchHeight(52))
    }

    private fun actionButton(text: String, click: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            isFocusable = true
            isFocusableInTouchMode = true
            isAllCaps = false
            minHeight = ui.touchHeight(48)
            minWidth = ui.dp(64)
            textSize = ui.sp(14f)
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8))
            setTextColor(KoroTheme.textPrimary)
            setBackgroundDrawable(focusBackground(KoroTheme.surfaceRaised, 16))
            setOnClickListener { click() }
        }

    private fun focusBackground(normalColor: Int, radius: Int): android.graphics.drawable.StateListDrawable =
        android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(accent, radius))
            addState(intArrayOf(android.R.attr.state_pressed), rounded(KoroTheme.accentPressed, radius))
            addState(intArrayOf(), rounded(normalColor, radius))
        }

    private fun addSectionTitle(title: String) {
        content.addView(label(title, 24, KoroTheme.textPrimary, true).apply { setPadding(0, ui.dp(22), 0, ui.dp(5)) })
    }

    private fun addEmptyCard(message: String) {
        content.addView(label(message, 15, KoroTheme.textSecondary, false).apply {
            setPadding(ui.dp(20), ui.dp(18), ui.dp(20), ui.dp(18)); setBackgroundDrawable(rounded(KoroTheme.surface, 18))
        }, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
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

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == UpdateChecker.REQUEST_NOTIFICATIONS) {
            updateChecker.onNotificationPermissionResult(grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && activeSection != 0) { showSection(0); return true }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        activityDestroyed = true
        searchGeneration++
        karaokeProvider.shutdown()
        database.close()
        if (::updateChecker.isInitialized) updateChecker.shutdown()
        super.onDestroy()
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
